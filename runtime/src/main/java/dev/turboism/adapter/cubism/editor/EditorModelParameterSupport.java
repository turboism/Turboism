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
import java.util.Map;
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

    abstract void applyTransientParameterValues(
            String expectedIdentity, Object expectedSource, Object expectedModel, Map<ParameterId, Float> values);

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
                coreHandles().newParameterRefreshCallbackCreate().construct(operation);
        final Object updated = coreHandles()
                .parameterPropertyEditorUpdateDefinition()
                .invoke(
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
        coreHandles().parameterPropertyEditorRebuildKeepValue().invoke(propertyEditor);
    }

    @Override
    Object source(final Object model, final ParameterId id) {
        return coreHandles().parameterSource().invoke(parameter(model, id).parameter());
    }

    ParameterDefinition definition(final Object source, final ParameterId id) {
        final Object rawName = coreHandles().parameterSourceName().invoke(source);
        if (!(rawName instanceof String name) || name.isBlank()) {
            throw unavailable("Editor parameter name is invalid.");
        }
        final boolean morphTarget = booleanValue(
                coreHandles().parameterSourceMorphTarget().invoke(source), "Editor parameter type is invalid.");
        return new ParameterDefinition(
                id,
                name,
                number(coreHandles().parameterSourceMinimum().invoke(source)),
                number(coreHandles().parameterSourceDefault().invoke(source)),
                number(coreHandles().parameterSourceMaximum().invoke(source)),
                morphTarget ? ParameterType.BLEND_SHAPE : ParameterType.NORMAL,
                booleanValue(
                        coreHandles().parameterSourceRepeat().invoke(source),
                        "Editor parameter repeat flag is invalid."));
    }

    boolean hasParameterBindings(final Object source) {
        final Object modelSource = coreHandles().parameterSourceModelSource().invoke(source);
        final Object parameterGuid = coreHandles().parameterSourceGuid().invoke(source);
        final Object rawObjects = coreHandles().modelSourceAllObjects().invoke(modelSource);
        if (!(rawObjects instanceof Iterable<?> objects)) {
            throw unavailable("Editor parameter binding collection is unavailable.");
        }
        for (Object object : objects) {
            if (!coreHandles().parameterControllableClass().isInstance(object)) {
                throw unavailable("Editor parameter binding object is invalid.");
            }
            final Object keyformGrid =
                    coreHandles().parameterControllableKeyformGrid().invoke(object);
            if (booleanValue(
                    coreHandles().keyformGridContainsParameter().invoke(keyformGrid, parameterGuid),
                    "Editor keyform binding state is unavailable.")) {
                return true;
            }
            final Object morphTargetSet =
                    coreHandles().parameterControllableMorphTargetSet().invoke(object);
            if (booleanValue(
                    coreHandles().morphTargetSetContainsParameter().invoke(morphTargetSet, parameterGuid),
                    "Editor morph-target binding state is unavailable.")) {
                return true;
            }
        }
        return false;
    }

    void refreshDefinitionUi(final Object operation) {
        coreHandles().parameterOperationRefresh().invoke(operation, Boolean.TRUE);
    }

    @Override
    void requireCurrent(final String expectedIdentity, final Object expectedModel) {
        modelGeneration.requireCurrent(expectedIdentity, expectedModel);
    }

    Iterable<?> nativeParameters(final Object model) {
        final Object set = coreHandles().modelParameterSet().invoke(model);
        final Object raw = coreHandles().parameterSetParameters().invoke(set);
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
            final Object rawId = coreHandles().parameterId().invoke(parameter);
            final String id = text(coreHandles().idValue().invoke(rawId));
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
                                coreHandles().parameterSource().invoke(value.parameter()), new ParameterId(value.id())))
                        .toList();
            }

            @Override
            public ParameterDefinition find(final ParameterId id) {
                Objects.requireNonNull(id, "id");
                requireCurrent(identity, model);
                final ParameterBinding value = parameter(model, id);
                return definition(coreHandles().parameterSource().invoke(value.parameter()), id);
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
        final Object rawId = coreHandles().parameterId().invoke(parameter);
        return id.equals(text(coreHandles().idValue().invoke(rawId)));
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

        @Override
        public void applyTransientValues(final Map<ParameterId, Float> values) {
            Objects.requireNonNull(values, "values");
            for (final Map.Entry<ParameterId, Float> entry : values.entrySet()) {
                Objects.requireNonNull(entry.getKey(), "parameterId");
                final Float target = Objects.requireNonNull(entry.getValue(), "value");
                if (!Float.isFinite(target.floatValue())) {
                    throw new IllegalArgumentException("value must be finite");
                }
            }
            EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                applyTransientParameterValues(identity, source, model, values);
                return null;
            });
        }
    }

    final class EditorParameter
            implements Parameter, dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded {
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
            this.authoringSource = coreHandles().parameterSource().invoke(binding.parameter());
        }

        private synchronized ParameterBinding current() {
            requireCurrent(identity, model);
            if (binding == null) {
                binding = parameter(model, id);
                authoringSource = coreHandles().parameterSource().invoke(binding.parameter());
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
            final Object rawId = coreHandles().parameterId().invoke(actual);
            if (!id.value().equals(text(coreHandles().idValue().invoke(rawId)))) {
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
                    && coreHandles().parameterSource().invoke(candidate) == authoringSource;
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
            final Object guid = coreHandles().parameterSourceGuid().invoke(source());
            return text(coreHandles().guidValue().invoke(guid));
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
            final Object value = coreHandles().parameterSourceName().invoke(source());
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
                    coreHandles().parameterSourceDecimalPlaces().invoke(source()),
                    "Editor parameter decimal places are invalid."));
        }

        @Override
        public Optional<Float> snapEpsilon() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.snap-epsilon")) {
                return Optional.empty();
            }
            return Optional.of(number(coreHandles().parameterSourceSnapEpsilon().invoke(source())));
        }

        @Override
        public Optional<Float> interpolationEpsilon() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.interpolation-epsilon")) {
                return Optional.empty();
            }
            return Optional.of(
                    number(coreHandles().parameterSourceInterpolationEpsilon().invoke(source())));
        }

        @Override
        public Optional<String> description() {
            if (!resolver.hasAlias("cubism.editor-model.parameter-source.description")) {
                return Optional.empty();
            }
            final Object value = coreHandles().parameterSourceDescription().invoke(source());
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
                            coreHandles().parameterSourceMorphTarget().invoke(source()),
                            "Editor parameter type is invalid.")
                    ? ParameterType.BLEND_SHAPE
                    : ParameterType.NORMAL;
        }

        @Override
        public Optional<Boolean> repeat() {
            return Optional.of(booleanValue(
                    coreHandles().parameterSourceRepeat().invoke(source()),
                    "Editor parameter repeat flag is invalid."));
        }

        @Override
        public Optional<Boolean> combined() {
            return Optional.of(booleanValue(
                    coreHandles().parameterSourceCombined().invoke(source()),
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
            return number(coreHandles().parameterValue().invoke(current().parameter()));
        }

        @Override
        public float getMinimumValue() {
            return number(coreHandles().parameterSourceMinimum().invoke(source()));
        }

        @Override
        public float getMaximumValue() {
            return number(coreHandles().parameterSourceMaximum().invoke(source()));
        }

        @Override
        public float getDefaultValue() {
            return number(coreHandles().parameterSourceDefault().invoke(source()));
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
            final Object app = coreHandles().appControllerInstance().invokeStatic();
            final Object document = app == null
                    ? null
                    : coreHandles().appControllerCurrentDocument().invoke(app);
            if (!coreHandles().modelingDocumentClass().isInstance(document)) {
                return List.of();
            }
            final Object source = coreHandles().modelingDocumentModelSource().invoke(document);
            final Object updateManager =
                    coreHandles().appControllerUpdateManager().invoke(app);
            if (source == null || updateManager == null) {
                return List.of();
            }
            final Object raw = coreHandles().updateManagerSelectionGuidList().invoke(updateManager);
            final java.util.Map<String, String> idByGuid = new java.util.HashMap<>();
            for (final Object object :
                    iterable(coreHandles().modelSourceAllObjects().invoke(source))) {
                final String guid = nullableText(coreHandles()
                        .guidValue()
                        .invoke(coreHandles().parameterControllableSourceGuid().invoke(object)));
                final String id = nullableText(coreHandles()
                        .idValue()
                        .invoke(coreHandles().parameterControllableSourceId().invoke(object)));
                if (guid != null && id != null) {
                    idByGuid.put(guid, id);
                }
            }
            final java.util.ArrayList<String> ids = new java.util.ArrayList<>();
            for (final Object guid : iterable(raw)) {
                final String id =
                        idByGuid.get(nullableText(coreHandles().guidValue().invoke(guid)));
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
