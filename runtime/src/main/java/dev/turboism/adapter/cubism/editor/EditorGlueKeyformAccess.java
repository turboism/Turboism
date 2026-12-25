package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.Selection;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Stored-form Glue targeting; native transaction ownership remains with EditorObjectWriteAccess. */
final class EditorGlueKeyformAccess implements GlueKeyform {
    private static final String KEYFORMS_ALIAS = "cubism.editor-model.glue-source.keyforms";
    private static final String WRITE_UNAVAILABLE = "verified stored Glue keyform editing is unavailable";
    private static final String DEFAULT_EDIT_DENIED =
            "default Glue keyform cannot be edited through ordinary keyform writes";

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
            authorizeWrite(resolver);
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
        this.selection = EditorKeyformSelectionSupport.select(
                axisViews(layout), cellViews(layout), Set.of(), coordinateViews(coordinates), "Glue", false);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = formByGuid(selection.formGuid());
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
        this.defaultFormGuid =
                EditorKeyformSelectionSupport.optionalDefaultFormGuid(axisViews(layout), cellViews(layout), false);
        this.form = null;
    }

    @Override
    public List<Coordinate> coordinates() {
        return EditorHostThread.dispatch("Glue keyform coordinates", () -> {
            checked();
            return toCoordinates(selection.coordinates());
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
            return EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid());
        });
    }

    @Override
    public void setIntensity(final float intensity) {
        if (!Float.isFinite(intensity) || intensity < 0.0f || intensity > 1.0f) {
            throw new IllegalArgumentException("ordinary Glue intensity outside 0..1");
        }
        EditorHostThread.dispatch("Glue stored keyform intensity edit", () -> {
            authorizeWrite(resolver);
            requireTransaction.run();
            final GlueAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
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
            final var coords = EditorKeyformSelectionSupport.tuple(
                    coordinateViews(cell.coordinates()), "duplicate ordinary coordinate dimension");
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
            final var coordinates = EditorKeyformSelectionSupport.tuple(
                    coordinateViews(entry.coordinates()), "duplicate ordinary coordinate dimension");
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
            EditorKeyformSelectionSupport.requireNotDefaultForm(defaultFormGuid, entry.formGuid(), DEFAULT_EDIT_DENIED);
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
        final Map<String, Object> nativeForms = EditorKeyformSelectionSupport.nativeForms(
                resolver, currentSource, source, KEYFORMS_ALIAS, true, EditorGlueKeyformAccess::stale);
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
                    verifyIdentities(nativeForms);
                    for (final var old : layout.forms()) {
                        final var intensity = intensities.get(old.formGuid());
                        if (intensity != null && Float.compare(intensity, old.intensity()) != 0) {
                            setNativeIntensity(nativeForms.get(old.formGuid()), intensity);
                        }
                    }
                },
                () -> {
                    verifyIdentities(nativeForms);
                    return read().equals(expected);
                },
                () -> {
                    verifyIdentities(nativeForms);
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
            final boolean independentNonDefault =
                    entry.getValue() == 1 && !EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, guid);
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
                setNativeIntensity(formByGuid(old.formGuid()), old.intensity());
            }
        }
    }

    private static void authorizeWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorGlueKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueKeyformSelectorContract.CAPABILITY_ID,
                EditorGlueKeyformSelectorContract.REQUIRED_ALIASES,
                WRITE_UNAVAILABLE);
    }

    private Object formByGuid(final String formGuid) {
        return EditorKeyformSelectionSupport.nativeForm(
                resolver, source, KEYFORMS_ALIAS, formGuid, EditorGlueKeyformAccess::stale);
    }

    private void verifyIdentities(final Map<String, Object> expected) {
        EditorKeyformSelectionSupport.requireFormIdentities(
                resolver, currentSource, source, KEYFORMS_ALIAS, true, expected, EditorGlueKeyformAccess::stale);
    }

    private GlueAuthoringSnapshot checked() {
        final GlueAuthoringSnapshot now = read();
        if (!sameLayout(layout, now)
                || !selection.equals(EditorKeyformSelectionSupport.select(
                        axisViews(now), cellViews(now), Set.of(), selection.coordinates(), "Glue", false))
                || formByGuid(selection.formGuid()) != form) {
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

    private void setNativeIntensity(final Object target, final float intensity) {
        resolver.invoke("cubism.editor-model.glue-form.set-intensity", target, Float.valueOf(intensity));
    }

    private Form target(final GlueAuthoringSnapshot snapshot) {
        return snapshot.forms().stream()
                .filter(value -> value.formGuid().equals(selection.formGuid()))
                .findFirst()
                .orElseThrow(EditorGlueKeyformAccess::stale);
    }

    private static List<AxisView> axisViews(final GlueAuthoringSnapshot snapshot) {
        return snapshot.axes().stream()
                .map(a -> new AxisView(a.parameterGuid(), a.defaultValue(), a.keys()))
                .toList();
    }

    private static List<CellView> cellViews(final GlueAuthoringSnapshot snapshot) {
        return snapshot.cells().stream()
                .map(c -> new CellView(c.formGuid(), coordinateViews(c.coordinates())))
                .toList();
    }

    private static List<CoordinateView> coordinateViews(final List<Coordinate> coordinates) {
        return coordinates.stream()
                .map(c -> new CoordinateView(c.parameterGuid(), c.value()))
                .toList();
    }

    private static List<Coordinate> toCoordinates(final List<CoordinateView> coordinates) {
        return coordinates.stream()
                .map(c -> new Coordinate(c.parameterGuid(), c.value()))
                .toList();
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
}
