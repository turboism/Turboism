package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterDefinitions;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/** Generation-bound natural model view over one verified Editor modeling document. */
/** Parameter table, definition, and live-binding helpers for {@link EditorBackedCubismModelAccess}. */
abstract class EditorModelParameterSupport extends EditorModelAccessSupport {

    @Override
    Parameters newEditorParameters(final String identity, final Object source, final Object model) {
        return new EditorParameters(identity, source, model);
    }

    abstract void setParameterValue(String expectedIdentity, Object expectedModel, ParameterId id, float value);

    abstract void setParameterValueWithoutHistory(
            String expectedIdentity, Object expectedModel, ParameterId id, Object source, float expectedValue);

    abstract void updateParameterDefinition(
            String expectedIdentity, Object model, ParameterId id, ParameterDefinition definition);

    abstract void updateParameterDefinition(
            String expectedIdentity,
            Object model,
            ParameterId id,
            ParameterDefinition definition,
            ParameterMetadata metadata);

    abstract void setParameterDecimalPlaces(
            String expectedIdentity, Object expectedModel, ParameterId id, int decimalPlaces);

    abstract void setParameterDescription(
            String expectedIdentity, Object expectedModel, ParameterId id, String description);

    void applyParameterDefinition(
            final Object operation,
            final Object propertyEditor,
            final Object source,
            final ParameterDefinition targetDefinition,
            final boolean typeChanged,
            final boolean desiredMorphTarget) {
        final Object refreshCallback =
                resolver.construct("cubism.editor-model.parameter-refresh-callback.create", operation);
        final Object updated = resolver.invoke(
                "cubism.editor-model.parameter-property-editor.update-definition",
                propertyEditor,
                source,
                targetDefinition.name(),
                Float.valueOf(targetDefinition.minimumValue()),
                Float.valueOf(targetDefinition.maximumValue()),
                Float.valueOf(targetDefinition.defaultValue()),
                targetDefinition.id().value(),
                Boolean.valueOf(targetDefinition.repeat()),
                Boolean.valueOf(typeChanged),
                Boolean.valueOf(desiredMorphTarget),
                refreshCallback);
        if (!booleanValue(updated, "Editor parameter definition update is unavailable.")) {
            throw new IllegalStateException("The Editor rejected the parameter definition update.");
        }
        resolver.invoke("cubism.editor-model.parameter-property-editor.rebuild-keep-value", propertyEditor);
    }

    @Override
    Object source(final Object model, final ParameterId id) {
        return resolver.invoke(
                "cubism.editor-model.parameter.source", parameter(model, id).parameter());
    }

    ParameterDefinition definition(final Object source, final ParameterId id) {
        final Object rawName = resolver.invoke("cubism.editor-model.parameter-source.name", source);
        if (!(rawName instanceof String name) || name.isBlank()) {
            throw unavailable("Editor parameter name is invalid.");
        }
        final boolean morphTarget = booleanValue(
                resolver.invoke("cubism.editor-model.parameter-source.morph-target", source),
                "Editor parameter type is invalid.");
        return new ParameterDefinition(
                id,
                name,
                number(resolver.invoke("cubism.editor-model.parameter-source.minimum", source)),
                number(resolver.invoke("cubism.editor-model.parameter-source.default", source)),
                number(resolver.invoke("cubism.editor-model.parameter-source.maximum", source)),
                morphTarget ? ParameterType.BLEND_SHAPE : ParameterType.NORMAL,
                booleanValue(
                        resolver.invoke("cubism.editor-model.parameter-source.repeat", source),
                        "Editor parameter repeat flag is invalid."));
    }

    boolean hasParameterBindings(final Object source) {
        final Object modelSource = resolver.invoke("cubism.editor-model.parameter-source.model-source", source);
        final Object parameterGuid = resolver.invoke("cubism.editor-model.parameter-source.guid", source);
        final Object rawObjects = resolver.invoke("cubism.editor-model.model-source.all-objects", modelSource);
        if (!(rawObjects instanceof Iterable<?> objects)) {
            throw unavailable("Editor parameter binding collection is unavailable.");
        }
        for (Object object : objects) {
            if (!resolver.isInstance("cubism.editor-model.parameter-controllable.class", object)) {
                throw unavailable("Editor parameter binding object is invalid.");
            }
            final Object keyformGrid =
                    resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", object);
            if (booleanValue(
                    resolver.invoke("cubism.editor-model.keyform-grid.contains-parameter", keyformGrid, parameterGuid),
                    "Editor keyform binding state is unavailable.")) {
                return true;
            }
            final Object morphTargetSet =
                    resolver.invoke("cubism.editor-model.parameter-controllable.morph-target-set", object);
            if (booleanValue(
                    resolver.invoke(
                            "cubism.editor-model.morph-target-set.contains-parameter", morphTargetSet, parameterGuid),
                    "Editor morph-target binding state is unavailable.")) {
                return true;
            }
        }
        return false;
    }

