package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.PartKeyformValues;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Stored-form Cubism 5.3+ offscreen Part keyform targeting and batch writing. */
final class EditorPartKeyformAccess implements PartKeyform {
    private static final int MAX_BATCH_TARGETS = 4096;
    private static final String KEYFORMS_ALIAS = "cubism.editor-model.part-source.keyforms";
    private static final String WRITE_UNAVAILABLE =
            "verified stored Part keyform writes are unavailable on this Cubism host";
    private static final String DEFAULT_EDIT_DENIED = "default ordinary Part keyform cannot be modified directly";
    private static final String NULL_COLOR_MESSAGE = "Part form color object is unavailable.";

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
            authorizeWrite(resolver);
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
        this.selection = EditorKeyformSelectionSupport.select(
                axisViews(layout),
                cellViews(layout),
                morphFormGuids(layout),
                coordinateViews(coordinates),
                "Part",
                true);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = formByGuid(selection.formGuid());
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
        this.defaultFormGuid =
                EditorKeyformSelectionSupport.optionalDefaultFormGuid(axisViews(layout), cellViews(layout), true);
        this.form = null;
    }

    @Override
    public List<Coordinate> coordinates() {
        return EditorHostThread.dispatch("Part keyform coordinates", () -> {
            checked();
            return toCoordinates(selection.coordinates());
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
            return EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid());
        });
    }

    @Override
    public void setOpacity(final float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("keyform opacity must be finite and between 0 and 1");
        }
        EditorHostThread.dispatch("Part stored keyform opacity edit", () -> {
            authorizeWrite(resolver);
            final PartAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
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
                    () -> applyOpacity(form, opacity),
                    () -> applyOpacity(form, old.opacity()));
            return null;
        });
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
        }
        EditorHostThread.dispatch("Part stored keyform draw order edit", () -> {
            authorizeWrite(resolver);
            final PartAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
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
                    () -> applyDrawOrder(form, drawOrder),
                    () -> old.drawOrder().ifPresent(prev -> applyDrawOrder(form, prev)));
            return null;
        });
    }

    @Override
    public void setMultiplyColor(final Color color) {
        final Color checkedColor = Objects.requireNonNull(color, "color");
        EditorHostThread.dispatch("Part stored keyform multiply color edit", () -> {
            authorizeWrite(resolver);
            final PartAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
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
                    () -> applyColor("cubism.editor-model.part-form.multiply-color", form, checkedColor),
                    () -> old.multiplyColor()
                            .ifPresent(prev -> applyColor("cubism.editor-model.part-form.multiply-color", form, prev)));
            return null;
        });
    }

    @Override
    public void setScreenColor(final Color color) {
        final Color checkedColor = Objects.requireNonNull(color, "color");
        EditorHostThread.dispatch("Part stored keyform screen color edit", () -> {
            authorizeWrite(resolver);
            final PartAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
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
                    () -> applyColor("cubism.editor-model.part-form.screen-color", form, checkedColor),
                    () -> old.screenColor()
                            .ifPresent(prev -> applyColor("cubism.editor-model.part-form.screen-color", form, prev)));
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
        final var axes = axisViews(before);
        final var cells = cellViews(before);
        final var morphGuids = morphFormGuids(before);
        final var seenGuids = new HashSet<String>();
        final var planned = new ArrayList<PlannedEdit>(edits.size());
        final var updatedFormsByGuid = new HashMap<String, Form>();
        for (final PartKeyformValues edit : edits) {
            final Selection sel = EditorKeyformSelectionSupport.select(
                    axes, cells, morphGuids, coordinateViews(edit.coordinates()), "Part", true);
            if (!sel.formGuid().equals(edit.formGuid())) {
                throw new IllegalArgumentException("edit formGuid does not match grid cell form");
            }
            if (!seenGuids.add(sel.formGuid())) {
                throw new IllegalArgumentException("duplicate keyform target in batch: " + sel.formGuid());
            }
            EditorKeyformSelectionSupport.requireNotDefaultForm(defaultFormGuid, sel.formGuid(), DEFAULT_EDIT_DENIED);
            final Object nativeForm = formByGuid(sel.formGuid());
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
                        item.edit().opacity().ifPresent(v -> applyOpacity(item.nativeForm(), v));
                        item.edit().drawOrder().ifPresent(v -> applyDrawOrder(item.nativeForm(), v));
                        item.edit()
                                .multiplyColor()
                                .ifPresent(c -> applyColor(
                                        "cubism.editor-model.part-form.multiply-color", item.nativeForm(), c));
                        item.edit()
                                .screenColor()
                                .ifPresent(c ->
                                        applyColor("cubism.editor-model.part-form.screen-color", item.nativeForm(), c));
                    }
                },
                () -> read().equals(expected),
                () -> {
                    for (final PlannedEdit item : planned) {
                        applyOpacity(item.nativeForm(), item.before().opacity());
                        item.before().drawOrder().ifPresent(v -> applyDrawOrder(item.nativeForm(), v));
                        item.before()
                                .multiplyColor()
                                .ifPresent(c -> applyColor(
                                        "cubism.editor-model.part-form.multiply-color", item.nativeForm(), c));
                        item.before()
                                .screenColor()
                                .ifPresent(c ->
                                        applyColor("cubism.editor-model.part-form.screen-color", item.nativeForm(), c));
                    }
                },
                () -> read().equals(before));
    }

    private static void authorizeWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorPartKeyformSelectorContract.CAPABILITY_ID,
                EditorPartKeyformSelectorContract.REQUIRED_ALIASES,
                WRITE_UNAVAILABLE);
    }

    private void applyColor(final String colorAlias, final Object targetForm, final Color color) {
        EditorKeyformSelectionSupport.setNativeColor(resolver, colorAlias, targetForm, color, NULL_COLOR_MESSAGE);
    }

    private Object formByGuid(final String formGuid) {
        return EditorKeyformSelectionSupport.nativeForm(
                resolver, source, KEYFORMS_ALIAS, formGuid, EditorPartKeyformAccess::stale);
    }

    private void applyOpacity(final Object targetForm, final float opacity) {
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partFormSetOpacity().invoke(targetForm, Float.valueOf(opacity)));
    }

    private void applyDrawOrder(final Object targetForm, final int drawOrder) {
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partFormSetDrawOrder().invoke(targetForm, Integer.valueOf(drawOrder)));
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
        if (!sameLayout(layout, current) || formByGuid(selection.formGuid()) != form) {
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

    private static List<AxisView> axisViews(final PartAuthoringSnapshot snapshot) {
        return snapshot.axes().stream()
                .map(a -> new AxisView(a.parameterGuid(), a.defaultValue(), a.keys()))
                .toList();
    }

    private static List<CellView> cellViews(final PartAuthoringSnapshot snapshot) {
        return snapshot.cells().stream()
                .map(c -> new CellView(c.formGuid(), coordinateViews(c.coordinates())))
                .toList();
    }

    private static Set<String> morphFormGuids(final PartAuthoringSnapshot snapshot) {
        return snapshot.morphKeys().stream()
                .map(PartAuthoringSnapshot.MorphKey::formGuid)
                .collect(Collectors.toSet());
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

    private static IllegalStateException stale() {
        return new IllegalStateException("Part ordinary keyform handle or expected snapshot is stale.");
    }

    private record PlannedEdit(Object nativeForm, Form before, PartKeyformValues edit) {}
}
