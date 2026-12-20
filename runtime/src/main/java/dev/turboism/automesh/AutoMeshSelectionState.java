package dev.turboism.automesh;

import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Selection the native Auto Mesh Generate entry shows: the running algorithm plus the parameter
 * values, preset list and preset name last used for each algorithm.
 *
 * <p>The algorithm choice is session state and delegates to {@link AutoMeshSessionAlgorithms}, so
 * it survives a plugin reload exactly like the catalog's own selection. The values are UI state
 * owned here and kept as canonical text, because one codec — {@link AutoMeshValueCodec} — must own
 * every conversion between declared bounds and the text a compute function receives.</p>
 *
 * <p>The preset list a plugin declares is a starting point, not the user's own list. As soon as the
 * user edits, adds, saves, renames or deletes one preset, the algorithm's list belongs to the user
 * and {@link #presets} answers that list instead. An edit updates the selected preset directly, so
 * there is no separate hand-edited placeholder preset. Every change is written through {@link
 * AutoMeshPresetStore}, because a preset must survive an Editor restart; the constructor restores
 * that persisted state so the Editor loads it at startup.</p>
 *
 * <p>Public methods synchronize on this instance, so the selector row and plugin calls may use
 * the same state from different threads. A change reaches the next confirmation of the native
 * Auto Mesh Generate entry; the open popup refreshes when it reads the state again.</p>
 */
public final class AutoMeshSelectionState {

    private final AutoMeshSessionAlgorithms session;
    private final AutoMeshPresetStore store;
    private final Map<String, Map<String, String>> lastValues = new HashMap<>();
    private final Map<String, String> presetNames = new HashMap<>();
    private final Map<String, String> overwriteTargetNames = new HashMap<>();
    private final Map<String, List<AlgorithmPreset>> customizedPresets = new HashMap<>();

    public AutoMeshSelectionState(final AutoMeshSessionAlgorithms session) {
        this(session, AutoMeshPresetStore.inMemory());
    }

    /**
     * Creates the selection of one session and loads the persisted preset state.
     *
     * @param session the session listing and algorithm selection this state delegates to
     * @param store the persistence the preset list and the last-used values are read from and written
     *     to
     */
    public AutoMeshSelectionState(final AutoMeshSessionAlgorithms session, final AutoMeshPresetStore store) {
        this.session = Objects.requireNonNull(session, "session");
        this.store = Objects.requireNonNull(store, "store");
        restore(store.load());
    }

    /**
     * Rewrites a freshly migrated legacy store once the live plugin schemas are registered.
     *
     * <p>The legacy properties format carries no scalar types. A migration therefore starts with
     * inferred XML tags and is rewritten with descriptor-derived tags after the plugin load wave
     * finishes, so a decimal parameter with integral canonical text stays {@code <d>}.</p>
     */
    public synchronized void flushLegacyMigration() {
        if (store.consumeLegacyMigration()) {
            persist();
        }
    }

    /** @return the algorithm the native entry runs now, or empty for the Editor's own generator */
    public synchronized Optional<String> selectedAlgorithmId() {
        return session.selectedAlgorithmId();
    }

    /**
     * Resolves one algorithm of this session.
     *
     * @param algorithmId the algorithm id to resolve
     * @return the live algorithm, or empty when the id is unregistered
     */
    public synchronized Optional<AutoMeshAlgorithm> find(final String algorithmId) {
        return session.find(algorithmId);
    }

    /**
     * Requests the algorithm the native entry runs and selects its first preset when none is
     * selected yet.
     *
     * <p>A preset list without a placeholder needs one live selection before a parameter edit can
     * write anywhere. A restored selection is kept; otherwise the first declared or custom preset
     * becomes the active target.</p>
     *
     * @param algorithmId the algorithm to select; a native value restores the Editor's generator
     */
    public synchronized void selectAlgorithm(final String algorithmId) {
        session.select(algorithmId);
        final Optional<AutoMeshAlgorithm> selected =
                selectedAlgorithmId().flatMap(session::find).filter(algorithm -> !algorithm.isNative());
        if (selected.isPresent()) {
            ensureSelectedPreset(selected.get());
        }
    }

    /**
     * Returns the complete canonical value set a run of {@code algorithm} receives.
     *
     * @param algorithm the algorithm whose schema bounds every value
     * @return every declared parameter with its last-used or default canonical value
     */
    public synchronized Map<String, String> parameterValues(final AutoMeshAlgorithm algorithm) {
        Objects.requireNonNull(algorithm, "algorithm");
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        return codec.resolve(declaredValues(codec, valuesOf(algorithm.id())));
    }

    /**
     * Reports the preset the user selected for {@code algorithmId}.
     *
     * <p>A parameter edit updates that preset and keeps it selected, so the returned name stays
     * present while the user tunes its values. The value is empty only when no preset exists or no
     * preset was chosen yet.</p>
     *
     * @param algorithmId the algorithm to inspect
     * @return the chosen preset name, or empty when no live preset is selected
     */
    public synchronized Optional<String> selectedPresetName(final String algorithmId) {
        final String chosen = presetNames.get(algorithmId);
        if (chosen == null) {
            return Optional.empty();
        }
        final Optional<AutoMeshAlgorithm> algorithm = session.find(algorithmId);
        if (algorithm.isPresent()
                && presets(algorithm.get()).stream()
                        .noneMatch(preset -> preset.name().equals(chosen))) {
            presetNames.remove(algorithmId);
            overwriteTargetNames.remove(algorithmId);
            return Optional.empty();
        }
        return Optional.of(chosen);
    }

    /**
     * Reports the preset an overwrite action writes into.
     *
     * <p>The target is the selected preset or the last preset the user saved. The method returns
     * empty when the target preset no longer exists in the live preset list.</p>
     *
     * @param algorithmId the algorithm to inspect
     * @return the overwrite target preset name, or empty when no live target exists
     */
    public synchronized Optional<String> overwritePresetName(final String algorithmId) {
        final String target = overwriteTargetNames.get(algorithmId);
        if (target == null) {
            return Optional.empty();
        }
        final Optional<AutoMeshAlgorithm> algorithm = session.find(algorithmId);
        if (algorithm.isPresent()
                && presets(algorithm.get()).stream()
                        .noneMatch(preset -> preset.name().equals(target))) {
            overwriteTargetNames.remove(algorithmId);
            return Optional.empty();
        }
        return Optional.of(target);
    }

    /**
     * Lists the presets {@code algorithm} offers now.
     *
     * <p>A customized list is sanitized against the live schema, because a plugin update can drop
     * or rename a parameter between two Editor sessions. A stored value the schema no longer
     * declares cannot reach a compute function, so it is discarded instead of failing the list.</p>
     *
     * @param algorithm the algorithm whose presets are listed
     * @return the user's preset list when customized, the declared list otherwise
     */
    public synchronized List<AlgorithmPreset> presets(final AutoMeshAlgorithm algorithm) {
        Objects.requireNonNull(algorithm, "algorithm");
        final List<AlgorithmPreset> stored = customizedPresets.get(algorithm.id());
        if (stored == null) {
            return algorithm.presets();
        }
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        final List<AlgorithmPreset> sanitized = new ArrayList<>(stored.size());
        for (final AlgorithmPreset preset : stored) {
            final Map<String, String> declared = declaredValues(codec, preset.values());
            if (declared.isEmpty() && !algorithm.parameters().isEmpty()) {
                // Nothing this schema declares survived, so the preset would run the plain defaults.
                continue;
            }
            sanitized.add(new AlgorithmPreset(preset.name(), codec.resolve(declared)));
        }
        return List.copyOf(sanitized);
    }

    /**
     * Applies one preset of {@code algorithm} and records it as the chosen preset.
     *
     * @param algorithm the algorithm that declares the preset
     * @param presetName the preset to apply
     * @throws IllegalArgumentException when the algorithm lists no preset with that name
     */
    public synchronized void selectPreset(final AutoMeshAlgorithm algorithm, final String presetName) {
        Objects.requireNonNull(algorithm, "algorithm");
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        final AlgorithmPreset preset = presets(algorithm).stream()
                .filter(candidate -> candidate.name().equals(presetName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "algorithm " + algorithm.id() + " declares no preset named " + presetName));
        final LinkedHashMap<String, String> values = new LinkedHashMap<>();
        preset.values()
                .forEach((parameterId, value) -> values.put(parameterId, codec.canonicalize(parameterId, value)));
        lastValues.put(algorithm.id(), Collections.unmodifiableMap(values));
        presetNames.put(algorithm.id(), preset.name());
        overwriteTargetNames.put(algorithm.id(), preset.name());
        persist();
    }

    /**
     * Records one edited value in the working set and in the selected preset.
     *
     * <p>The selected preset stays selected and receives the new complete value set, so a live edit
     * never falls back to a separate placeholder state. The updated state is persisted at once.</p>
     *
     * @param algorithm the algorithm that declares the parameter
     * @param parameterId the declared parameter to change
     * @param value the value text; it is canonicalized and validated against the descriptor
     * @throws IllegalArgumentException when the parameter is undeclared or the value is invalid
     */
    public synchronized void setParameterValue(
            final AutoMeshAlgorithm algorithm, final String parameterId, final String value) {
        Objects.requireNonNull(algorithm, "algorithm");
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        final LinkedHashMap<String, String> values = new LinkedHashMap<>(parameterValues(algorithm));
        values.put(parameterId, codec.canonicalize(parameterId, value));
        recordValues(algorithm, codec.resolve(values), true);
    }

    /**
     * Records a whole accepted value set and persists it into the selected preset.
     *
     * <p>A dialog session commits every row at once, so a preset stays selected and keeps its
     * values when the user merely reopened the dialog and pressed OK.</p>
     *
     * @param algorithm the algorithm that declares the parameters
     * @param values the values to store; every id must be declared and every value valid
     * @throws IllegalArgumentException when an id is undeclared or a value is invalid
     */
    public synchronized void setParameterValues(final AutoMeshAlgorithm algorithm, final Map<String, String> values) {
        storeValues(algorithm, values, true);
    }

    /**
     * Records a whole accepted value set without writing the preset store.
     *
     * <p>An inline control reports every step of one drag, and each store write forces the preset
     * file. A caller that reports such a stream keeps the selection and selected preset current here
     * and persists the final set with {@link #setParameterValues} once the stream ends. The next run
     * already sees the streamed value, so only the durability waits.</p>
     *
     * @param algorithm the algorithm that declares the parameters
     * @param values the values to store; every id must be declared and every value valid
     * @throws IllegalArgumentException when an id is undeclared or a value is invalid
     */
    public synchronized void setParameterValuesTransient(
            final AutoMeshAlgorithm algorithm, final Map<String, String> values) {
        storeValues(algorithm, values, false);
    }

    private void storeValues(
            final AutoMeshAlgorithm algorithm, final Map<String, String> values, final boolean persist) {
        Objects.requireNonNull(algorithm, "algorithm");
        Objects.requireNonNull(values, "values");
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        final LinkedHashMap<String, String> canonical = new LinkedHashMap<>();
        values.forEach((parameterId, value) -> canonical.put(parameterId, codec.canonicalize(parameterId, value)));
        recordValues(algorithm, codec.resolve(canonical), persist);
    }

    private void recordValues(
            final AutoMeshAlgorithm algorithm, final Map<String, String> resolved, final boolean persist) {
        lastValues.put(algorithm.id(), Collections.unmodifiableMap(new LinkedHashMap<>(resolved)));
        updateSelectedPreset(algorithm, resolved);
        if (persist) {
            persist();
        }
    }

    /**
     * Saves the current values as a preset, replacing the preset of the same name.
     *
     * @param algorithm the algorithm the preset belongs to
     * @param presetName the preset name; it is trimmed and must not be blank
     * @param values the values to save
     * @return the saved preset with its complete canonical value set
     * @throws IllegalArgumentException when the name is blank or a value fails its descriptor
     */
    public synchronized AlgorithmPreset savePreset(
            final AutoMeshAlgorithm algorithm, final String presetName, final Map<String, String> values) {
        Objects.requireNonNull(algorithm, "algorithm");
        final String trimmedName = requirePresetName(presetName, "presetName");
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        final Map<String, String> canonical = codec.resolve(Objects.requireNonNull(values, "values"));
        final AlgorithmPreset saved = new AlgorithmPreset(trimmedName, canonical);
        final List<AlgorithmPreset> updated = new ArrayList<>(presets(algorithm));
        final int existing = indexOf(updated, trimmedName);
        if (existing >= 0) {
            updated.set(existing, saved);
        } else {
            updated.add(saved);
        }
        customizedPresets.put(algorithm.id(), List.copyOf(updated));
        lastValues.put(algorithm.id(), canonical);
        presetNames.put(algorithm.id(), trimmedName);
        overwriteTargetNames.put(algorithm.id(), trimmedName);
        persist();
        return saved;
    }

    /**
     * Renames one preset of {@code algorithm} and keeps the selection pointing at it.
     *
     * @param algorithm the algorithm the preset belongs to
     * @param oldName the preset to rename
     * @param newName the new name; it is trimmed and must not be blank
     * @return the renamed preset, carrying the unchanged values
     * @throws IllegalArgumentException when a name is blank, {@code oldName} is unknown, or
     *     {@code newName} already names another preset
     */
    public synchronized AlgorithmPreset renamePreset(
            final AutoMeshAlgorithm algorithm, final String oldName, final String newName) {
        Objects.requireNonNull(algorithm, "algorithm");
        final String trimmedNewName = requirePresetName(newName, "newName");
        final List<AlgorithmPreset> current = new ArrayList<>(presets(algorithm));
        final int index = indexOf(current, oldName);
        if (index < 0) {
            throw new IllegalArgumentException("algorithm " + algorithm.id() + " declares no preset named " + oldName);
        }
        final int conflicting = indexOf(current, trimmedNewName);
        if (conflicting >= 0 && conflicting != index) {
            throw new IllegalArgumentException(
                    "algorithm " + algorithm.id() + " already declares a preset named " + trimmedNewName);
        }
        final AlgorithmPreset renamed =
                new AlgorithmPreset(trimmedNewName, current.get(index).values());
        current.set(index, renamed);
        customizedPresets.put(algorithm.id(), List.copyOf(current));
        if (oldName != null && oldName.equals(presetNames.get(algorithm.id()))) {
            presetNames.put(algorithm.id(), trimmedNewName);
        }
        if (oldName != null && oldName.equals(overwriteTargetNames.get(algorithm.id()))) {
            overwriteTargetNames.put(algorithm.id(), trimmedNewName);
        }
        persist();
        return renamed;
    }

    /**
     * Deletes one preset of {@code algorithm}.
     *
     * <p>A deleted preset that was selected hands the selection to its remaining neighbour, because
     * the user's intent was to keep the parameter set they saw, not to fall back to the defaults.</p>
     *
     * @param algorithm the algorithm the preset belongs to
     * @param presetName the preset to delete
     * @return {@code true} when the preset existed and is gone
     */
    public synchronized boolean deletePreset(final AutoMeshAlgorithm algorithm, final String presetName) {
        Objects.requireNonNull(algorithm, "algorithm");
        final List<AlgorithmPreset> remaining = new ArrayList<>(presets(algorithm));
        final int index = indexOf(remaining, presetName);
        if (index < 0) {
            return false;
        }
        remaining.remove(index);
        customizedPresets.put(algorithm.id(), List.copyOf(remaining));
        final boolean targetRemoved = presetName != null
                && (presetName.equals(presetNames.get(algorithm.id()))
                        || presetName.equals(overwriteTargetNames.get(algorithm.id())));
        if (targetRemoved) {
            presetNames.remove(algorithm.id());
            overwriteTargetNames.remove(algorithm.id());
            if (!remaining.isEmpty()) {
                selectPreset(algorithm, remaining.get(Math.max(0, index - 1)).name());
            }
        }
        persist();
        return true;
    }

    /**
     * Drops the customized preset list and returns to what the plugin declared.
     *
     * <p>Restoring the defaults is the only way back to a list a plugin update can rotate, so the
     * first declared preset becomes the selection whenever one exists.</p>
     *
     * @param algorithm the algorithm whose preset list is restored
     * @return the restored preset list
     */
    public synchronized List<AlgorithmPreset> restoreDefaultPresets(final AutoMeshAlgorithm algorithm) {
        Objects.requireNonNull(algorithm, "algorithm");
        customizedPresets.remove(algorithm.id());
        overwriteTargetNames.remove(algorithm.id());
        if (algorithm.presets().isEmpty()) {
            presetNames.remove(algorithm.id());
            lastValues.remove(algorithm.id());
            persist();
        } else {
            selectPreset(algorithm, algorithm.presets().get(0).name());
        }
        return presets(algorithm);
    }

    private void restore(final AutoMeshPresetStore.Snapshot snapshot) {
        snapshot.algorithms().forEach((algorithmId, state) -> {
            if (state.customized()) {
                customizedPresets.put(algorithmId, List.copyOf(state.presets()));
            }
            state.selectedPreset().ifPresent(name -> {
                presetNames.put(algorithmId, name);
                overwriteTargetNames.put(algorithmId, name);
            });
            if (!state.values().isEmpty()) {
                lastValues.put(algorithmId, Map.copyOf(state.values()));
            }
        });
    }

    /**
     * Writes the current preset state and returns the folder that holds the store file.
     *
     * <p>Revealing the save location needs the persisted file to exist even when the current
     * selection came only from plugin defaults.</p>
     *
     * @return the preset store folder, or empty when persistence is in-memory
     */
    public synchronized Optional<Path> persistPresetLocation() {
        final Optional<Path> file = store.file();
        if (file.isEmpty()) {
            return Optional.empty();
        }
        persist();
        return file.map(Path::getParent).filter(Objects::nonNull);
    }

    private void persist() {
        final Set<String> algorithmIds = new HashSet<>(customizedPresets.keySet());
        algorithmIds.addAll(presetNames.keySet());
        algorithmIds.addAll(lastValues.keySet());
        final Map<String, AutoMeshPresetStore.AlgorithmState> states = new HashMap<>();
        for (final String algorithmId : algorithmIds) {
            states.put(
                    algorithmId,
                    new AutoMeshPresetStore.AlgorithmState(
                            customizedPresets.containsKey(algorithmId),
                            customizedPresets.getOrDefault(algorithmId, List.of()),
                            Optional.ofNullable(presetNames.get(algorithmId)),
                            lastValues.getOrDefault(algorithmId, Map.of())));
        }
        store.save(new AutoMeshPresetStore.Snapshot(states), valueSchemas(algorithmIds));
    }

    private Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> valueSchemas(final Set<String> algorithmIds) {
        final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> schemas = new HashMap<>();
        for (final String algorithmId : algorithmIds) {
            session.find(algorithmId).ifPresent(algorithm -> {
                final Map<String, AutoMeshPresetStore.ValueSchema> parameterSchemas = new LinkedHashMap<>();
                for (final AlgorithmParameterDescriptor descriptor : algorithm.parameters()) {
                    parameterSchemas.put(descriptor.id(), valueSchema(descriptor));
                }
                schemas.put(algorithmId, parameterSchemas);
            });
        }
        return schemas;
    }

    private static AutoMeshPresetStore.ValueSchema valueSchema(final AlgorithmParameterDescriptor descriptor) {
        if (descriptor instanceof AlgorithmParameterDescriptor.IntParameter) {
            return scalarSchema(AutoMeshPresetStore.ValueType.INTEGER);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.DoubleParameter) {
            return scalarSchema(AutoMeshPresetStore.ValueType.DECIMAL);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.BoolParameter) {
            return scalarSchema(AutoMeshPresetStore.ValueType.BOOLEAN);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.ObjectParameter object) {
            final Map<String, AutoMeshPresetStore.ValueSchema> fields = new LinkedHashMap<>();
            for (final AlgorithmParameterDescriptor field : object.fields()) {
                fields.put(field.id(), valueSchema(field));
            }
            return new AutoMeshPresetStore.ValueSchema.ObjectValue(fields);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.ArrayParameter array) {
            return new AutoMeshPresetStore.ValueSchema.ArrayValue(valueSchema(array.element()));
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.MapParameter map) {
            return new AutoMeshPresetStore.ValueSchema.MapValue(valueSchema(map.value()));
        }
        return scalarSchema(AutoMeshPresetStore.ValueType.TEXT);
    }

    private static AutoMeshPresetStore.ValueSchema scalarSchema(final AutoMeshPresetStore.ValueType type) {
        return new AutoMeshPresetStore.ValueSchema.ScalarValue(type);
    }

    /**
     * Writes one accepted value set into the selected preset while keeping it selected.
     *
     * <p>The preset list is materialized once so the user's selected values survive an Editor
     * restart. An unchanged value set leaves the declared list untouched.</p>
     */
    private void updateSelectedPreset(final AutoMeshAlgorithm algorithm, final Map<String, String> resolved) {
        final String selected = presetNames.get(algorithm.id());
        if (selected == null) {
            return;
        }
        final List<AlgorithmPreset> current = new ArrayList<>(presets(algorithm));
        final int index = indexOf(current, selected);
        if (index < 0) {
            presetNames.remove(algorithm.id());
            overwriteTargetNames.remove(algorithm.id());
            return;
        }
        final AutoMeshValueCodec codec = AutoMeshValueCodec.forAlgorithm(algorithm);
        final Map<String, String> existing =
                codec.resolve(declaredValues(codec, current.get(index).values()));
        if (existing.equals(resolved)) {
            return;
        }
        current.set(index, new AlgorithmPreset(selected, resolved));
        customizedPresets.put(algorithm.id(), List.copyOf(current));
    }

    /** Selects the first live preset when {@code algorithm} has no selected preset yet. */
    private void ensureSelectedPreset(final AutoMeshAlgorithm algorithm) {
        final List<AlgorithmPreset> available = presets(algorithm);
        if (available.isEmpty()) {
            presetNames.remove(algorithm.id());
            overwriteTargetNames.remove(algorithm.id());
            return;
        }
        final String chosen = presetNames.get(algorithm.id());
        if (chosen != null && indexOf(available, chosen) >= 0) {
            return;
        }
        selectPreset(algorithm, available.get(0).name());
    }

    /**
     * Keeps only the stored values the live schema declares and can canonicalize.
     *
     * <p>A persisted value outlives the plugin build that wrote it, so an undeclared id or an
     * out-of-range value is discarded instead of failing the whole parameter set.</p>
     */
    private static Map<String, String> declaredValues(
            final AutoMeshValueCodec codec, final Map<String, String> stored) {
        final LinkedHashMap<String, String> declared = new LinkedHashMap<>();
        stored.forEach((parameterId, value) -> {
            try {
                declared.put(parameterId, codec.canonicalize(parameterId, value));
            } catch (IllegalArgumentException unusable) {
                // Undeclared or invalid: the parameter keeps its declared default instead.
            }
        });
        return declared;
    }

    private static int indexOf(final List<AlgorithmPreset> presets, final String name) {
        for (int index = 0; index < presets.size(); index++) {
            if (presets.get(index).name().equals(name)) {
                return index;
            }
        }
        return -1;
    }

    private static String requirePresetName(final String name, final String field) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return name.trim();
    }

    private Map<String, String> valuesOf(final String algorithmId) {
        return lastValues.getOrDefault(algorithmId, Map.of());
    }
}
