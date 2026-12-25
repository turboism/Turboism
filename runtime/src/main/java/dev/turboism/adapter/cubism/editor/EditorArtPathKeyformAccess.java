package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.Selection;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathKeyformSelectorContract;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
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

/** Stored-form ArtPath targeting; native transaction ownership remains with EditorObjectWriteAccess. */
final class EditorArtPathKeyformAccess implements ArtPathKeyform {
    private static final int MAX_BATCH_TARGETS = 4096;
    private static final long MAX_BATCH_CONTROL_POINTS = 2_000_000L;
    private static final String KEYFORMS_ALIAS = "cubism.editor-model.art-path-source.keyforms";
    private static final String WRITE_UNAVAILABLE = "verified stored ArtPath keyform editing is unavailable";
    private static final String OPACITY_WRITE_UNAVAILABLE = "verified stored ordinary opacity writing is unavailable";
    private static final String COLOR_WRITE_UNAVAILABLE = "verified stored ordinary color writing is unavailable";
    private static final String DEFAULT_EDIT_DENIED =
            "default ArtPath keyform cannot be edited through ordinary keyform writes";
    private static final String NULL_COLOR_MESSAGE = "stored drawable color is null";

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
    private final ArtPathId id;
    private final Supplier<Object> currentSource;
    private final Object source;
    private final Object form;
    private final ArtPathAuthoringSnapshot layout;
    private final Selection selection;
    private final Optional<String> defaultFormGuid;
    private final Runnable requireTransaction;
    private final Writer writer;

    static ArtPathKeyform open(
            final VerifiedMemberResolver resolver,
            final ArtPathId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final Writer writer) {
        final List<Coordinate> input = List.copyOf(coordinates);
        return EditorHostThread.dispatch(
                "ArtPath ordinary keyform lookup",
                () -> new EditorArtPathKeyformAccess(resolver, id, currentSource, input, requireTransaction, writer));
    }

    static void writeValues(
            final VerifiedMemberResolver resolver,
            final ArtPathId id,
            final Supplier<Object> currentSource,
            final ArtPathAuthoringSnapshot expected,
            final List<ArtPathKeyformValues> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(edits);
        if (input.size() > MAX_BATCH_TARGETS) {
            throw new IllegalArgumentException("keyform batch exceeds target/control-point budget");
        }
        long pointBudget = 0L;
        for (final ArtPathKeyformValues edit : input) {
            if (edit.controlPoints().isPresent()) {
                pointBudget += edit.controlPoints().get().size();
            } else {
                pointBudget += expected.forms().stream()
                        .filter(f -> f.formGuid().equals(edit.formGuid()))
                        .mapToLong(f -> f.controlPoints().size())
                        .findFirst()
                        .orElse(0L);
            }
            if (pointBudget > MAX_BATCH_CONTROL_POINTS) {
                throw new IllegalArgumentException("keyform batch exceeds target/control-point budget");
            }
        }
        final boolean opacityWrite = input.stream().anyMatch(e -> e.opacity().isPresent());
        final boolean colorWrite = input.stream()
                .anyMatch(e -> e.multiplyColor().isPresent() || e.screenColor().isPresent());
        EditorHostThread.dispatch("ArtPath ordinary stored values batch", () -> {
            authorizeWrite(resolver);
            if (opacityWrite) {
                authorizeOpacityWrite(resolver);
            }
            if (colorWrite) {
                authorizeColorWrite(resolver);
            }
            requireTransaction.run();
            final Object source = currentSource.get();
            if (!new EditorArtPathAuthoringReadAccess(resolver).read(id, source).equals(expected)) {
                throw stale();
            }
            final var access = new EditorArtPathKeyformAccess(resolver, id, currentSource, requireTransaction, writer);
            if (access.source != source || !access.layout.equals(expected)) {
                throw stale();
            }
            access.writeBatchEntries(input, opacityWrite, colorWrite);
            return null;
        });
    }