    void refreshDefinitionUi(final Object operation) {
        resolver.invoke("cubism.editor-model.parameter-operation.refresh", operation, Boolean.TRUE);
    }

    @Override
    void requireCurrent(final String expectedIdentity, final Object expectedModel) {
        modelGeneration.requireCurrent(expectedIdentity, expectedModel);
    }

    Iterable<?> nativeParameters(final Object model) {
        final Object set = resolver.invoke("cubism.editor-model.model.parameter-set", model);
        final Object raw = resolver.invoke("cubism.editor-model.parameter-set.parameters", set);
        if (!(raw instanceof Iterable<?> iterable)) {
            throw unavailable("Editor parameter collection is unavailable.");
        }
        return iterable;
    }

    List<ParameterBinding> parameters(final Object model) {
        final Iterable<?> iterable = nativeParameters(model);
        final List<ParameterBinding> values = new ArrayList<>();
        // No uniqueness hard-check: verified host evidence shows CParameterSet stores CParameter
        // entries in a plain CArrayList without any id-uniqueness constraint, and real Editor
        // models can contain duplicate parameter ids. Duplicates are preserved in stable order;
        // find/findById semantics return the first match and all() returns every entry.
        for (Object parameter : iterable) {
            final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", parameter);
            final String id = text(resolver.invoke("cubism.editor-model.id.value", rawId));
            values.add(new ParameterBinding(id, parameter, values.size()));
        }
        return List.copyOf(values);
    }

    @Override
    ParameterDefinitions parameterDefinitions(final String identity, final Object model) {
        requireCurrent(identity, model);
        return new ParameterDefinitions() {
            @Override
            public List<ParameterDefinition> all() {
                requireCurrent(identity, model);
                return parameters(model).stream()
                        .map(value -> definition(
                                resolver.invoke("cubism.editor-model.parameter.source", value.parameter()),
                                new ParameterId(value.id())))
                        .toList();
            }

            @Override
            public ParameterDefinition find(final ParameterId id) {
                Objects.requireNonNull(id, "id");
                requireCurrent(identity, model);
                final ParameterBinding value = parameter(model, id);
                return definition(resolver.invoke("cubism.editor-model.parameter.source", value.parameter()), id);
            }
        };
    }

    @Override
    ParameterBinding parameter(final Object model, final ParameterId id) {
        final Iterable<?> iterable = nativeParameters(model);
        final int hinted = hintedIndex(model, id.value());
        if (hinted >= 0 && iterable instanceof List<?> list && hinted < list.size()) {
            final Object candidate = list.get(hinted);
            if (hasId(candidate, id.value())) return new ParameterBinding(id.value(), candidate, hinted);
        }
        int index = 0;
        for (Object parameter : iterable) {
            if (hasId(parameter, id.value())) {
                rememberIndex(model, id.value(), index);
                return new ParameterBinding(id.value(), parameter, index);
            }
            index++;
        }
        throw new NoSuchElementException("Cubism parameter is absent: " + id.value());
    }

    boolean hasId(final Object parameter, final String id) {
        final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", parameter);
        return id.equals(text(resolver.invoke("cubism.editor-model.id.value", rawId)));
    }

    /** @return a hinted position for {@code id} in {@code model}, or {@code -1} when there is none. */
    int hintedIndex(final Object model, final String id) {
        final ParameterIndexHint hint = parameterIndexHints.get(id);
        if (hint == null) return -1;
        return hint.matches(model, modelGeneration.generation()) ? hint.index() : -1;
    }

