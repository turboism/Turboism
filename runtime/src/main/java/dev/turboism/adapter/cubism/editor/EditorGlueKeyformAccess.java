package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorGlueKeyformSelectorContract;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueKeyform;
import dev.turboism.sdk.cubism.model.GlueKeyformValues;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Stored-form Glue targeting; native transaction ownership remains with EditorObjectWriteAccess. */
final class EditorGlueKeyformAccess implements GlueKeyform {

    @FunctionalInterface
    interface Writer {
        void write(
                Object form,
                String property,
                String label,
                Runnable mutation,
                BooleanSupplier applied,
                Runnable compensation,
                BooleanSupplier restored);

        default boolean ownsParentRecovery() {
            return false;
        }
    }

    private final VerifiedMemberResolver resolver;
    private final GlueId id;
    private final Supplier<Object> currentSource;
    private final Object source;
    private final Object form;
    private final GlueAuthoringSnapshot layout;
    private final Selection selection;
    private final Optional<String> defaultFormGuid;
    private final Runnable requireTransaction;
    private final Writer writer;

    static GlueKeyform open(
            final VerifiedMemberResolver resolver,
            final GlueId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final Writer writer) {
        final List<Coordinate> input = List.copyOf(coordinates);
        return EditorHostThread.dispatch(
                "Glue ordinary keyform lookup",
                () -> new EditorGlueKeyformAccess(resolver, id, currentSource, input, requireTransaction, writer));
    }

    static void writeValues(
            final VerifiedMemberResolver resolver,
            final GlueId id,
            final Supplier<Object> currentSource,
            final GlueAuthoringSnapshot expected,
            final List<GlueKeyformValues> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(edits);
        if (input.size() > GlueAuthoringSnapshot.MAX_FORMS) {
            throw new IllegalArgumentException("Glue keyform batch exceeds form budget");
        }
        EditorHostThread.dispatch("Glue ordinary stored values batch", () -> {
            requireWriteAuthorized(resolver);
            requireTransaction.run();
            final Object source = currentSource.get();
            if (!new EditorGlueAuthoringReadAccess(resolver).read(id, source).equals(expected)) {
                throw stale();
            }
            final var access = new EditorGlueKeyformAccess(resolver, id, currentSource, requireTransaction, writer);
            if (access.source != source || !access.layout.equals(expected)) {
                throw stale();
            }
            access.writeBatchEntries(input);
            return null;
        });
    }

    private EditorGlueKeyformAccess(
            final VerifiedMemberResolver resolver,
            final GlueId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final Writer writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.source = Objects.requireNonNull(currentSource.get());
        this.requireTransaction = Objects.requireNonNull(requireTransaction);
        this.writer = Objects.requireNonNull(writer);
        this.layout = read();
        this.selection = select(layout, coordinates);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = nativeForm(selection.formGuid());
    }

    private EditorGlueKeyformAccess(
            final VerifiedMemberResolver resolver,
            final GlueId id,
            final Supplier<Object> currentSource,
            final Runnable requireTransaction,
            final Writer writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.source = Objects.requireNonNull(currentSource.get());
        this.requireTransaction = Objects.requireNonNull(requireTransaction);
        this.writer = Objects.requireNonNull(writer);
        this.layout = read();
        this.selection = null;
        this.defaultFormGuid = optionalDefaultFormGuid(layout);
        this.form = null;
    }

    @Override
    public List<Coordinate> coordinates() {
        return EditorHostThread.dispatch("Glue keyform coordinates", () -> {
            checked();
            return selection.coordinates();
        });
    }

    @Override
    public Form snapshot() {
        return EditorHostThread.dispatch("Glue keyform snapshot", () -> target(checked()));
    }

    @Override
    public boolean defaultKeyform() {
        return EditorHostThread.dispatch("Glue default keyform identity", () -> {
            checked();
            return isDefaultForm(selection.formGuid());
        });
    }

