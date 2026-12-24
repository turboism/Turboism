package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshKeyformSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.ArtMeshKeyform;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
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

/** Stored-form targeting; native transaction ownership remains with EditorObjectReadAccess. */
final class EditorArtMeshKeyformAccess implements ArtMeshKeyform {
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

    private record BatchEntry(
            List<Coordinate> coordinates,
            String formGuid,
            Optional<List<Point2>> positions,
            Optional<Integer> drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {}

    private final VerifiedMemberResolver resolver;
    private final ArtMeshId id;
    private final Supplier<Object> currentSource;
    private final Object modelSource;
    private final Object source;
    private final Object form;
    private final ArtMeshAuthoringSnapshot layout;
    private final Selection selection;
    private final Optional<String> defaultFormGuid;
    private final Runnable requireTransaction;
    private final Writer writer;

    static ArtMeshKeyform open(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final Writer writer) {
        return open(resolver, id, currentSource, null, coordinates, requireTransaction, writer);
    }

    static ArtMeshKeyform open(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final Writer writer) {
        final List<Coordinate> input = List.copyOf(coordinates);
        return EditorHostThread.dispatch(
                "ArtMesh ordinary keyform lookup",
                () -> new EditorArtMeshKeyformAccess(
                        resolver, id, currentSource, modelSource, input, requireTransaction, writer));
    }

    static void writeBatch(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        writeBatch(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeBatch(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(edits);
        if (input.size() > 4096
                || input.stream().mapToLong(e -> e.positions().size()).sum() > 2_000_000) {
            throw new IllegalArgumentException("keyform batch exceeds target/vertex budget");
        }
        final var entries = input.stream()
                .map(e -> new BatchEntry(
                        e.coordinates(),
                        e.formGuid(),
                        Optional.of(e.positions()),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()))
                .toList();
        dispatchBatch(
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                entries,
                "ArtMesh ordinary keyform position batch",
                "keyformPositionsBatch",
                "Set ArtMesh ordinary keyform positions",
                false,
                false,
                requireTransaction,
                writer);
    }

    static void writeCombined(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> positions,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> drawOrders,
            final Runnable requireTransaction,
            final Writer writer) {
        writeCombined(resolver, id, currentSource, null, expected, positions, drawOrders, requireTransaction, writer);
    }

    static void writeCombined(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> positions,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> drawOrders,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(positions);
        final var orderInput = List.copyOf(drawOrders);
        if (input.size() > 4096
                || input.size() != orderInput.size()
                || input.stream().mapToLong(e -> e.positions().size()).sum() > 2_000_000) {
            throw new IllegalArgumentException("combined keyform targets must match within batch budget");
        }
        final var targetsByTuple = new HashMap<Map<String, Float>, ArtMeshKeyformPositions>();
        for (var edit : input) {
            if (targetsByTuple.putIfAbsent(tuple(edit.coordinates()), edit) != null) {
                throw new IllegalArgumentException("duplicate combined keyform target");
            }
        }
        final var ordersByTuple = new HashMap<Map<String, Float>, Integer>();
        for (var edit : orderInput) {
            final var key = tuple(edit.coordinates());
            final var matched = targetsByTuple.get(key);
            if (matched == null
                    || !matched.formGuid().equals(edit.formGuid())
                    || ordersByTuple.putIfAbsent(key, edit.drawOrder()) != null) {
                throw new IllegalArgumentException("combined keyform tuples and form GUIDs must match");
            }
        }
        final var entries = new ArrayList<BatchEntry>(input.size());
        for (var edit : input) {
            final var key = tuple(edit.coordinates());
            entries.add(new BatchEntry(
                    edit.coordinates(),
                    edit.formGuid(),
                    Optional.of(edit.positions()),
                    Optional.of(ordersByTuple.get(key)),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty()));
        }
        dispatchBatch(
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                entries,
                "ArtMesh ordinary keyform position batch",
                "keyformValuesBatch",
                "Set ArtMesh ordinary keyform values",
                false,
                false,
                requireTransaction,
                writer);
    }

    static void writeOrders(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        writeOrders(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeOrders(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(edits);
        if (input.size() > 4096
                || (long) input.size() * expected.sourceGeometry().positions().size() > 2_000_000) {
            throw new IllegalArgumentException("keyform batch exceeds target/vertex budget");
        }
        final var entries = input.stream()
                .map(e -> new BatchEntry(
                        e.coordinates(),
                        e.formGuid(),
                        Optional.empty(),
                        Optional.of(e.drawOrder()),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()))
                .toList();
        dispatchBatch(
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                entries,
                "ArtMesh ordinary draw order batch",
                "keyformDrawOrdersBatch",
                "Set ArtMesh ordinary keyform draw orders",
                false,
                false,
                requireTransaction,
                writer);
    }

    static void writeValues(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformValues> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        writeValues(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeValues(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformValues> edits,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final var input = List.copyOf(edits);
        if (input.size() > 4096
                || (long) input.size() * expected.sourceGeometry().positions().size() > 2_000_000) {
            throw new IllegalArgumentException("keyform batch exceeds target/vertex budget");
        }
        final boolean opacityWrite = input.stream().anyMatch(e -> e.opacity().isPresent());
        final boolean colorWrite = input.stream()
                .anyMatch(e -> e.multiplyColor().isPresent() || e.screenColor().isPresent());
        final var entries = input.stream()
                .map(e -> new BatchEntry(
                        e.coordinates(),
                        e.formGuid(),
                        e.positions(),
                        e.drawOrder(),
                        e.opacity(),
                        e.multiplyColor(),
                        e.screenColor()))
                .toList();
        dispatchBatch(
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                entries,
                "ArtMesh ordinary stored values batch",
                "keyformValuesBatch",
                "Set ArtMesh ordinary keyform values",
                opacityWrite,
                colorWrite,
                requireTransaction,
                writer);
    }

    private static void dispatchBatch(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<BatchEntry> entries,
            final String dispatchLabel,
            final String property,
            final String actionLabel,
            final boolean opacityWrite,
            final boolean colorWrite,
            final Runnable requireTransaction,
            final Writer writer) {
        EditorHostThread.dispatch(dispatchLabel, () -> {
            requireWriteAuthorized(resolver);
            if (opacityWrite
                    && !resolver.authorizesFeature(
                            EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                            EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                            EditorArtMeshKeyformSelectorContract.OPACITY_REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException("verified stored ordinary opacity writing is unavailable");
            }
            if (colorWrite
                    && !resolver.authorizesFeature(
                            EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                            EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                            EditorArtMeshKeyformSelectorContract.COLOR_REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException("verified stored ordinary color writing is unavailable");
            }
            requireTransaction.run();
            final Object source = currentSource.get();
            if (!new EditorArtMeshAuthoringReadAccess(resolver).read(id, source).equals(expected)) throw stale();
            final var access = new EditorArtMeshKeyformAccess(
                    resolver, id, currentSource, modelSource, requireTransaction, writer);
            if (access.source != source || !access.layout.equals(expected)) throw stale();
            access.writeBatchEntries(entries, property, actionLabel, opacityWrite, colorWrite);
            return null;
        });
    }

    private void writeBatchEntries(
            final List<BatchEntry> entries,
            final String property,
            final String actionLabel,
            final boolean restoreOpacity,
            final boolean restoreColor) {
        for (final var axis : layout.axes()) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous declared keys");
            }
        }
        final var cells = new HashMap<Map<String, Float>, Cell>();
        final var ordinaryCellsByForm = new HashMap<String, Set<Map<String, Float>>>();
        for (var cell : layout.cells()) {
            final var coords = tuple(cell.coordinates());
            if (cells.put(coords, cell) != null) {
                throw new IllegalArgumentException("duplicate grid tuple");
            }
            ordinaryCellsByForm
                    .computeIfAbsent(cell.formGuid(), ignored -> new HashSet<>())
                    .add(coords);
        }
        final var morphFormGuids = new HashSet<String>();
        layout.morphKeys().forEach(k -> morphFormGuids.add(k.formGuid()));
        final var formsByGuid = new HashMap<String, Form>();
        layout.forms().forEach(f -> formsByGuid.put(f.formGuid(), f));

        final var seenTuples = new HashSet<Map<String, Float>>();
        final var editedCellsByForm = new HashMap<String, Set<Map<String, Float>>>();
        final var canonicalPayloadByForm = new HashMap<String, BatchEntry>();
        final var replacements = new HashMap<String, List<Point2>>();
        final var orders = new HashMap<String, Integer>();
        final var opacities = new HashMap<String, Float>();
        final var multiplyColors = new HashMap<String, Color>();
        final var screenColors = new HashMap<String, Color>();

        for (var entry : entries) {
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
            if (morphFormGuids.contains(entry.formGuid())) {
                throw new IllegalArgumentException("ordinary keyform aliases a morph target");
            }
            final var before = formsByGuid.get(entry.formGuid());
            if (before == null) {
                throw new IllegalArgumentException("missing stored form");
            }
            entry.positions().ifPresent(pos -> {
                if (pos.size() != layout.sourceGeometry().positions().size()) {
                    throw new IllegalArgumentException("wrong vertex count in batch target");
                }
            });
            entry.opacity().ifPresent(value -> {
                final float old = before.opacity()
                        .orElseThrow(() -> new UnsupportedOperationException("stored ordinary opacity is unknown"));
                if (old < 0 || old > 1) {
                    throw new UnsupportedOperationException("stored ordinary opacity is outside supported range");
                }
            });
            entry.multiplyColor().ifPresent(value -> {
                if (before.multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("stored ordinary multiply color is unknown");
                }
            });
            entry.screenColor().ifPresent(value -> {
                if (before.screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("stored ordinary screen color is unknown");
                }
            });

            editedCellsByForm
                    .computeIfAbsent(entry.formGuid(), ignored -> new HashSet<>())
                    .add(coordinates);
            final var prior = canonicalPayloadByForm.putIfAbsent(entry.formGuid(), entry);
            if (prior != null && !samePayload(prior, entry)) {
                throw new IllegalArgumentException("conflicting sibling payloads for shared ordinary form");
            }
            entry.positions().ifPresent(pos -> replacements.put(entry.formGuid(), pos));
            entry.drawOrder().ifPresent(order -> orders.put(entry.formGuid(), order));
            entry.opacity().ifPresent(opacity -> opacities.put(entry.formGuid(), opacity));
            entry.multiplyColor().ifPresent(color -> multiplyColors.put(entry.formGuid(), color));
            entry.screenColor().ifPresent(color -> screenColors.put(entry.formGuid(), color));
        }

        for (var edited : editedCellsByForm.entrySet()) {
            final var allSiblings = ordinaryCellsByForm.get(edited.getKey());
            if (allSiblings == null || !edited.getValue().equals(allSiblings)) {
                throw new IllegalArgumentException(
                        "shared ordinary form requires all sibling cells to be explicitly enumerated");
            }
        }

        if (defaultFormGuid.isPresent() && editedCellsByForm.containsKey(defaultFormGuid.get())) {
            EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
        }

        final var expected = new ArtMeshAuthoringSnapshot(
                layout.artMeshId(),
                layout.sourceGuid(),
                layout.sourceGeometry(),
                layout.axes(),
                layout.cells(),
                layout.forms().stream()
                        .map(f -> new Form(
                                f.formGuid(),
                                replacements.getOrDefault(f.formGuid(), f.positions()),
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
        if (expected.equals(layout)) return;
        final Map<String, Object> nativeForms = nativeForms();
        if (!nativeForms
                .keySet()
                .equals(layout.forms().stream().map(Form::formGuid).collect(java.util.stream.Collectors.toSet()))) {
            throw stale();
        }
        final Set<String> admittedTargets = Set.copyOf(editedCellsByForm.keySet());
        final Object anchorForm = nativeForms.get(admittedTargets.iterator().next());
        writer.write(
                anchorForm,
                property,
                actionLabel,
                () -> {
                    if (!read().equals(layout)) throw stale();
                    requireFormIdentities(nativeForms);
                    for (var old : layout.forms()) {
                        final var positions = replacements.get(old.formGuid());
                        if (positions != null && !positions.equals(old.positions())) {
                            setNativePositions(nativeForms.get(old.formGuid()), positions);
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
                            setNativeColor(
                                    "cubism.editor-model.drawable-form.multiply-color",
                                    nativeForms.get(old.formGuid()),
                                    multiplyColor);
                        }
                        final var screenColor = screenColors.get(old.formGuid());
                        if (screenColor != null
                                && !screenColor.equals(old.screenColor().orElseThrow())) {
                            setNativeColor(
                                    "cubism.editor-model.drawable-form.screen-color",
                                    nativeForms.get(old.formGuid()),
                                    screenColor);
                        }
                    }
                },
                () -> {
                    requireFormIdentities(nativeForms);
                    return read().equals(expected);
                },
                () -> {
                    requireFormIdentities(nativeForms);
                    restoreSnapshot(layout, restoreOpacity, restoreColor, admittedTargets);
                },
                () -> read().equals(layout));
    }

    private static boolean samePayload(final BatchEntry a, final BatchEntry b) {
        if (!a.positions().equals(b.positions())
                || !a.drawOrder().equals(b.drawOrder())
                || !a.multiplyColor().equals(b.multiplyColor())
                || !a.screenColor().equals(b.screenColor())) {
            return false;
        }
        if (a.opacity().isPresent() != b.opacity().isPresent()) {
            return false;
        }
        return a.opacity().isEmpty()
                || Float.compare(a.opacity().get(), b.opacity().get()) == 0;
    }

    private Map<String, Object> nativeForms() {
        if (currentSource.get() != source) throw stale();
        final Object raw = resolver.invoke("cubism.editor-model.art-mesh-source.keyforms", source);
        if (!(raw instanceof List<?> forms)) throw stale();
        final var result = new HashMap<String, Object>();
        for (var candidate : forms) {
            final Object guid = resolver.invoke("cubism.editor-history.semantic.form.guid", candidate);
            final Object value = resolver.invoke("cubism.editor-model.form-guid.value", guid);
            if (!(value instanceof String text) || result.putIfAbsent(text, candidate) != null) throw stale();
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

    private EditorArtMeshKeyformAccess(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final Writer writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.modelSource = modelSource;
        this.source = Objects.requireNonNull(currentSource.get());
        this.requireTransaction = Objects.requireNonNull(requireTransaction);
        this.writer = Objects.requireNonNull(writer);
        this.layout = read();
        this.selection = select(layout, coordinates);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = nativeForm(selection.formGuid());
    }

    private EditorArtMeshKeyformAccess(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final Runnable requireTransaction,
            final Writer writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.modelSource = modelSource;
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
        return EditorHostThread.dispatch("ArtMesh keyform coordinates", () -> {
            checked();
            return selection.coordinates();
        });
    }

    @Override
    public Form snapshot() {
        return EditorHostThread.dispatch("ArtMesh keyform snapshot", () -> target(checked()));
    }

    @Override
    public boolean defaultKeyform() {
        return EditorHostThread.dispatch("ArtMesh default keyform identity", () -> {
            checked();
            return isDefaultForm(selection.formGuid());
        });
    }

    @Override
    public void setPositions(final List<Point2> positions) {
        final List<Point2> input = List.copyOf(positions);
        EditorHostThread.dispatch("ArtMesh stored keyform position edit", () -> {
            requireWriteAuthorized();
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (isDefaultForm(selection.formGuid())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            final Form old = target(before);
            if (input.size() != old.positions().size()) {
                throw new IllegalArgumentException("keyform vertex count differs from source topology");
            }
            if (old.positions().equals(input)) return null;
            write(
                    before,
                    withPositions(before, selection.formGuid(), input),
                    "keyformPositions",
                    "Set ArtMesh keyform positions",
                    () -> setNativePositions(form, input),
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
        EditorHostThread.dispatch("ArtMesh stored keyform draw order edit", () -> {
            requireWriteAuthorized();
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (isDefaultForm(selection.formGuid())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            if (target(before).drawOrder() == drawOrder) return null;
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(
                                    value.formGuid(),
                                    value.positions(),
                                    drawOrder,
                                    value.opacity(),
                                    value.multiplyColor(),
                                    value.screenColor())
                            : value)
                    .toList();
            final var expected = new ArtMeshAuthoringSnapshot(
                    before.artMeshId(),
                    before.sourceGuid(),
                    before.sourceGeometry(),
                    before.axes(),
                    before.cells(),
                    forms,
                    before.morphKeys());
            write(
                    before,
                    expected,
                    "drawOrder",
                    "Set ArtMesh keyform draw order",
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
        EditorHostThread.dispatch("ArtMesh stored keyform opacity edit", () -> {
            requireWriteAuthorized();
            if (!resolver.authorizesFeature(
                    EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                    EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                    EditorArtMeshKeyformSelectorContract.OPACITY_REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException("verified stored ordinary opacity writing is unavailable");
            }
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (isDefaultForm(selection.formGuid())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            final Form old = target(before);
            final float currentOpacity = old.opacity()
                    .orElseThrow(() -> new UnsupportedOperationException("stored ordinary opacity is unknown"));
            if (currentOpacity < 0f || currentOpacity > 1f) {
                throw new UnsupportedOperationException("stored ordinary opacity is outside supported range");
            }
            if (Float.compare(currentOpacity, opacity) == 0) return null;
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(
                                    value.formGuid(),
                                    value.positions(),
                                    value.drawOrder(),
                                    Optional.of(opacity),
                                    value.multiplyColor(),
                                    value.screenColor())
                            : value)
                    .toList();
            final var expected = new ArtMeshAuthoringSnapshot(
                    before.artMeshId(),
                    before.sourceGuid(),
                    before.sourceGeometry(),
                    before.axes(),
                    before.cells(),
                    forms,
                    before.morphKeys());
            write(
                    before,
                    expected,
                    "opacity",
                    "Set ArtMesh keyform opacity",
                    () -> setNativeOpacity(form, opacity),
                    true,
                    false);
            return null;
        });
    }

    @Override
    public void setMultiplyColor(final Color color) {
        requireUnitColor(color, "multiplyColor");
        setSingleColor(
                color,
                "ArtMesh stored keyform multiply color edit",
                "multiplyColor",
                "Set ArtMesh keyform multiply color",
                "cubism.editor-model.drawable-form.multiply-color",
                true);
    }

    @Override
    public void setScreenColor(final Color color) {
        requireUnitColor(color, "screenColor");
        setSingleColor(
                color,
                "ArtMesh stored keyform screen color edit",
                "screenColor",
                "Set ArtMesh keyform screen color",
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
            requireWriteAuthorized();
            if (!resolver.authorizesFeature(
                    EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                    EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                    EditorArtMeshKeyformSelectorContract.COLOR_REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException("verified stored ordinary color writing is unavailable");
            }
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (isDefaultForm(selection.formGuid())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            final Form old = target(before);
            final Color currentColor = (multiply ? old.multiplyColor() : old.screenColor())
                    .orElseThrow(() -> new UnsupportedOperationException("stored ordinary color is unknown"));
            if (currentColor.equals(color)) return null;
            final var forms = before.forms().stream()
                    .map(value -> value.formGuid().equals(selection.formGuid())
                            ? new Form(
                                    value.formGuid(),
                                    value.positions(),
                                    value.drawOrder(),
                                    value.opacity(),
                                    multiply ? Optional.of(color) : value.multiplyColor(),
                                    multiply ? value.screenColor() : Optional.of(color))
                            : value)
                    .toList();
            final var expected = new ArtMeshAuthoringSnapshot(
                    before.artMeshId(),
                    before.sourceGuid(),
                    before.sourceGeometry(),
                    before.axes(),
                    before.cells(),
                    forms,
                    before.morphKeys());
            write(before, expected, property, actionLabel, () -> setNativeColor(colorAlias, form, color), false, true);
            return null;
        });
    }

    private boolean isDefaultForm(final String formGuid) {
        return defaultFormGuid.map(formGuid::equals).orElse(false);
    }

    private void write(
            final ArtMeshAuthoringSnapshot before,
            final ArtMeshAuthoringSnapshot expected,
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
            final ArtMeshAuthoringSnapshot before,
            final boolean restoreOpacity,
            final boolean restoreColor,
            final Set<String> admittedTargets) {
        final ArtMeshAuthoringSnapshot now = read();
        if (!sameLayout(before, now)) throw stale();
        final Map<String, Integer> references = new HashMap<>();
        before.cells().forEach(cell -> references.merge(cell.formGuid(), 1, Integer::sum));
        final Set<String> morphGuids = new HashSet<>();
        before.morphKeys().forEach(key -> morphGuids.add(key.formGuid()));
        final Set<String> restorable = new HashSet<>();
        for (final var entry : references.entrySet()) {
            final String guid = entry.getKey();
            if (morphGuids.contains(guid)) continue;
            final boolean independentNonDefault = entry.getValue() == 1 && !isDefaultForm(guid);
            if (independentNonDefault || admittedTargets.contains(guid)) {
                restorable.add(guid);
            }
        }
        // KEYFORM_EDIT snapshots every member. Restore its ordinary editable domain plus explicitly
        // admitted default/shared targets, not just our last field: native abort may already have
        // reverted earlier contributions. Never repair un-targeted protected (default/shared/morph/non-grid) forms.
        for (int i = 0; i < before.forms().size(); i++) {
            final Form old = before.forms().get(i);
            if (!writer.ownsParentRecovery()
                    && !restorable.contains(old.formGuid())
                    && !old.equals(now.forms().get(i))) {
                return; // Complete restored() remains false; the coordinator reports recovery failure.
            }
        }
        for (int i = 0; i < before.forms().size(); i++) {
            final Form old = before.forms().get(i);
            final Form current = now.forms().get(i);
            if (!old.positions().equals(current.positions())) {
                setNativePositions(nativeForm(old.formGuid()), old.positions());
            }
            if (old.drawOrder() != current.drawOrder()) {
                setNativeDrawOrder(nativeForm(old.formGuid()), old.drawOrder());
            }
            if (restoreOpacity && !old.opacity().equals(current.opacity())) {
                // Restore only the verified restorable ordinary domain. Never repair unknown,
                // un-targeted protected, or Morph opacity or manufacture an absolute value for it.
                if (!restorable.contains(old.formGuid())
                        || old.opacity().isEmpty()
                        || old.opacity().get() < 0
                        || old.opacity().get() > 1) return;
                setNativeOpacity(nativeForm(old.formGuid()), old.opacity().get());
            }
            if (restoreColor && !old.multiplyColor().equals(current.multiplyColor())) {
                if (!restorable.contains(old.formGuid()) || old.multiplyColor().isEmpty()) return;
                setNativeColor(
                        "cubism.editor-model.drawable-form.multiply-color",
                        nativeForm(old.formGuid()),
                        old.multiplyColor().get());
            }
            if (restoreColor && !old.screenColor().equals(current.screenColor())) {
                if (!restorable.contains(old.formGuid()) || old.screenColor().isEmpty()) return;
                setNativeColor(
                        "cubism.editor-model.drawable-form.screen-color",
                        nativeForm(old.formGuid()),
                        old.screenColor().get());
            }
        }
    }

    private void setNativeOpacity(final Object target, final float opacity) {
        resolver.invoke("cubism.editor-model.drawable-form.set-opacity", target, opacity);
    }

    private void setNativeColor(final String colorAlias, final Object target, final Color color) {
        final Object nativeColor = resolver.invoke(colorAlias, target);
        if (nativeColor == null) {
            throw new IllegalStateException("stored drawable color is null");
        }
        resolver.invoke("cubism.editor-model.float-color.set-red", nativeColor, Float.valueOf(color.red()));
        resolver.invoke("cubism.editor-model.float-color.set-green", nativeColor, Float.valueOf(color.green()));
        resolver.invoke("cubism.editor-model.float-color.set-blue", nativeColor, Float.valueOf(color.blue()));
        resolver.invoke("cubism.editor-model.float-color.set-alpha", nativeColor, Float.valueOf(color.alpha()));
    }

    private static void requireUnitColor(final Color color, final String name) {
        Objects.requireNonNull(color, name);
        if (color.red() < 0.0f
                || color.red() > 1.0f
                || color.green() < 0.0f
                || color.green() > 1.0f
                || color.blue() < 0.0f
                || color.blue() > 1.0f
                || color.alpha() < 0.0f
                || color.alpha() > 1.0f) {
            throw new IllegalArgumentException(name + " channels outside 0..1");
        }
    }

    private ArtMeshAuthoringSnapshot checked() {
        final ArtMeshAuthoringSnapshot now = read();
        if (!sameLayout(layout, now)
                || !selection.equals(select(now, selection.coordinates()))
                || nativeForm(selection.formGuid()) != form) throw stale();
        return now;
    }

    private ArtMeshAuthoringSnapshot read() {
        if (currentSource.get() != source) throw stale();
        return new EditorArtMeshAuthoringReadAccess(resolver).read(id, source);
    }

    private Object nativeForm(final String guid) {
        final Object raw = resolver.invoke("cubism.editor-model.art-mesh-source.keyforms", source);
        if (!(raw instanceof List<?> forms)) throw stale();
        Object found = null;
        for (final Object candidate : forms) {
            final Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", candidate);
            final Object value = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (guid.equals(value)) {
                if (found != null) throw stale();
                found = candidate;
            }
        }
        if (found == null) throw stale();
        return found;
    }

    private void setNativePositions(final Object target, final List<Point2> positions) {
        final float[] values = new float[positions.size() * 2];
        for (int i = 0; i < positions.size(); i++) {
            values[i * 2] = positions.get(i).x();
            values[i * 2 + 1] = positions.get(i).y();
        }
        resolver.invoke("cubism.editor-model.art-mesh-form.set-positions", target, values);
    }

    private void setNativeDrawOrder(final Object target, final int drawOrder) {
        resolver.invoke("cubism.editor-model.drawable-form.set-draw-order", target, drawOrder);
    }

    private void requireWriteAuthorized() {
        requireWriteAuthorized(resolver);
    }

    private static void requireWriteAuthorized(final VerifiedMemberResolver resolver) {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                        EditorArtMeshKeyformSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException("verified stored keyform editing is unavailable");
        }
    }

    private Form target(final ArtMeshAuthoringSnapshot snapshot) {
        return snapshot.forms().stream()
                .filter(value -> value.formGuid().equals(selection.formGuid()))
                .findFirst()
                .orElseThrow(EditorArtMeshKeyformAccess::stale);
    }

    static Selection select(final ArtMeshAuthoringSnapshot snapshot, final List<Coordinate> coordinates) {
        final Map<String, Float> requested = tuple(coordinates);
        if (requested.size() != snapshot.axes().size()) {
            throw new IllegalArgumentException("ordinary keyform requires every bound dimension");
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
        snapshot.morphKeys().forEach(key -> references.merge(key.formGuid(), 1, Integer::sum));
        final Cell target = cells.get(requested);
        if (target == null) throw new NoSuchElementException("ordinary keyform cell is missing");
        if (references.get(target.formGuid()) != 1) {
            throw new IllegalArgumentException("ordinary keyform aliases another cell or morph target");
        }
        return new Selection(
                coordinates.stream()
                        .sorted(Comparator.comparing(Coordinate::parameterGuid))
                        .toList(),
                target.formGuid(),
                optionalDefaultFormGuid(snapshot, cells));
    }

    /** Strict exact-default base form selector reserved for morph-domain validation. */
    static String selectMorphDomainBase(final ArtMeshAuthoringSnapshot snapshot) {
        final Map<String, Float> defaults = new HashMap<>();
        for (final var axis : snapshot.axes()) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous declared keys");
            }
            if (!axis.keys().contains(axis.defaultValue())) {
                throw new IllegalArgumentException("declared default is not an exact key");
            }
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        final Map<Map<String, Float>, Cell> cells = new HashMap<>();
        final Map<String, Integer> references = new HashMap<>();
        for (final Cell cell : snapshot.cells()) {
            if (cells.put(tuple(cell.coordinates()), cell) != null) {
                throw new IllegalArgumentException("duplicate ordinary keyform tuple");
            }
            references.merge(cell.formGuid(), 1, Integer::sum);
        }
        snapshot.morphKeys().forEach(key -> references.merge(key.formGuid(), 1, Integer::sum));
        final Cell base = cells.get(defaults);
        if (base == null) throw new IllegalArgumentException("exact default cell is missing");
        if (references.get(base.formGuid()) != 1) {
            throw new IllegalArgumentException("ordinary keyform aliases another cell or morph target");
        }
        return base.formGuid();
    }

    private static Optional<String> optionalDefaultFormGuid(final ArtMeshAuthoringSnapshot snapshot) {
        final Map<Map<String, Float>, Cell> cells = new HashMap<>();
        for (final Cell cell : snapshot.cells()) {
            if (cells.put(tuple(cell.coordinates()), cell) != null) {
                throw new IllegalArgumentException("duplicate ordinary keyform tuple");
            }
        }
        return optionalDefaultFormGuid(snapshot, cells);
    }

    private static Optional<String> optionalDefaultFormGuid(
            final ArtMeshAuthoringSnapshot snapshot, final Map<Map<String, Float>, Cell> cells) {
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

    static boolean sameLayout(final ArtMeshAuthoringSnapshot before, final ArtMeshAuthoringSnapshot after) {
        return before.artMeshId().equals(after.artMeshId())
                && before.sourceGuid().equals(after.sourceGuid())
                && before.sourceGeometry().equals(after.sourceGeometry())
                && before.axes().equals(after.axes())
                && before.cells().equals(after.cells())
                && before.morphKeys().equals(after.morphKeys())
                && before.forms().stream()
                        .map(Form::formGuid)
                        .toList()
                        .equals(after.forms().stream().map(Form::formGuid).toList());
    }

    private static ArtMeshAuthoringSnapshot withPositions(
            final ArtMeshAuthoringSnapshot snapshot, final String guid, final List<Point2> positions) {
        return new ArtMeshAuthoringSnapshot(
                snapshot.artMeshId(),
                snapshot.sourceGuid(),
                snapshot.sourceGeometry(),
                snapshot.axes(),
                snapshot.cells(),
                snapshot.forms().stream()
                        .map(form -> form.formGuid().equals(guid)
                                ? new Form(
                                        guid,
                                        positions,
                                        form.drawOrder(),
                                        form.opacity(),
                                        form.multiplyColor(),
                                        form.screenColor())
                                : form)
                        .toList(),
                snapshot.morphKeys());
    }

    private static IllegalStateException stale() {
        return new IllegalStateException("stored ArtMesh keyform reference or layout is stale");
    }

    record Selection(List<Coordinate> coordinates, String formGuid, Optional<String> defaultFormGuid) {}
}