    void rememberIndex(final Object model, final String id, final int index) {
        if (parameterIndexHints.size() >= PARAMETER_INDEX_HINTS) parameterIndexHints.clear();
        parameterIndexHints.put(
                id, new ParameterIndexHint(new WeakReference<>(model), modelGeneration.generation(), index));
    }

    static String text(final Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable("Verified Editor identity is unavailable.");
        }
        return text;
    }

    final class EditorParameters implements Parameters {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorParameters(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        private void current() {
            requireCurrent(identity, model);
        }

        @Override
        public List<Parameter> all() {
            current();
            final java.util.Map<String, ParameterBinding> firstById = new java.util.HashMap<>();
            return parameters(model).stream()
                    .map(value -> (Parameter) new EditorParameter(
                            identity, model, firstById.computeIfAbsent(value.id(), ignored -> value)))
                    .toList();
        }

        @Override
        public Parameter find(final ParameterId id) {
            current();
            return new EditorParameter(identity, model, parameter(model, Objects.requireNonNull(id, "id")));
        }

        @Override
        public Parameter create(final ParameterDefinition definition) {
            current();
            return create(definition, java.util.Optional.empty());
        }

        @Override
        public Parameter create(
                final ParameterDefinition definition,
                final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
            return create(definition, folderId, ParameterMetadata.empty());
        }

        @Override
        public Parameter create(final ParameterDefinition definition, final ParameterMetadata metadata) {
            current();
            return create(definition, java.util.Optional.empty(), metadata);
        }

        @Override
        public Parameter create(
                final ParameterDefinition definition,
                final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId,
                final ParameterMetadata metadata) {
            return EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                final ParameterId created =
                        parameterStructureAccess.create(identity, source, model, definition, folderId, metadata);
                return new EditorParameter(identity, model, created);
            });
        }

        @Override
        public Parameter copy(final ParameterId id) {
            return EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                final ParameterId copied = parameterStructureAccess.copy(identity, source, model, id);
                return new EditorParameter(identity, model, copied);
            });
        }

        @Override
        public void remove(final ParameterId id) {
            EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                parameterStructureAccess.remove(identity, source, model, id);
                return null;
            });
        }

        @Override
        public List<Parameter> createMany(final List<ParameterDefinition> definitions) {
            current();
            return createMany(definitions, java.util.Optional.empty());
        }

        @Override
        public List<Parameter> createMany(
                final List<ParameterDefinition> definitions,
                final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
            return EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                final List<ParameterId> created =
                        parameterStructureAccess.createMany(identity, source, model, definitions, folderId);
                return created.stream()
                        .map(id -> (Parameter) new EditorParameter(identity, model, id))
                        .toList();
            });
        }

        @Override
        public void removeMany(final List<ParameterId> ids) {
            EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                parameterStructureAccess.removeMany(identity, source, model, ids);
                return null;
            });
        }
    }

    final class EditorParameter implements Parameter {
        private final String identity;
        private final Object model;
        private final ParameterId id;
        private ParameterBinding binding;
        private Object authoringSource;

        private EditorParameter(final String identity, final Object model, final ParameterId id) {
            // Creation returns a stable identity without rescanning the collection for every
            // item in a native batch. Bind its source on the first live-state read.
            this.identity = identity;
            this.model = model;
            this.id = id;
        }

        private EditorParameter(final String identity, final Object model, final ParameterBinding binding) {
            this(identity, model, new ParameterId(binding.id()));
            this.binding = binding;
            this.authoringSource = resolver.invoke("cubism.editor-model.parameter.source", binding.parameter());
        }

        private synchronized ParameterBinding current() {
            requireCurrent(identity, model);
            if (binding == null) {
                binding = parameter(model, id);
                authoringSource = resolver.invoke("cubism.editor-model.parameter.source", binding.parameter());
            }
            final ParameterBinding expected = binding;
            final Iterable<?> live = nativeParameters(model);
            Object actual = null;
            int index = expected.index();
            if (live instanceof List<?> list && index < list.size()) {
                final Object candidate = list.get(index);
                if (sameAuthoringSource(candidate)) actual = candidate;
            }
            if (actual == null) {
                // Position is a hint. Evaluation objects can be rebuilt after combine/Undo;
                // only the same authoring source may be rebound, never a same-ID replacement.
                index = 0;
                for (Object candidate : live) {
                    if (sameAuthoringSource(candidate)) {
                        actual = candidate;
                        break;
                    }
                    index++;
                }
                if (actual == null) throw new IllegalStateException("Cubism parameter reference is stale.");
            }
            final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", actual);
            if (!id.value().equals(text(resolver.invoke("cubism.editor-model.id.value", rawId)))) {
                throw new IllegalStateException("Cubism parameter identity is stale.");
            }
            if (actual != expected.parameter() || index != expected.index()) {
                binding = new ParameterBinding(id.value(), actual, index);
            }
            return binding;
        }

        private boolean sameAuthoringSource(final Object candidate) {
            return authoringSource != null
                    && candidate != null
                    && resolver.invoke("cubism.editor-model.parameter.source", candidate) == authoringSource;
        }

        private Object source() {
            current();
            return authoringSource;
        }

        @Override
        public ParameterId id() {
            requireCurrent(identity, model);
            return id;
        }

        @Override
        public String guid() {
            final Object guid = resolver.invoke("cubism.editor-model.parameter-source.guid", source());
            return text(resolver.invoke("cubism.editor-model.guid.value", guid));
        }

        @Override
        public int index() {
            return current().index();
        }

        @Override
        public FloatSequence keyValues() {
            current();
            return Parameter.super.keyValues();
        }

        @Override
        public Optional<String> name() {
            final Object value = resolver.invoke("cubism.editor-model.parameter-source.name", source());
            if (value == null) {
                return Optional.empty();
            }
            if (!(value instanceof String text)) {
                throw unavailable("Editor parameter name is invalid.");
            }
            return text.isBlank() ? Optional.empty() : Optional.of(text);
        }

        @Override
        public OptionalInt decimalPlaces() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.decimal-places")) {
                return OptionalInt.empty();
            }
            return OptionalInt.of(integerValue(
                    resolver.invoke("cubism.editor-model.parameter-source.decimal-places", source()),
                    "Editor parameter decimal places are invalid."));
        }

        @Override
        public Optional<Float> snapEpsilon() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.snap-epsilon")) {
                return Optional.empty();
            }
            return Optional.of(number(resolver.invoke("cubism.editor-model.parameter-source.snap-epsilon", source())));
        }

        @Override
        public Optional<Float> interpolationEpsilon() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.interpolation-epsilon")) {
                return Optional.empty();
            }
            return Optional.of(
                    number(resolver.invoke("cubism.editor-model.parameter-source.interpolation-epsilon", source())));
        }

        @Override
        public Optional<String> description() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.description")) {
                return Optional.empty();
            }
            final Object value = resolver.invoke("cubism.editor-model.parameter-source.description", source());
            if (value == null) {
                return Optional.empty();
            }
            if (!(value instanceof String text)) {
                throw unavailable("Editor parameter description is invalid.");
            }
            return Optional.of(text);
        }

        @Override
        public ParameterType type() {
            return booleanValue(
                            resolver.invoke("cubism.editor-model.parameter-source.morph-target", source()),
                            "Editor parameter type is invalid.")
                    ? ParameterType.BLEND_SHAPE
                    : ParameterType.NORMAL;
        }

        @Override
        public Optional<Boolean> repeat() {
            return Optional.of(booleanValue(
                    resolver.invoke("cubism.editor-model.parameter-source.repeat", source()),
                    "Editor parameter repeat flag is invalid."));
        }

        @Override
        public Optional<Boolean> combined() {
            return Optional.of(booleanValue(
                    resolver.invoke("cubism.editor-model.parameter-source.combined", source()),
                    "Editor parameter combined flag is invalid."));
        }

        @Override
        public Optional<ParameterId> combinedWith() {
            return combinedAccess.partner(identity, model, id);
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
            current();
            return objectReadAccess.parameterBindings(
                    identity, modelGeneration.mint().source(), model, id);
        }

        @Override
        public void combineWith(final ParameterId partnerId) {
            combinedAccess.combine(identity, model, id, partnerId);
        }

        @Override
        public void uncombine() {
            combinedAccess.uncombine(identity, model, id);
        }

        @Override
        public float getValue() {
            return number(resolver.invoke(
                    "cubism.editor-model.parameter.value", current().parameter()));
        }

        @Override
        public float getMinimumValue() {
            return number(resolver.invoke("cubism.editor-model.parameter-source.minimum", source()));
        }

        @Override
        public float getMaximumValue() {
            return number(resolver.invoke("cubism.editor-model.parameter-source.maximum", source()));
        }

        @Override
        public float getDefaultValue() {
            return number(resolver.invoke("cubism.editor-model.parameter-source.default", source()));
        }

        @Override
        public void setValue(final float value) {
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                setParameterValue(identity, model, id, value);
                return null;
            });
        }

        @Override
        public void updateDefinition(final ParameterDefinition definition) {
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                updateParameterDefinition(identity, model, id, definition);
                return null;
            });
        }

        @Override
        public void updateDefinition(final ParameterDefinition definition, final ParameterMetadata metadata) {
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                updateParameterDefinition(identity, model, id, definition, metadata);
                return null;
            });
        }

        @Override
        public void setDecimalPlaces(final int decimalPlaces) {
            ParameterMetadata.validateDecimalPlaces(decimalPlaces);
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                setParameterDecimalPlaces(identity, model, id, decimalPlaces);
                return null;
            });
        }

        @Override
        public void setDescription(final String description) {
            Objects.requireNonNull(description, "description");
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                setParameterDescription(identity, model, id, description);
                return null;
            });
        }
    }

    static int integerValue(final Object value, final String message) {
        if (!(value instanceof Integer number)) {
            throw unavailable(message);
        }
        return number;
    }

    static float number(final Object value) {
        if (!(value instanceof Float number) || !Float.isFinite(number)) {
            throw unavailable("Editor parameter value is invalid.");
        }
        return number;
    }

    static boolean booleanValue(final Object value, final String message) {
        if (!(value instanceof Boolean flag)) {
            throw unavailable(message);
        }
        return flag;
    }

    /**
     * Facade selection read: the host selection guid list translated to model
     * object ids on the bound document. The read is gated by the
     * {@code cubism.editor-model.edit.selection.get-selected-objects} capability row and every
     * member it needs; when the row or any member is unverified — or no modeling document is
     * bound — the snapshot reports an empty selection rather than failing.
     *
     * @return the selected object ids in host order; empty when unavailable or nothing selected
     */
    public List<String> selectedObjectIds() {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorEditSelectionSelectorContract.ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorEditSelectionSelectorContract
                        .GET_SELECTED_OBJECTS_CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorEditSelectionSelectorContract
                        .GET_SELECTED_OBJECTS_REQUIRED_ALIASES)) {
            return List.of();
        }
        try {
            final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
            final Object document =
                    app == null ? null : resolver.invoke("cubism.editor-model.app-controller.current-document", app);
            if (!resolver.isInstance("cubism.editor-model.modeling-document.class", document)) {
                return List.of();
            }
            final Object source = resolver.invoke("cubism.editor-model.modeling-document.model-source", document);
            final Object updateManager = resolver.invoke("cubism.editor-model.app-controller.update-manager", app);
            if (source == null || updateManager == null) {
                return List.of();
            }
            final Object raw = resolver.invoke("cubism.editor-model.update-manager.selection-guid-list", updateManager);
            final java.util.Map<String, String> idByGuid = new java.util.HashMap<>();
            for (final Object object :
                    iterable(resolver.invoke("cubism.editor-model.model-source.all-objects", source))) {
                final String guid = nullableText(resolver.invoke(
                        "cubism.editor-model.guid.value",
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", object)));
                final String id = nullableText(resolver.invoke(
                        "cubism.editor-model.id.value",
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.id", object)));
                if (guid != null && id != null) {
                    idByGuid.put(guid, id);
                }
            }
            final java.util.ArrayList<String> ids = new java.util.ArrayList<>();
            for (final Object guid : iterable(raw)) {
                final String id = idByGuid.get(nullableText(resolver.invoke("cubism.editor-model.guid.value", guid)));
                if (id != null) {
                    ids.add(id);
                }
            }
            return List.copyOf(ids);
        } catch (RuntimeException failure) {
            return List.of();
        }
    }

    static Iterable<?> iterable(final Object value) {
        return value instanceof Iterable<?> iterable ? iterable : List.of();
    }

    static String nullableText(final Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    /** One bound parameter-table position; the model is held weakly so hints never pin a document. */
    record CreateParent(Object source, boolean deformer) {}
}
