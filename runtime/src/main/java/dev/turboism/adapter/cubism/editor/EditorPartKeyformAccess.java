package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.PartKeyformValues;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Stored-form Cubism 5.3+ offscreen Part keyform targeting and batch writing. */
final class EditorPartKeyformAccess implements PartKeyform {
    private static final int MAX_BATCH_TARGETS = 4096;

    @FunctionalInterface
    interface Writer {
        void write(
                String label,
                Runnable mutation,
                BooleanSupplier applied,
                Runnable compensation,
                BooleanSupplier restored);
    }

    private final VerifiedMemberResolver resolver;
    private final PartId id;
    private final Supplier<Object> currentSource;
    private final Object source;
    private final Object form;
    private final PartAuthoringSnapshot layout;
    private final Selection selection;
    private final Optional<String> defaultFormGuid;
    private final Writer writer;

    static PartKeyform open(
            final VerifiedMemberResolver resolver,
            final PartId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Writer writer) {
        final List<Coordinate> input = List.copyOf(coordinates);
        return EditorHostThread.dispatch(
                "Part ordinary keyform lookup",
                () -> new EditorPartKeyformAccess(resolver, id, currentSource, input, writer));
    }

    static void writeValues(
            final VerifiedMemberResolver resolver,
            final PartId id,
            final Supplier<Object> currentSource,
            final PartAuthoringSnapshot expected,
            final List<PartKeyformValues> edits,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(edits);
        if (input.size() > MAX_BATCH_TARGETS) {
            throw new IllegalArgumentException("keyform batch exceeds target budget");
        }
        EditorHostThread.dispatch("Part ordinary stored values batch", () -> {
            requireWriteAuthorized(resolver);
            final Object source = currentSource.get();
            final PartAuthoringSnapshot current = new EditorPartAuthoringReadAccess(resolver).read(id, source);
            if (!current.equals(expected)) {
                throw stale();
            }
            final var access = new EditorPartKeyformAccess(resolver, id, currentSource, writer);
            if (access.source != source || !access.layout.equals(expected)) {
                throw stale();
            }
            access.writeBatchEntries(input);
            return null;
        });
    }

    private EditorPartKeyformAccess(
            final VerifiedMemberResolver resolver,
            final PartId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Writer writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.source = Objects.requireNonNull(currentSource.get());
        this.writer = Objects.requireNonNull(writer);
        this.layout = read();
        this.selection = select(layout, coordinates);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = nativeForm(selection.formGuid());
    }

    private EditorPartKeyformAccess(
            final VerifiedMemberResolver resolver,
            final PartId id,
            final Supplier<Object> currentSource,
            final Writer writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.source = Objects.requireNonNull(currentSource.get());
        this.writer = Objects.requireNonNull(writer);
        this.layout = read();
        this.selection = null;
        this.defaultFormGuid = optionalDefaultFormGuid(layout);
        this.form = null;
    }

    @Override
    public List<Coordinate> coordinates() {
        return EditorHostThread.dispatch("Part keyform coordinates", () -> {
            checked();
            return selection.coordinates();
        });
    }

    @Override
    public Form snapshot() {
        return EditorHostThread.dispatch("Part keyform snapshot", () -> target(checked()));
    }

    @Override
    public boolean defaultKeyform() {
        return EditorHostThread.dispatch("Part default keyform identity", () -> {
            checked();
            return isDefaultForm(selection.formGuid());
        });
    }

