package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformWriteSupport.BatchGrid;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Stored-form targeting; native transaction ownership remains with EditorObjectReadAccess. */
public final class EditorArtMeshKeyformAccess implements ArtMeshKeyform {
    private static final String KEYFORMS_ALIAS = "cubism.editor-model.art-mesh-source.keyforms";
    private static final String WRITE_UNAVAILABLE = "verified stored keyform editing is unavailable";
    private static final String OPACITY_WRITE_UNAVAILABLE = "verified stored ordinary opacity writing is unavailable";
    private static final String COLOR_WRITE_UNAVAILABLE = "verified stored ordinary color writing is unavailable";

    private record BatchEntry(
            List<Coordinate> coordinates,
            String formGuid,
            Optional<List<Point2>> positions,
            Optional<Integer> drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {}

    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;
    private final ArtMeshId id;
    private final Supplier<Object> currentSource;
    private final Object modelSource;
    private final Object source;
    private final Object form;
    private final ArtMeshAuthoringSnapshot layout;
    private final Selection selection;
    private final Optional<String> defaultFormGuid;
    private final Runnable requireTransaction;
    private final EditorKeyformWriter writer;

    /**
     * Performs open on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param coordinates coordinates
     * @param requireTransaction require transaction
     * @param writer writer
     * @return open result
     */
    public static ArtMeshKeyform open(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        return open(resolver, id, currentSource, null, coordinates, requireTransaction, writer);
    }

    /**
     * Performs open on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param modelSource model source
     * @param coordinates coordinates
     * @param requireTransaction require transaction
     * @param writer writer
     * @return open result
     */
    public static ArtMeshKeyform open(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        final List<Coordinate> input = List.copyOf(coordinates);
        return EditorHostThread.dispatch(
                "ArtMesh ordinary keyform lookup",
                () -> new EditorArtMeshKeyformAccess(
                        resolver, id, currentSource, modelSource, input, requireTransaction, writer));
    }

    /**
     * Performs write batch on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param expected expected
     * @param edits edits
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeBatch(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> edits,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        writeBatch(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    /**
     * Performs write batch on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param modelSource model source
     * @param expected expected
     * @param edits edits
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeBatch(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> edits,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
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

    /**
     * Performs write combined on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param expected expected
     * @param positions positions
     * @param drawOrders draw orders
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeCombined(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> positions,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> drawOrders,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        writeCombined(resolver, id, currentSource, null, expected, positions, drawOrders, requireTransaction, writer);
    }

    /**
     * Performs write combined on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param modelSource model source
     * @param expected expected
     * @param positions positions
     * @param drawOrders draw orders
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeCombined(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> positions,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> drawOrders,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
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
            if (targetsByTuple.putIfAbsent(
                            EditorKeyformSelectionSupport.tuple(
                                    coordinateViews(edit.coordinates()), "duplicate ordinary coordinate dimension"),
                            edit)
                    != null) {
                throw new IllegalArgumentException("duplicate combined keyform target");
            }
        }
        final var ordersByTuple = new HashMap<Map<String, Float>, Integer>();
        for (var edit : orderInput) {
            final var key = EditorKeyformSelectionSupport.tuple(
                    coordinateViews(edit.coordinates()), "duplicate ordinary coordinate dimension");
            final var matched = targetsByTuple.get(key);
            if (matched == null
                    || !matched.formGuid().equals(edit.formGuid())
                    || ordersByTuple.putIfAbsent(key, edit.drawOrder()) != null) {
                throw new IllegalArgumentException("combined keyform tuples and form GUIDs must match");
            }
        }
        final var entries = new ArrayList<BatchEntry>(input.size());
        for (var edit : input) {
            final var key = EditorKeyformSelectionSupport.tuple(
                    coordinateViews(edit.coordinates()), "duplicate ordinary coordinate dimension");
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

    /**
     * Performs write orders on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param expected expected
     * @param edits edits
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeOrders(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> edits,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        writeOrders(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    /**
     * Performs write orders on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param modelSource model source
     * @param expected expected
     * @param edits edits
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeOrders(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> edits,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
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

    /**
     * Performs write values on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param expected expected
     * @param edits edits
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeValues(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformValues> edits,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        writeValues(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    /**
     * Performs write values on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param currentSource current source
     * @param modelSource model source
     * @param expected expected
     * @param edits edits
     * @param requireTransaction require transaction
     * @param writer writer
     */
    public static void writeValues(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformValues> edits,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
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
            final EditorKeyformWriter writer) {
        EditorHostThread.dispatch(dispatchLabel, () -> {
            authorizeWrite(resolver);
            if (opacityWrite) {
                authorizeOpacityWrite(resolver);
            }
            if (colorWrite) {
                authorizeColorWrite(resolver);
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
        final BatchGrid grid = BatchGrid.index(axisViews(layout), cellViews(layout), morphFormGuids(layout));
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
            final var coordinates =
                    grid.validateTarget(coordinateViews(entry.coordinates()), entry.formGuid(), seenTuples);
            if (grid.morphFormGuids().contains(entry.formGuid())) {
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
            entry.opacity().ifPresent(value -> EditorKeyformWriteSupport.requireStoredOpacity(before.opacity()));
            entry.multiplyColor()
                    .ifPresent(value -> EditorKeyformWriteSupport.requireStoredMultiplyColor(before.multiplyColor()));
            entry.screenColor()
                    .ifPresent(value -> EditorKeyformWriteSupport.requireStoredScreenColor(before.screenColor()));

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
            final var allSiblings = grid.ordinaryCellsByForm().get(edited.getKey());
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
        final Map<String, Object> nativeForms = EditorKeyformWriteSupport.requireMatchingNativeForms(
                resolver,
                currentSource,
                source,
                KEYFORMS_ALIAS,
                false,
                formsByGuid.keySet(),
                EditorArtMeshKeyformAccess::stale);
        final Set<String> admittedTargets = Set.copyOf(editedCellsByForm.keySet());
        final Object anchorForm = nativeForms.get(admittedTargets.iterator().next());
        EditorKeyformWriteSupport.writeBatch(
                writer,
                anchorForm,
                property,
                actionLabel,
                layout,
                expected,
                () -> verifyIdentities(nativeForms),
                () -> {
                    for (var old : layout.forms()) {
                        final var positions = replacements.get(old.formGuid());
                        if (positions != null && !positions.equals(old.positions())) {
                            setNativePositions(nativeForms.get(old.formGuid()), positions);
                        }
                        EditorKeyformWriteSupport.applyBatchDrawableProperties(
                                resolver,
                                nativeForms.get(old.formGuid()),
                                old.drawOrder(),
                                old.opacity(),
                                old.multiplyColor(),
                                old.screenColor(),
                                orders.get(old.formGuid()),
                                opacities.get(old.formGuid()),
                                multiplyColors.get(old.formGuid()),
                                screenColors.get(old.formGuid()));
                    }
                },
                this::read,
                EditorArtMeshKeyformAccess::stale,
                () -> restoreSnapshot(layout, restoreOpacity, restoreColor, admittedTargets));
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

    private EditorArtMeshKeyformAccess(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final List<Coordinate> coordinates,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.callSites = EditorObjectCallSites.open(this.resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.modelSource = modelSource;
        this.source = Objects.requireNonNull(currentSource.get());
        this.requireTransaction = Objects.requireNonNull(requireTransaction);
        this.writer = Objects.requireNonNull(writer);
        this.layout = read();
        this.selection = EditorKeyformSelectionSupport.select(
                axisViews(layout),
                cellViews(layout),
                morphFormGuids(layout),
                coordinateViews(coordinates),
                "ArtMesh",
                false);
        this.defaultFormGuid = selection.defaultFormGuid();
        this.form = formByGuid(selection.formGuid());
    }

    private EditorArtMeshKeyformAccess(
            final VerifiedMemberResolver resolver,
            final ArtMeshId id,
            final Supplier<Object> currentSource,
            final Object modelSource,
            final Runnable requireTransaction,
            final EditorKeyformWriter writer) {
        this.resolver = Objects.requireNonNull(resolver);
        this.callSites = EditorObjectCallSites.open(this.resolver);
        this.id = Objects.requireNonNull(id);
        this.currentSource = Objects.requireNonNull(currentSource);
        this.modelSource = modelSource;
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
        return EditorHostThread.dispatch("ArtMesh keyform coordinates", () -> {
            checked();
            return toCoordinates(selection.coordinates());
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
            return EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid());
        });
    }

    @Override
    public void setPositions(final List<Point2> positions) {
        final List<Point2> input = List.copyOf(positions);
        EditorHostThread.dispatch("ArtMesh stored keyform position edit", () -> {
            authorizeWrite(resolver);
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid())) {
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
        EditorKeyformWriteSupport.requireDrawOrder(drawOrder);
        EditorHostThread.dispatch("ArtMesh stored keyform draw order edit", () -> {
            authorizeWrite(resolver);
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid())) {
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
                    () -> EditorKeyformWriteSupport.setNativeDrawOrder(resolver, form, drawOrder),
                    false,
                    false);
            return null;
        });
    }

    @Override
    public void setOpacity(final float opacity) {
        EditorKeyformWriteSupport.requireUnitOpacity(opacity);
        EditorHostThread.dispatch("ArtMesh stored keyform opacity edit", () -> {
            authorizeWrite(resolver);
            authorizeOpacityWrite(resolver);
            requireTransaction.run();
            final ArtMeshAuthoringSnapshot before = checked();
            if (EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            final float currentOpacity = EditorKeyformWriteSupport.requireStoredOpacity(
                    target(before).opacity());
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
                    () -> EditorKeyformWriteSupport.setNativeOpacity(resolver, form, opacity),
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
                "ArtMesh stored keyform multiply color edit",
                "multiplyColor",
                "Set ArtMesh keyform multiply color",
                EditorKeyformWriteSupport.MULTIPLY_COLOR_ALIAS,
                true);
    }

    @Override
    public void setScreenColor(final Color color) {
        EditorKeyformSelectionSupport.requireUnitColor(color, "screenColor");
        setSingleColor(
                color,
                "ArtMesh stored keyform screen color edit",
                "screenColor",
                "Set ArtMesh keyform screen color",
                EditorKeyformWriteSupport.SCREEN_COLOR_ALIAS,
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
            final ArtMeshAuthoringSnapshot before = checked();
            if (EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid())) {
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
            write(
                    before,
                    expected,
                    property,
                    actionLabel,
                    () -> EditorKeyformWriteSupport.setNativeColor(resolver, colorAlias, form, color),
                    false,
                    true);
            return null;
        });
    }

    private void write(
            final ArtMeshAuthoringSnapshot before,
            final ArtMeshAuthoringSnapshot expected,
            final String property,
            final String label,
            final Runnable mutation,
            final boolean restoreOpacity,
            final boolean restoreColor) {
        EditorKeyformWriteSupport.writeSingleField(
                writer,
                form,
                selection.formGuid(),
                property,
                label,
                before,
                expected,
                this::checked,
                mutation,
                this::read,
                admittedTargets -> restoreSnapshot(before, restoreOpacity, restoreColor, admittedTargets));
    }

    private void restoreSnapshot(
            final ArtMeshAuthoringSnapshot before,
            final boolean restoreOpacity,
            final boolean restoreColor,
            final Set<String> admittedTargets) {
        final ArtMeshAuthoringSnapshot now = read();
        if (!sameLayout(before, now)) throw stale();
        final Set<String> restorable = EditorKeyformWriteSupport.restorableFormGuids(
                cellViews(before), morphFormGuids(before), defaultFormGuid, admittedTargets);
        // KEYFORM_EDIT snapshots every member. Restore its ordinary editable domain plus explicitly
        // admitted default/shared targets, not just our last field: native abort may already have
        // reverted earlier contributions. Never repair un-targeted protected (default/shared/morph/non-grid) forms.
        if (EditorKeyformWriteSupport.hasUnprotectedDrift(
                writer, before.forms(), now.forms(), Form::formGuid, restorable)) {
            return; // Complete restored() remains false; the coordinator reports recovery failure.
        }
        for (int i = 0; i < before.forms().size(); i++) {
            final Form old = before.forms().get(i);
            final Form current = now.forms().get(i);
            if (!old.positions().equals(current.positions())) {
                setNativePositions(formByGuid(old.formGuid()), old.positions());
            }
            if (!EditorKeyformWriteSupport.restoreDrawableProperties(
                    resolver,
                    () -> formByGuid(old.formGuid()),
                    old.formGuid(),
                    restorable,
                    old.drawOrder(),
                    current.drawOrder(),
                    old.opacity(),
                    current.opacity(),
                    old.multiplyColor(),
                    current.multiplyColor(),
                    old.screenColor(),
                    current.screenColor(),
                    restoreOpacity,
                    restoreColor)) {
                return;
            }
        }
    }

    private static void authorizeWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                EditorArtMeshKeyformSelectorContract.REQUIRED_ALIASES,
                WRITE_UNAVAILABLE);
    }

    private static void authorizeOpacityWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                EditorArtMeshKeyformSelectorContract.OPACITY_REQUIRED_ALIASES,
                OPACITY_WRITE_UNAVAILABLE);
    }

    private static void authorizeColorWrite(final VerifiedMemberResolver resolver) {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                EditorArtMeshKeyformSelectorContract.COLOR_REQUIRED_ALIASES,
                COLOR_WRITE_UNAVAILABLE);
    }

    private Object formByGuid(final String formGuid) {
        return EditorKeyformSelectionSupport.nativeForm(
                resolver, source, KEYFORMS_ALIAS, formGuid, EditorArtMeshKeyformAccess::stale);
    }

    private void verifyIdentities(final Map<String, Object> expected) {
        EditorKeyformSelectionSupport.requireFormIdentities(
                resolver, currentSource, source, KEYFORMS_ALIAS, false, expected, EditorArtMeshKeyformAccess::stale);
    }

    private ArtMeshAuthoringSnapshot checked() {
        final ArtMeshAuthoringSnapshot now = read();
        if (!sameLayout(layout, now)
                || !selection.equals(EditorKeyformSelectionSupport.select(
                        axisViews(now), cellViews(now), morphFormGuids(now), selection.coordinates(), "ArtMesh", false))
                || formByGuid(selection.formGuid()) != form) throw stale();
        return now;
    }

    private ArtMeshAuthoringSnapshot read() {
        if (currentSource.get() != source) throw stale();
        return new EditorArtMeshAuthoringReadAccess(resolver).read(id, source);
    }

    private void setNativePositions(final Object target, final List<Point2> positions) {
        final float[] values = new float[positions.size() * 2];
        for (int i = 0; i < positions.size(); i++) {
            values[i * 2] = positions.get(i).x();
            values[i * 2 + 1] = positions.get(i).y();
        }
        callSites.invoke("cubism.editor-model.art-mesh-form.set-positions", target, values);
    }

    private Form target(final ArtMeshAuthoringSnapshot snapshot) {
        return snapshot.forms().stream()
                .filter(value -> value.formGuid().equals(selection.formGuid()))
                .findFirst()
                .orElseThrow(EditorArtMeshKeyformAccess::stale);
    }

    /**
     * Strict exact-default base form selector reserved for morph-domain validation.
     *
     * @param snapshot snapshot
     * @return select morph domain base result
     */
    public static String selectMorphDomainBase(final ArtMeshAuthoringSnapshot snapshot) {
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
            if (cells.put(
                            EditorKeyformSelectionSupport.tuple(
                                    coordinateViews(cell.coordinates()), "duplicate ordinary coordinate dimension"),
                            cell)
                    != null) {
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

    private static List<AxisView> axisViews(final ArtMeshAuthoringSnapshot snapshot) {
        return snapshot.axes().stream()
                .map(a -> new AxisView(a.parameterGuid(), a.defaultValue(), a.keys()))
                .toList();
    }

    private static List<CellView> cellViews(final ArtMeshAuthoringSnapshot snapshot) {
        return snapshot.cells().stream()
                .map(c -> new CellView(c.formGuid(), coordinateViews(c.coordinates())))
                .toList();
    }

    private static Set<String> morphFormGuids(final ArtMeshAuthoringSnapshot snapshot) {
        return snapshot.morphKeys().stream()
                .map(ArtMeshAuthoringSnapshot.MorphKey::formGuid)
                .collect(Collectors.toSet());
    }

    private static List<CoordinateView> coordinateViews(final List<Coordinate> coordinates) {
        return EditorKeyformSelectionSupport.coordinateViews(coordinates, Coordinate::parameterGuid, Coordinate::value);
    }

    private static List<Coordinate> toCoordinates(final List<CoordinateView> coordinates) {
        return EditorKeyformSelectionSupport.toCoordinates(coordinates, Coordinate::new);
    }

    /**
     * Performs same layout on the active editor adapter.
     *
     * @param before before
     * @param after after
     * @return same layout result
     */
    public static boolean sameLayout(final ArtMeshAuthoringSnapshot before, final ArtMeshAuthoringSnapshot after) {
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
}