    @Override
    public void setIntensity(final float intensity) {
        if (!Float.isFinite(intensity) || intensity < 0.0f || intensity > 1.0f) {
            throw new IllegalArgumentException("ordinary Glue intensity outside 0..1");
        }
        EditorHostThread.dispatch("Glue stored keyform intensity edit", () -> {
            requireWriteAuthorized();
            requireTransaction.run();
            final GlueAuthoringSnapshot before = checked();
            requireNotDefaultForm(selection.formGuid());
            final Form old = target(before);
            if (Float.compare(old.intensity(), intensity) == 0) {
                return null;
            }
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(value.formGuid(), intensity)
                            : value)
                    .toList();
            final var expected = new GlueAuthoringSnapshot(
                    before.glueId(),
                    before.sourceGuid(),
                    before.drawableAGuid(),
                    before.drawableBGuid(),
                    before.bindVertexUids(),
                    before.weights(),
                    before.axes(),
                    before.cells(),
                    forms);
            final Set<String> admittedTargets = Set.of(selection.formGuid());
            writer.write(
                    form,
                    "intensity",
                    "Set Glue keyform intensity [" + selection.formGuid() + "]",
                    () -> {
                        checked();
                        setNativeIntensity(form, intensity);
                    },
                    () -> read().equals(expected),
                    () -> restoreSnapshot(before, admittedTargets),
                    () -> read().equals(before));
            return null;
        });
    }

    private void writeBatchEntries(final List<GlueKeyformValues> entries) {
        for (final var axis : layout.axes()) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous declared keys");
            }
        }
        final var cells = new HashMap<Map<String, Float>, Cell>();
        final var references = new HashMap<String, Integer>();
        for (final var cell : layout.cells()) {
            final var coords = tuple(cell.coordinates());
            if (cells.put(coords, cell) != null) {
                throw new IllegalArgumentException("duplicate grid tuple");
            }
            references.merge(cell.formGuid(), 1, Integer::sum);
        }
        final var formsByGuid = new HashMap<String, Form>();
        layout.forms().forEach(f -> formsByGuid.put(f.formGuid(), f));

        final var seenTuples = new HashSet<Map<String, Float>>();
        final var editedFormGuids = new HashSet<String>();
        final var intensities = new HashMap<String, Float>();

        for (final var entry : entries) {
            final var coordinates = tuple(entry.coordinates());
            if (coordinates.size() != layout.axes().size()
                    || layout.axes().stream()
                            .anyMatch(a -> !coordinates.containsKey(a.parameterGuid())
                                    || !a.keys().contains(coordinates.get(a.parameterGuid())))) {
                throw new IllegalArgumentException("batch requires every declared parameter/key");
            }
            if (!seenTuples.add(coordinates)) {
                throw new IllegalArgumentException("duplicate batch coordinate target");
            }
            final var cell = cells.get(coordinates);
            if (cell == null || !cell.formGuid().equals(entry.formGuid())) {
                throw new IllegalArgumentException("missing or mismatched batch target");
            }
            if (references.getOrDefault(entry.formGuid(), 0) != 1) {
                throw new IllegalArgumentException("ordinary Glue keyform aliases another cell");
            }
            requireNotDefaultForm(entry.formGuid());
            if (!formsByGuid.containsKey(entry.formGuid())) {
                throw new IllegalArgumentException("missing stored Glue form");
            }
            entry.intensity().ifPresent(value -> intensities.put(entry.formGuid(), value));
            editedFormGuids.add(entry.formGuid());
        }

        final var expected = new GlueAuthoringSnapshot(
                layout.glueId(),
                layout.sourceGuid(),
                layout.drawableAGuid(),
                layout.drawableBGuid(),
                layout.bindVertexUids(),
                layout.weights(),
                layout.axes(),
                layout.cells(),
                layout.forms().stream()
                        .map(f -> intensities.containsKey(f.formGuid())
                                ? new Form(f.formGuid(), intensities.get(f.formGuid()))
                                : f)
                        .toList());
        if (expected.equals(layout)) {
            return;
        }
        final Map<String, Object> nativeForms = nativeForms();
        if (!nativeForms
                .keySet()
                .equals(layout.forms().stream().map(Form::formGuid).collect(Collectors.toSet()))) {
            throw stale();
        }
        final Set<String> admittedTargets = Set.copyOf(editedFormGuids);
        final Object anchorForm = nativeForms.get(admittedTargets.iterator().next());
        writer.write(
                anchorForm,
                "keyformValuesBatch",
                "Set Glue ordinary keyform values",
                () -> {
                    if (!read().equals(layout)) {
                        throw stale();
                    }
                    requireFormIdentities(nativeForms);
                    for (final var old : layout.forms()) {
                        final var intensity = intensities.get(old.formGuid());
                        if (intensity != null && Float.compare(intensity, old.intensity()) != 0) {
                            setNativeIntensity(nativeForms.get(old.formGuid()), intensity);
                        }
                    }
                },
                () -> {
                    requireFormIdentities(nativeForms);
                    return read().equals(expected);
                },
                () -> {
                    requireFormIdentities(nativeForms);
                    restoreSnapshot(layout, admittedTargets);
                },
                () -> read().equals(layout));
    }

    private void restoreSnapshot(final GlueAuthoringSnapshot before, final Set<String> admittedTargets) {
        final GlueAuthoringSnapshot now = read();
        if (!sameLayout(before, now)) {
            throw stale();
        }
        final Map<String, Integer> references = new HashMap<>();
        before.cells().forEach(cell -> references.merge(cell.formGuid(), 1, Integer::sum));
        final Set<String> restorable = new HashSet<>();
        for (final var entry : references.entrySet()) {
            final String guid = entry.getKey();
            final boolean independentNonDefault = entry.getValue() == 1 && !isDefaultForm(guid);
            if (independentNonDefault || admittedTargets.contains(guid)) {
                restorable.add(guid);
            }
        }
        for (int i = 0; i < before.forms().size(); i++) {
            final Form old = before.forms().get(i);
            if (!writer.ownsParentRecovery()
                    && !restorable.contains(old.formGuid())
                    && !old.equals(now.forms().get(i))) {
                return;
            }
        }
        for (int i = 0; i < before.forms().size(); i++) {
            final Form old = before.forms().get(i);
            final Form current = now.forms().get(i);
            if (Float.compare(old.intensity(), current.intensity()) != 0) {
                setNativeIntensity(nativeForm(old.formGuid()), old.intensity());
            }
        }
    }

    private boolean isDefaultForm(final String formGuid) {
        return defaultFormGuid.map(formGuid::equals).orElse(false);
    }

    private void requireNotDefaultForm(final String formGuid) {
        if (isDefaultForm(formGuid)) {
            throw new UnsupportedOperationException(
                    "default Glue keyform cannot be edited through ordinary keyform writes");
        }
    }

    private Map<String, Object> nativeForms() {
        if (currentSource.get() != source) {
            throw stale();
        }
        final Object grid = resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        final Object raw = resolver.invoke("cubism.editor-model.glue-source.keyforms", source);
        if (!(raw instanceof List<?> forms)) {
            throw stale();
        }
        final var result = new HashMap<String, Object>();
        for (final var candidate : forms) {
            final Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", candidate);
            final Object gridRows =
                    resolver.invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid);
            if (!(gridRows instanceof List<?> rows) || rows.isEmpty()) {
                continue;
            }
            final Object value = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (!(value instanceof String text) || result.putIfAbsent(text, candidate) != null) {
                throw stale();
            }
        }
        return result;
    }

    private void requireFormIdentities(final Map<String, Object> expected) {
        final var current = nativeForms();
        if (!current.keySet().equals(expected.keySet())
                || expected.entrySet().stream().anyMatch(e -> current.get(e.getKey()) != e.getValue())) {
            throw stale();
        }
    }

    private GlueAuthoringSnapshot checked() {
        final GlueAuthoringSnapshot now = read();
        if (!sameLayout(layout, now)
                || !selection.equals(select(now, selection.coordinates()))
                || nativeForm(selection.formGuid()) != form) {
            throw stale();
        }
        return now;
    }

    private GlueAuthoringSnapshot read() {
        if (currentSource.get() != source) {
            throw stale();
        }
        return new EditorGlueAuthoringReadAccess(resolver).read(id, source);
    }

    private Object nativeForm(final String guid) {
        final Object raw = resolver.invoke("cubism.editor-model.glue-source.keyforms", source);
        if (!(raw instanceof List<?> forms)) {
            throw stale();
        }
        Object found = null;
        for (final Object candidate : forms) {
            final Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", candidate);
            final Object value = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (guid.equals(value)) {
                if (found != null) {
                    throw stale();
                }
                found = candidate;
            }
        }
        if (found == null) {
            throw stale();
        }
        return found;
    }

    private void setNativeIntensity(final Object target, final float intensity) {
        resolver.invoke("cubism.editor-model.glue-form.set-intensity", target, Float.valueOf(intensity));
    }

    private void requireWriteAuthorized() {
        requireWriteAuthorized(resolver);
    }

    private static void requireWriteAuthorized(final VerifiedMemberResolver resolver) {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorGlueKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorGlueKeyformSelectorContract.CAPABILITY_ID,
                        EditorGlueKeyformSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException("verified stored Glue keyform editing is unavailable");
        }
    }

    private Form target(final GlueAuthoringSnapshot snapshot) {
        return snapshot.forms().stream()
                .filter(value -> value.formGuid().equals(selection.formGuid()))
                .findFirst()
                .orElseThrow(EditorGlueKeyformAccess::stale);
    }

    static Selection select(final GlueAuthoringSnapshot snapshot, final List<Coordinate> coordinates) {
        final Map<String, Float> requested = tuple(coordinates);
        if (requested.size() != snapshot.axes().size()) {
            throw new IllegalArgumentException("ordinary Glue keyform requires every bound dimension");
        }
        for (final var axis : snapshot.axes()) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous declared keys");
            }
            final Float key = requested.get(axis.parameterGuid());
            if (key == null || !axis.keys().contains(key)) {
                throw new IllegalArgumentException("ordinary coordinate is not a declared key");
            }
        }
        final Map<Map<String, Float>, Cell> cells = new HashMap<>();
        final Map<String, Integer> references = new HashMap<>();
        for (final Cell cell : snapshot.cells()) {
            if (cells.put(tuple(cell.coordinates()), cell) != null) {
                throw new IllegalArgumentException("duplicate ordinary keyform tuple");
            }
            references.merge(cell.formGuid(), 1, Integer::sum);
        }
        final Cell target = cells.get(requested);
        if (target == null) {
            throw new NoSuchElementException("ordinary Glue keyform cell is missing");
        }
        if (references.get(target.formGuid()) != 1) {
            throw new IllegalArgumentException("ordinary Glue keyform aliases another cell");
        }
        return new Selection(
                coordinates.stream()
                        .sorted(Comparator.comparing(Coordinate::parameterGuid))
                        .toList(),
                target.formGuid(),
                optionalDefaultFormGuid(snapshot, cells));
    }

    private static Optional<String> optionalDefaultFormGuid(final GlueAuthoringSnapshot snapshot) {
        final Map<Map<String, Float>, Cell> cells = new HashMap<>();
        for (final Cell cell : snapshot.cells()) {
            if (cells.put(tuple(cell.coordinates()), cell) != null) {
                throw new IllegalArgumentException("duplicate ordinary keyform tuple");
            }
        }
        return optionalDefaultFormGuid(snapshot, cells);
    }

    private static Optional<String> optionalDefaultFormGuid(
            final GlueAuthoringSnapshot snapshot, final Map<Map<String, Float>, Cell> cells) {
        final Map<String, Float> defaults = new HashMap<>();
        for (final var axis : snapshot.axes()) {
            if (!axis.keys().contains(axis.defaultValue())) {
                return Optional.empty();
            }
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        final Cell base = cells.get(defaults);
        return base == null ? Optional.empty() : Optional.of(base.formGuid());
    }

    private static Map<String, Float> tuple(final List<Coordinate> coordinates) {
        final Map<String, Float> result = new HashMap<>();
        for (final Coordinate coordinate : List.copyOf(coordinates)) {
            if (result.put(coordinate.parameterGuid(), coordinate.value()) != null) {
                throw new IllegalArgumentException("duplicate ordinary coordinate dimension");
            }
        }
        return Map.copyOf(result);
    }

    static boolean sameLayout(final GlueAuthoringSnapshot before, final GlueAuthoringSnapshot after) {
        return before.glueId().equals(after.glueId())
                && before.sourceGuid().equals(after.sourceGuid())
                && before.drawableAGuid().equals(after.drawableAGuid())
                && before.drawableBGuid().equals(after.drawableBGuid())
                && before.bindVertexUids().equals(after.bindVertexUids())
                && before.weights().equals(after.weights())
                && before.axes().equals(after.axes())
                && before.cells().equals(after.cells())
                && before.forms().stream()
                        .map(Form::formGuid)
                        .toList()
                        .equals(after.forms().stream().map(Form::formGuid).toList());
    }

    private static IllegalStateException stale() {
        return new IllegalStateException("stored Glue keyform reference or layout is stale");
    }

    record Selection(List<Coordinate> coordinates, String formGuid, Optional<String> defaultFormGuid) {}
}