    private EditorArtPathKeyformAccess(
            final VerifiedMemberResolver resolver,
            final ArtPathId id,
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
                axisViews(layout),
                cellViews(layout),
                morphFormGuids(layout),
                coordinateViews(coordinates),
                "ArtPath",
                false);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = formByGuid(selection.formGuid());
    }

    private EditorArtPathKeyformAccess(
            final VerifiedMemberResolver resolver,
            final ArtPathId id,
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
        return EditorHostThread.dispatch("ArtPath keyform coordinates", () -> {
            checked();
            return toCoordinates(selection.coordinates());
        });
    }

    @Override
    public Form snapshot() {
        return EditorHostThread.dispatch("ArtPath keyform snapshot", () -> target(checked()));
    }

    @Override
    public boolean defaultKeyform() {
        return EditorHostThread.dispatch("ArtPath default keyform identity", () -> {
            checked();
            return EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid());
        });
    }

    @Override
    public void setControlPoints(final List<ArtPathPoint> controlPoints) {
        final List<ArtPathPoint> input = List.copyOf(controlPoints);
        if (input.isEmpty()) {
            throw new IllegalArgumentException("controlPoints must not be empty");
        }
        EditorHostThread.dispatch("ArtPath stored keyform control points edit", () -> {
            authorizeWrite(resolver);
            requireTransaction.run();
            final ArtPathAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
            final Form old = target(before);
            if (input.size() != old.controlPoints().size()) {
                throw new IllegalArgumentException("keyform control point count differs from stored form");
            }
            final List<ArtPathPoint> normalized = normalizePointIds(old.controlPoints(), input);
            if (old.controlPoints().equals(normalized)) {
                return null;
            }
            write(
                    before,
                    withControlPoints(before, selection.formGuid(), normalized),
                    "keyformControlPoints",
                    "Set ArtPath keyform control points",
                    () -> setNativeControlPoints(form, normalized),
                    false,
                    false);
            return null;
        });
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
        }
        EditorHostThread.dispatch("ArtPath stored keyform draw order edit", () -> {
            authorizeWrite(resolver);
            requireTransaction.run();
            final ArtPathAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
            if (target(before).drawOrder() == drawOrder) {
                return null;
            }
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(
                                    value.formGuid(),
                                    value.controlPoints(),
                                    drawOrder,
                                    value.opacity(),
                                    value.multiplyColor(),
                                    value.screenColor())
                            : value)
                    .toList();
            final var expected = new ArtPathAuthoringSnapshot(
                    before.artPathId(),
                    before.sourceGuid(),
                    before.closed(),
                    before.brushGuid(),
                    before.curveType(),
                    before.axes(),
                    before.cells(),
                    forms,
                    before.morphKeys());
            write(
                    before,
                    expected,
                    "drawOrder",
                    "Set ArtPath keyform draw order",
                    () -> setNativeDrawOrder(form, drawOrder),
                    false,
                    false);
            return null;
        });
    }

    @Override
    public void setOpacity(final float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("ordinary opacity outside 0..1");
        }
        EditorHostThread.dispatch("ArtPath stored keyform opacity edit", () -> {
            authorizeWrite(resolver);
            authorizeOpacityWrite(resolver);
            requireTransaction.run();
            final ArtPathAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
            final Form old = target(before);
            final float currentOpacity = old.opacity()
                    .orElseThrow(() -> new UnsupportedOperationException("stored ordinary opacity is unknown"));
            if (currentOpacity < 0f || currentOpacity > 1f) {
                throw new UnsupportedOperationException("stored ordinary opacity is outside supported range");
            }
            if (Float.compare(currentOpacity, opacity) == 0) {
                return null;
            }
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(
                                    value.formGuid(),
                                    value.controlPoints(),
                                    value.drawOrder(),
                                    Optional.of(opacity),
                                    value.multiplyColor(),
                                    value.screenColor())
                            : value)
                    .toList();
            final var expected = new ArtPathAuthoringSnapshot(
                    before.artPathId(),
                    before.sourceGuid(),
                    before.closed(),
                    before.brushGuid(),
                    before.curveType(),
                    before.axes(),
                    before.cells(),
                    forms,
                    before.morphKeys());
            write(
                    before,
                    expected,
                    "opacity",
                    "Set ArtPath keyform opacity",
                    () -> setNativeOpacity(form, opacity),
                    true,
                    false);
            return null;
        });
    }

    @Override
    public void setMultiplyColor(final Color color) {
        EditorKeyformSelectionSupport.requireUnitColor(color, "multiplyColor");
        setSingleColor(
                color,
                "ArtPath stored keyform multiply color edit",
                "multiplyColor",
                "Set ArtPath keyform multiply color",
                "cubism.editor-model.drawable-form.multiply-color",
                true);
    }

    @Override
    public void setScreenColor(final Color color) {
        EditorKeyformSelectionSupport.requireUnitColor(color, "screenColor");
        setSingleColor(
                color,
                "ArtPath stored keyform screen color edit",
                "screenColor",
                "Set ArtPath keyform screen color",
                "cubism.editor-model.drawable-form.screen-color",
                false);
    }

    private void setSingleColor(
            final Color color,
            final String dispatchLabel,
            final String property,
            final String actionLabel,
            final String colorAlias,
            final boolean multiply) {
        EditorHostThread.dispatch(dispatchLabel, () -> {
            authorizeWrite(resolver);
            authorizeColorWrite(resolver);
            requireTransaction.run();
            final ArtPathAuthoringSnapshot before = checked();
            EditorKeyformSelectionSupport.requireNotDefaultForm(
                    defaultFormGuid, selection.formGuid(), DEFAULT_EDIT_DENIED);
            final Form old = target(before);
            final Color currentColor = (multiply ? old.multiplyColor() : old.screenColor())
                    .orElseThrow(() -> new UnsupportedOperationException("stored ordinary color is unknown"));
            if (currentColor.equals(color)) {
                return null;
            }
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(
                                    value.formGuid(),
                                    value.controlPoints(),
                                    value.drawOrder(),
                                    value.opacity(),
                                    multiply ? Optional.of(color) : value.multiplyColor(),
                                    multiply ? value.screenColor() : Optional.of(color))
                            : value)
                    .toList();
            final var expected = new ArtPathAuthoringSnapshot(
                    before.artPathId(),
                    before.sourceGuid(),
                    before.closed(),
                    before.brushGuid(),
                    before.curveType(),
                    before.axes(),
                    before.cells(),
                    forms,
                    before.morphKeys());
            write(before, expected, property, actionLabel, () -> applyColor(colorAlias, form, color), false, true);
            return null;
        });
    }

    private void writeBatchEntries(
            final List<ArtPathKeyformValues> entries, final boolean restoreOpacity, final boolean restoreColor) {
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
        layout.morphKeys().forEach(k -> references.merge(k.formGuid(), 1, Integer::sum));
        final var formsByGuid = new HashMap<String, Form>();
        layout.forms().forEach(f -> formsByGuid.put(f.formGuid(), f));

        final var seenTuples = new HashSet<Map<String, Float>>();
        final var editedFormGuids = new HashSet<String>();
        final var replacements = new HashMap<String, List<ArtPathPoint>>();
        final var orders = new HashMap<String, Integer>();
        final var opacities = new HashMap<String, Float>();
        final var multiplyColors = new HashMap<String, Color>();
        final var screenColors = new HashMap<String, Color>();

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
                throw new IllegalArgumentException("ordinary keyform aliases another cell or morph target");
            }
            EditorKeyformSelectionSupport.requireNotDefaultForm(defaultFormGuid, entry.formGuid(), DEFAULT_EDIT_DENIED);
            final var before = formsByGuid.get(entry.formGuid());
            if (before == null) {
                throw new IllegalArgumentException("missing stored form");
            }
            entry.controlPoints().ifPresent(points -> {
                if (points.size() != before.controlPoints().size()) {
                    throw new IllegalArgumentException("wrong control point count in batch target");
                }
                replacements.put(entry.formGuid(), normalizePointIds(before.controlPoints(), points));
            });
            entry.drawOrder().ifPresent(order -> orders.put(entry.formGuid(), order));
            entry.opacity().ifPresent(value -> {
                final float old = before.opacity()
                        .orElseThrow(() -> new UnsupportedOperationException("stored ordinary opacity is unknown"));
                if (old < 0f || old > 1f) {
                    throw new UnsupportedOperationException("stored ordinary opacity is outside supported range");
                }
                opacities.put(entry.formGuid(), value);
            });
            entry.multiplyColor().ifPresent(value -> {
                if (before.multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("stored ordinary multiply color is unknown");
                }
                multiplyColors.put(entry.formGuid(), value);
            });
            entry.screenColor().ifPresent(value -> {
                if (before.screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("stored ordinary screen color is unknown");
                }
                screenColors.put(entry.formGuid(), value);
            });
            editedFormGuids.add(entry.formGuid());
        }

        final var expected = new ArtPathAuthoringSnapshot(
                layout.artPathId(),
                layout.sourceGuid(),
                layout.closed(),
                layout.brushGuid(),
                layout.curveType(),
                layout.axes(),
                layout.cells(),
                layout.forms().stream()
                        .map(f -> new Form(
                                f.formGuid(),
                                replacements.getOrDefault(f.formGuid(), f.controlPoints()),
                                orders.getOrDefault(f.formGuid(), f.drawOrder()),
                                opacities.containsKey(f.formGuid())
                                        ? Optional.of(opacities.get(f.formGuid()))
                                        : f.opacity(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList(),
                layout.morphKeys());
        if (expected.equals(layout)) {
            return;
        }
        final Map<String, Object> nativeForms = EditorKeyformSelectionSupport.nativeForms(
                resolver, currentSource, source, KEYFORMS_ALIAS, false, EditorArtPathKeyformAccess::stale);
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
                "Set ArtPath ordinary keyform values",
                () -> {
                    if (!read().equals(layout)) {
                        throw stale();
                    }
                    verifyIdentities(nativeForms);
                    for (final var old : layout.forms()) {
                        final var points = replacements.get(old.formGuid());
                        if (points != null && !points.equals(old.controlPoints())) {
                            setNativeControlPoints(nativeForms.get(old.formGuid()), points);
                        }
                        final var order = orders.get(old.formGuid());
                        if (order != null && order != old.drawOrder()) {
                            setNativeDrawOrder(nativeForms.get(old.formGuid()), order);
                        }
                        final var opacity = opacities.get(old.formGuid());
                        if (opacity != null
                                && Float.compare(opacity, old.opacity().orElseThrow()) != 0) {
                            setNativeOpacity(nativeForms.get(old.formGuid()), opacity);
                        }
                        final var multiplyColor = multiplyColors.get(old.formGuid());
                        if (multiplyColor != null
                                && !multiplyColor.equals(old.multiplyColor().orElseThrow())) {
                            applyColor(
                                    "cubism.editor-model.drawable-form.multiply-color",
                                    nativeForms.get(old.formGuid()),
                                    multiplyColor);
                        }
                        final var screenColor = screenColors.get(old.formGuid());
                        if (screenColor != null
                                && !screenColor.equals(old.screenColor().orElseThrow())) {
                            applyColor(
                                    "cubism.editor-model.drawable-form.screen-color",
                                    nativeForms.get(old.formGuid()),
                                    screenColor);
                        }
                    }
                },
                () -> {
                    verifyIdentities(nativeForms);
                    return read().equals(expected);
                },
                () -> {
                    verifyIdentities(nativeForms);
                    restoreSnapshot(layout, restoreOpacity, restoreColor, admittedTargets);
                },
                () -> read().equals(layout));
    }

    private void write(
            final ArtPathAuthoringSnapshot before,
            final ArtPathAuthoringSnapshot expected,
            final String property,
            final String label,
            final Runnable mutation,
            final boolean restoreOpacity,
            final boolean restoreColor) {
        final Set<String> admittedTargets = Set.of(selection.formGuid());
        writer.write(
                form,
                property,
                label + " [" + selection.formGuid() + "]",
                () -> {
                    checked();
                    mutation.run();
                },
                () -> read().equals(expected),
                () -> restoreSnapshot(before, restoreOpacity, restoreColor, admittedTargets),
                () -> read().equals(before));
    }

    private void restoreSnapshot(
            final ArtPathAuthoringSnapshot before,
            final boolean restoreOpacity,
            final boolean restoreColor,
            final Set<String> admittedTargets) {
        final ArtPathAuthoringSnapshot now = read();
        if (!sameLayout(before, now)) {
            throw stale();
        }
        final Map<String, Integer> references = new HashMap<>();
        before.cells().forEach(cell -> references.merge(cell.formGuid(), 1, Integer::sum));
        final Set<String> morphGuids = new HashSet<>();
        before.morphKeys().forEach(key -> morphGuids.add(key.formGuid()));
        final Set<String> restorable = new HashSet<>();
        for (final var entry : references.entrySet()) {
            final String guid = entry.getKey();
            if (morphGuids.contains(guid)) {
                continue;
            }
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
            if (!old.controlPoints().equals(current.controlPoints())) {
                setNativeControlPoints(formByGuid(old.formGuid()), old.controlPoints());
            }
            if (old.drawOrder() != current.drawOrder()) {
                setNativeDrawOrder(formByGuid(old.formGuid()), old.drawOrder());
            }
            if (restoreOpacity && !old.opacity().equals(current.opacity())) {
                if (!restorable.contains(old.formGuid())
                        || old.opacity().isEmpty()
                        || old.opacity().get() < 0f
                        || old.opacity().get() > 1f) {
                    return;
                }
                setNativeOpacity(formByGuid(old.formGuid()), old.opacity().get());
            }
            if (restoreColor && !old.multiplyColor().equals(current.multiplyColor())) {
                if (!restorable.contains(old.formGuid()) || old.multiplyColor().isEmpty()) {
                    return;
                }
                applyColor(
                        "cubism.editor-model.drawable-form.multiply-color",
                        formByGuid(old.formGuid()),
                        old.multiplyColor().get());
            }
            if (restoreColor && !old.screenColor().equals(current.screenColor())) {
                if (!restorable.contains(old.formGuid()) || old.screenColor().isEmpty()) {
                    return;
                }
                applyColor(
                        "cubism.editor-model.drawable-form.screen-color",
                        formByGuid(old.formGuid()),
                        old.screenColor().get());
            }
        }
    }

    private static void authorizeWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorArtPathKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathKeyformSelectorContract.CAPABILITY_ID,
                EditorArtPathKeyformSelectorContract.REQUIRED_ALIASES,
                WRITE_UNAVAILABLE);
    }

    private static void authorizeOpacityWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorArtPathKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathKeyformSelectorContract.CAPABILITY_ID,
                EditorArtPathKeyformSelectorContract.OPACITY_REQUIRED_ALIASES,
                OPACITY_WRITE_UNAVAILABLE);
    }

    private static void authorizeColorWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorArtPathKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathKeyformSelectorContract.CAPABILITY_ID,
                EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES,
                COLOR_WRITE_UNAVAILABLE);
    }

    private void applyColor(final String colorAlias, final Object target, final Color color) {
        EditorKeyformSelectionSupport.setNativeColor(resolver, colorAlias, target, color, NULL_COLOR_MESSAGE);
    }

    private Object formByGuid(final String formGuid) {
        return EditorKeyformSelectionSupport.nativeForm(
                resolver, source, KEYFORMS_ALIAS, formGuid, EditorArtPathKeyformAccess::stale);
    }

    private void verifyIdentities(final Map<String, Object> expected) {
        EditorKeyformSelectionSupport.requireFormIdentities(
                resolver, currentSource, source, KEYFORMS_ALIAS, false, expected, EditorArtPathKeyformAccess::stale);
    }

    private ArtPathAuthoringSnapshot checked() {
        final ArtPathAuthoringSnapshot now = read();
        if (!sameLayout(layout, now)
                || !selection.equals(EditorKeyformSelectionSupport.select(
                        axisViews(now), cellViews(now), morphFormGuids(now), selection.coordinates(), "ArtPath", false))
                || formByGuid(selection.formGuid()) != form) {
            throw stale();
        }
        return now;
    }

    private ArtPathAuthoringSnapshot read() {
        if (currentSource.get() != source) {
            throw stale();
        }
        return new EditorArtPathAuthoringReadAccess(resolver).read(id, source);
    }

    private void setNativeControlPoints(final Object targetForm, final List<ArtPathPoint> controlPoints) {
        final Object raw = resolver.invoke("cubism.editor-model.art-path-form.positions", targetForm);
        if (!(raw instanceof List<?> nativePoints) || nativePoints.size() != controlPoints.size()) {
            throw stale();
        }
        for (int i = 0; i < controlPoints.size(); i++) {
            final Object nativePoint = nativePoints.get(i);
            final ArtPathPoint point = controlPoints.get(i);
            final Object curvePos = resolver.invoke("cubism.editor-model.art-path-point.curve-position", nativePoint);
            final Object vec = resolver.construct(
                    "cubism.editor-model.vector.create",
                    Float.valueOf(point.position().x()),
                    Float.valueOf(point.position().y()));
            resolver.invoke("cubism.editor-model.spline-curve-point.set-point", curvePos, vec);
            resolver.invoke("cubism.editor-model.art-path-point.set-width", nativePoint, Float.valueOf(point.width()));
            resolver.invoke(
                    "cubism.editor-model.art-path-point.set-opacity", nativePoint, Float.valueOf(point.opacity()));
            final Object color = resolver.invoke("cubism.editor-model.art-path-point.color", nativePoint);
            resolver.invoke(
                    "cubism.editor-model.float-color.set-red",
                    color,
                    Float.valueOf(point.color().red()));
            resolver.invoke(
                    "cubism.editor-model.float-color.set-green",
                    color,
                    Float.valueOf(point.color().green()));
            resolver.invoke(
                    "cubism.editor-model.float-color.set-blue",
                    color,
                    Float.valueOf(point.color().blue()));
            resolver.invoke(
                    "cubism.editor-model.float-color.set-alpha",
                    color,
                    Float.valueOf(point.color().alpha()));
            resolver.invoke(
                    "cubism.editor-model.art-path-point.set-corner", nativePoint, Boolean.valueOf(point.corner()));
        }
    }

    private void setNativeDrawOrder(final Object target, final int drawOrder) {
        resolver.invoke("cubism.editor-model.drawable-form.set-draw-order", target, drawOrder);
    }

    private void setNativeOpacity(final Object target, final float opacity) {
        resolver.invoke("cubism.editor-model.drawable-form.set-opacity", target, opacity);
    }

    private Form target(final ArtPathAuthoringSnapshot snapshot) {
        return snapshot.forms().stream()
                .filter(value -> value.formGuid().equals(selection.formGuid()))
                .findFirst()
                .orElseThrow(EditorArtPathKeyformAccess::stale);
    }

    private static List<AxisView> axisViews(final ArtPathAuthoringSnapshot snapshot) {
        return snapshot.axes().stream()
                .map(a -> new AxisView(a.parameterGuid(), a.defaultValue(), a.keys()))
                .toList();
    }

    private static List<CellView> cellViews(final ArtPathAuthoringSnapshot snapshot) {
        return snapshot.cells().stream()
                .map(c -> new CellView(c.formGuid(), coordinateViews(c.coordinates())))
                .toList();
    }

    private static Set<String> morphFormGuids(final ArtPathAuthoringSnapshot snapshot) {
        return snapshot.morphKeys().stream()
                .map(ArtPathAuthoringSnapshot.MorphKey::formGuid)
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

    static boolean sameLayout(final ArtPathAuthoringSnapshot before, final ArtPathAuthoringSnapshot after) {
        return before.artPathId().equals(after.artPathId())
                && before.sourceGuid().equals(after.sourceGuid())
                && before.closed() == after.closed()
                && before.brushGuid().equals(after.brushGuid())
                && before.curveType().equals(after.curveType())
                && before.axes().equals(after.axes())
                && before.cells().equals(after.cells())
                && before.morphKeys().equals(after.morphKeys())
                && before.forms().stream()
                        .map(Form::formGuid)
                        .toList()
                        .equals(after.forms().stream().map(Form::formGuid).toList());
    }

    private static List<ArtPathPoint> normalizePointIds(
            final List<ArtPathPoint> existing, final List<ArtPathPoint> requested) {
        final var result = new ArrayList<ArtPathPoint>(requested.size());
        for (int i = 0; i < requested.size(); i++) {
            final ArtPathPoint point = requested.get(i);
            final Optional<String> nativeId = existing.get(i).pointId();
            result.add(new ArtPathPoint(
                    nativeId, point.position(), point.width(), point.opacity(), point.color(), point.corner()));
        }
        return List.copyOf(result);
    }

    private static ArtPathAuthoringSnapshot withControlPoints(
            final ArtPathAuthoringSnapshot snapshot, final String guid, final List<ArtPathPoint> controlPoints) {
        return new ArtPathAuthoringSnapshot(
                snapshot.artPathId(),
                snapshot.sourceGuid(),
                snapshot.closed(),
                snapshot.brushGuid(),
                snapshot.curveType(),
                snapshot.axes(),
                snapshot.cells(),
                snapshot.forms().stream()
                        .map(form -> form.formGuid().equals(guid)
                                ? new Form(
                                        guid,
                                        controlPoints,
                                        form.drawOrder(),
                                        form.opacity(),
                                        form.multiplyColor(),
                                        form.screenColor())
                                : form)
                        .toList(),
                snapshot.morphKeys());
    }

    private static IllegalStateException stale() {
        return new IllegalStateException("stored ArtPath keyform reference or layout is stale");
    }
}