    @Override
    public void setOpacity(final float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("keyform opacity must be finite and between 0 and 1");
        }
        EditorHostThread.dispatch("Part stored keyform opacity edit", () -> {
            requireWriteAuthorized(resolver);
            final PartAuthoringSnapshot before = checked();
            requireNotDefaultForm(selection.formGuid());
            final Form old = target(before);
            if (Float.compare(old.opacity(), opacity) == 0) {
                return null;
            }
            final var expected = withForm(
                    before, new Form(old.formGuid(), opacity, old.drawOrder(), old.multiplyColor(), old.screenColor()));
            writeSingle(
                    before,
                    expected,
                    "Set Part keyform opacity",
                    () -> resolver.invoke("cubism.editor-model.part-form.set-opacity", form, Float.valueOf(opacity)),
                    () -> resolver.invoke(
                            "cubism.editor-model.part-form.set-opacity", form, Float.valueOf(old.opacity())));
            return null;
        });
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
        }
        EditorHostThread.dispatch("Part stored keyform draw order edit", () -> {
            requireWriteAuthorized(resolver);
            final PartAuthoringSnapshot before = checked();
            requireNotDefaultForm(selection.formGuid());
            final Form old = target(before);
            if (old.drawOrder().isPresent() && old.drawOrder().orElseThrow() == drawOrder) {
                return null;
            }
            final var expected = withForm(
                    before,
                    new Form(
                            old.formGuid(),
                            old.opacity(),
                            Optional.of(drawOrder),
                            old.multiplyColor(),
                            old.screenColor()));
            writeSingle(
                    before,
                    expected,
                    "Set Part keyform draw order",
                    () -> resolver.invoke(
                            "cubism.editor-model.part-form.set-draw-order", form, Integer.valueOf(drawOrder)),
                    () -> old.drawOrder()
                            .ifPresent(prev -> resolver.invoke(
                                    "cubism.editor-model.part-form.set-draw-order", form, Integer.valueOf(prev))));
            return null;
        });
    }

    @Override
    public void setMultiplyColor(final Color color) {
        final Color checkedColor = Objects.requireNonNull(color, "color");
        EditorHostThread.dispatch("Part stored keyform multiply color edit", () -> {
            requireWriteAuthorized(resolver);
            final PartAuthoringSnapshot before = checked();
            requireNotDefaultForm(selection.formGuid());
            final Form old = target(before);
            if (old.multiplyColor().isPresent()
                    && old.multiplyColor().orElseThrow().equals(checkedColor)) {
                return null;
            }
            final var expected = withForm(
                    before,
                    new Form(
                            old.formGuid(),
                            old.opacity(),
                            old.drawOrder(),
                            Optional.of(checkedColor),
                            old.screenColor()));
            writeSingle(
                    before,
                    expected,
                    "Set Part keyform multiply color",
                    () -> applyFormColor(form, "cubism.editor-model.part-form.multiply-color", checkedColor),
                    () -> old.multiplyColor()
                            .ifPresent(prev ->
                                    applyFormColor(form, "cubism.editor-model.part-form.multiply-color", prev)));
            return null;
        });
    }

    @Override
    public void setScreenColor(final Color color) {
        final Color checkedColor = Objects.requireNonNull(color, "color");
        EditorHostThread.dispatch("Part stored keyform screen color edit", () -> {
            requireWriteAuthorized(resolver);
            final PartAuthoringSnapshot before = checked();
            requireNotDefaultForm(selection.formGuid());
            final Form old = target(before);
            if (old.screenColor().isPresent() && old.screenColor().orElseThrow().equals(checkedColor)) {
                return null;
            }
            final var expected = withForm(
                    before,
                    new Form(
                            old.formGuid(),
                            old.opacity(),
                            old.drawOrder(),
                            old.multiplyColor(),
                            Optional.of(checkedColor)));
            writeSingle(
                    before,
                    expected,
                    "Set Part keyform screen color",
                    () -> applyFormColor(form, "cubism.editor-model.part-form.screen-color", checkedColor),
                    () -> old.screenColor()
                            .ifPresent(
                                    prev -> applyFormColor(form, "cubism.editor-model.part-form.screen-color", prev)));
            return null;
        });
    }

    private void writeBatchEntries(final List<PartKeyformValues> edits) {
        if (edits.isEmpty()) {
            return;
        }
        final PartAuthoringSnapshot before = read();
        if (!before.equals(layout)) {
            throw stale();
        }
        final var seenGuids = new HashSet<String>();
        final var planned = new ArrayList<PlannedEdit>(edits.size());
        final var updatedFormsByGuid = new HashMap<String, Form>();
        for (final PartKeyformValues edit : edits) {
            final Selection sel = select(before, edit.coordinates());
            if (!sel.formGuid().equals(edit.formGuid())) {
                throw new IllegalArgumentException("edit formGuid does not match grid cell form");
            }
            if (!seenGuids.add(sel.formGuid())) {
                throw new IllegalArgumentException("duplicate keyform target in batch: " + sel.formGuid());
            }
            requireNotDefaultForm(sel.formGuid());
            final Object nativeForm = nativeForm(sel.formGuid());
            final Form oldForm = findForm(before, sel.formGuid());
            final float nextOpacity = edit.opacity().orElse(oldForm.opacity());
            final Optional<Integer> nextOrder = edit.drawOrder().isPresent() ? edit.drawOrder() : oldForm.drawOrder();
            final Optional<Color> nextMultiply =
                    edit.multiplyColor().isPresent() ? edit.multiplyColor() : oldForm.multiplyColor();
            final Optional<Color> nextScreen =
                    edit.screenColor().isPresent() ? edit.screenColor() : oldForm.screenColor();
            final Form nextForm = new Form(sel.formGuid(), nextOpacity, nextOrder, nextMultiply, nextScreen);
            if (!nextForm.equals(oldForm)) {
                planned.add(new PlannedEdit(nativeForm, oldForm, edit));
                updatedFormsByGuid.put(sel.formGuid(), nextForm);
            }
        }
        if (planned.isEmpty()) {
            return;
        }
        final List<Form> nextForms = before.forms().stream()
                .map(f -> updatedFormsByGuid.getOrDefault(f.formGuid(), f))
                .toList();
        final var expected = new PartAuthoringSnapshot(
                before.partId(),
                before.sourceGuid(),
                before.useOffscreen(),
                before.axes(),
                before.cells(),
                nextForms,
                before.morphKeys());
        writer.write(
                "Set Part keyform values batch",
                () -> {
                    for (final PlannedEdit item : planned) {
                        item.edit()
                                .opacity()
                                .ifPresent(v -> resolver.invoke(
                                        "cubism.editor-model.part-form.set-opacity",
                                        item.nativeForm(),
                                        Float.valueOf(v)));
                        item.edit()
                                .drawOrder()
                                .ifPresent(v -> resolver.invoke(
                                        "cubism.editor-model.part-form.set-draw-order",
                                        item.nativeForm(),
                                        Integer.valueOf(v)));
                        item.edit()
                                .multiplyColor()
                                .ifPresent(c -> applyFormColor(
                                        item.nativeForm(), "cubism.editor-model.part-form.multiply-color", c));
                        item.edit()
                                .screenColor()
                                .ifPresent(c -> applyFormColor(
                                        item.nativeForm(), "cubism.editor-model.part-form.screen-color", c));
                    }
                },
                () -> read().equals(expected),
                () -> {
                    for (final PlannedEdit item : planned) {
                        resolver.invoke(
                                "cubism.editor-model.part-form.set-opacity",
                                item.nativeForm(),
                                Float.valueOf(item.before().opacity()));
                        item.before()
                                .drawOrder()
                                .ifPresent(v -> resolver.invoke(
                                        "cubism.editor-model.part-form.set-draw-order",
                                        item.nativeForm(),
                                        Integer.valueOf(v)));
                        item.before()
                                .multiplyColor()
                                .ifPresent(c -> applyFormColor(
                                        item.nativeForm(), "cubism.editor-model.part-form.multiply-color", c));
                        item.before()
                                .screenColor()
                                .ifPresent(c -> applyFormColor(
                                        item.nativeForm(), "cubism.editor-model.part-form.screen-color", c));
                    }
                },
                () -> read().equals(before));
    }

    private void applyFormColor(final Object targetForm, final String getterAlias, final Color color) {
        final Object floatColor = resolver.invoke(getterAlias, targetForm);
        if (floatColor == null) {
            throw new IllegalStateException("Part form color object is unavailable.");
        }
        resolver.invoke("cubism.editor-model.float-color.set-red", floatColor, Float.valueOf(color.red()));
        resolver.invoke("cubism.editor-model.float-color.set-green", floatColor, Float.valueOf(color.green()));
        resolver.invoke("cubism.editor-model.float-color.set-blue", floatColor, Float.valueOf(color.blue()));
        resolver.invoke("cubism.editor-model.float-color.set-alpha", floatColor, Float.valueOf(color.alpha()));
    }

    private void writeSingle(
            final PartAuthoringSnapshot before,
            final PartAuthoringSnapshot expected,
            final String label,
            final Runnable mutation,
            final Runnable compensation) {
        writer.write(label, mutation, () -> read().equals(expected), compensation, () -> read().equals(before));
    }

    private PartAuthoringSnapshot read() {
        return new EditorPartAuthoringReadAccess(resolver).read(id, source);
    }

    private PartAuthoringSnapshot checked() {
        if (currentSource.get() != source) {
            throw stale();
        }
        final PartAuthoringSnapshot current = read();
        if (!sameLayout(layout, current) || nativeForm(selection.formGuid()) != form) {
            throw stale();
        }
        return current;
    }

    private static boolean sameLayout(final PartAuthoringSnapshot a, final PartAuthoringSnapshot b) {
        return a.sourceGuid().equals(b.sourceGuid())
                && a.axes().equals(b.axes())
                && a.cells().equals(b.cells())
                && a.morphKeys().equals(b.morphKeys());
    }

    private Form target(final PartAuthoringSnapshot snapshot) {
        return findForm(snapshot, selection.formGuid());
    }

    private static Form findForm(final PartAuthoringSnapshot snapshot, final String formGuid) {
        return snapshot.forms().stream()
                .filter(f -> f.formGuid().equals(formGuid))
                .findFirst()
                .orElseThrow(EditorPartKeyformAccess::stale);
    }

    private static PartAuthoringSnapshot withForm(final PartAuthoringSnapshot before, final Form replacement) {
        final List<Form> forms = before.forms().stream()
                .map(f -> f.formGuid().equals(replacement.formGuid()) ? replacement : f)
                .toList();
        return new PartAuthoringSnapshot(
                before.partId(),
                before.sourceGuid(),
                before.useOffscreen(),
                before.axes(),
                before.cells(),
                forms,
                before.morphKeys());
    }

    private Object nativeForm(final String formGuid) {
        final Object rawForms = resolver.invoke("cubism.editor-model.part-source.keyforms", source);
        if (!(rawForms instanceof List<?> forms)) {
            throw stale();
        }
        for (final Object candidate : forms) {
            final Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", candidate);
            final Object text = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (formGuid.equals(text)) {
                return candidate;
            }
        }
        throw stale();
    }

    private boolean isDefaultForm(final String formGuid) {
        return defaultFormGuid.isPresent() && defaultFormGuid.orElseThrow().equals(formGuid);
    }

    private void requireNotDefaultForm(final String formGuid) {
        if (isDefaultForm(formGuid)) {
            throw new UnsupportedOperationException("default ordinary Part keyform cannot be modified directly");
        }
    }

    static void requireWriteAuthorized(final VerifiedMemberResolver resolver) {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "verified stored Part keyform writes are unavailable on this Cubism host");
        }
    }

    private static Selection select(final PartAuthoringSnapshot snapshot, final List<Coordinate> requested) {
        if (snapshot.axes().isEmpty()) {
            throw new IllegalArgumentException("Part has no ordinary parameter bindings");
        }
        final Map<String, Float> byGuid = new HashMap<>();
        for (final Coordinate c : requested) {
            if (byGuid.put(c.parameterGuid(), c.value()) != null) {
                throw new IllegalArgumentException("duplicate coordinate parameter GUID: " + c.parameterGuid());
            }
        }
        if (byGuid.size() != snapshot.axes().size()) {
            throw new IllegalArgumentException("coordinates must specify every bound ordinary parameter");
        }
        for (final var axis : snapshot.axes()) {
            final Float val = byGuid.get(axis.parameterGuid());
            if (val == null || !axis.keys().contains(val)) {
                throw new IllegalArgumentException("coordinate is not a declared key for " + axis.parameterGuid());
            }
        }
        final List<Coordinate> normalized = snapshot.axes().stream()
                .map(a -> new Coordinate(a.parameterGuid(), byGuid.get(a.parameterGuid())))
                .sorted(Comparator.comparing(Coordinate::parameterGuid))
                .toList();
        final List<Cell> matches = snapshot.cells().stream()
                .filter(cell -> canonical(cell.coordinates()).equals(normalized))
                .toList();
        if (matches.isEmpty()) {
            throw new NoSuchElementException("ordinary Part keyform does not exist for coordinates");
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException("ambiguous ordinary Part keyform cell");
        }
        final String formGuid = matches.get(0).formGuid();
        final long refs = snapshot.cells().stream()
                        .filter(c -> c.formGuid().equals(formGuid))
                        .count()
                + snapshot.morphKeys().stream()
                        .filter(m -> m.formGuid().equals(formGuid))
                        .count();
        if (refs > 1) {
            throw new IllegalArgumentException("ordinary Part keyform is shared across multiple cells or morph keys");
        }
        return new Selection(formGuid, normalized, optionalDefaultFormGuid(snapshot));
    }

    private static Optional<String> optionalDefaultFormGuid(final PartAuthoringSnapshot snapshot) {
        if (snapshot.axes().isEmpty()) {
            return Optional.empty();
        }
        final List<Coordinate> defaults = snapshot.axes().stream()
                .map(a -> new Coordinate(a.parameterGuid(), a.defaultValue()))
                .sorted(Comparator.comparing(Coordinate::parameterGuid))
                .toList();
        return snapshot.cells().stream()
                .filter(cell -> canonical(cell.coordinates()).equals(defaults))
                .map(Cell::formGuid)
                .findFirst();
    }

    private static List<Coordinate> canonical(final List<Coordinate> coords) {
        return coords.stream()
                .sorted(Comparator.comparing(Coordinate::parameterGuid))
                .collect(Collectors.toList());
    }

    private static IllegalStateException stale() {
        return new IllegalStateException("Part ordinary keyform handle or expected snapshot is stale.");
    }

    private record Selection(String formGuid, List<Coordinate> coordinates, Optional<String> defaultFormGuid) {}

    private record PlannedEdit(Object nativeForm, Form before, PartKeyformValues edit) {}
}
