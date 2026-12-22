package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import dev.turboism.sdk.cubism.model.WarpKeyformValues;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** One compare-and-set operation on ordinary stored Warp forms. */
final class EditorWarpKeyformAccess {
    @FunctionalInterface
    interface Writer {
        void write(
                Object form,
                String property,
                String label,
                Runnable mutation,
                java.util.function.BooleanSupplier applied,
                Runnable compensation,
                java.util.function.BooleanSupplier restored);
    }

    private record ValuePlan(
            Map<String, List<Point2>> controlPoints,
            Map<String, Float> opacities,
            Set<String> targetGuids,
            Optional<String> defaultFormGuid) {}

    private EditorWarpKeyformAccess() {}

    static void writeBatch(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            WarpAuthoringSnapshot expected,
            List<WarpKeyformPositions> edits,
            Runnable requireTransaction,
            Writer writer) {
        writeBatch(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeBatch(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            WarpAuthoringSnapshot expected,
            List<WarpKeyformPositions> edits,
            Runnable requireTransaction,
            Writer writer) {
        Objects.requireNonNull(expected, "expected");
        var input = List.copyOf(edits);
        if (input.size() > 4096
                || input.stream().mapToLong(e -> e.controlPoints().size()).sum()
                        > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES) {
            throw new IllegalArgumentException("Warp batch target/control budget exceeded");
        }
        var valueEdits = input.stream()
                .map(e -> new WarpKeyformValues(
                        e.coordinates(), e.formGuid(), Optional.of(e.controlPoints()), Optional.empty()))
                .toList();
        dispatchWrite(
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                valueEdits,
                "Warp stored keyform batch",
                "keyformPositionsBatch",
                "Set Warp ordinary keyform controls",
                false,
                requireTransaction,
                writer);
    }

    static void writeValues(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            WarpAuthoringSnapshot expected,
            List<WarpKeyformValues> edits,
            Runnable requireTransaction,
            Writer writer) {
        writeValues(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeValues(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            WarpAuthoringSnapshot expected,
            List<WarpKeyformValues> edits,
            Runnable requireTransaction,
            Writer writer) {
        Objects.requireNonNull(expected, "expected");
        var input = List.copyOf(edits);
        long pointCount = ((long) expected.rows() + 1) * ((long) expected.columns() + 1);
        if (input.size() > 4096 || (long) input.size() * pointCount > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES) {
            throw new IllegalArgumentException("Warp batch target/control budget exceeded");
        }
        boolean opacityWrite = input.stream().anyMatch(e -> e.opacity().isPresent());
        dispatchWrite(
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                input,
                "Warp stored keyform values batch",
                "keyformValuesBatch",
                "Set Warp ordinary keyform values",
                opacityWrite,
                requireTransaction,
                writer);
    }

    private static void dispatchWrite(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            WarpAuthoringSnapshot expected,
            List<WarpKeyformValues> input,
            String dispatchLabel,
            String property,
            String actionLabel,
            boolean opacityWrite,
            Runnable requireTransaction,
            Writer writer) {
        EditorHostThread.dispatch(dispatchLabel, () -> {
            if (!EditorReviewedGeneration.admits(resolver)
                    || !resolver.authorizesFeature(
                            EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                            EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                            EditorWarpAuthoringSelectorContract.WRITE_ALIASES)) {
                throw new UnsupportedOperationException("verified Warp stored writes unavailable");
            }
            if (opacityWrite
                    && !resolver.authorizesFeature(
                            EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                            EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                            EditorWarpAuthoringSelectorContract.OPACITY_WRITE_ALIASES)) {
                throw new UnsupportedOperationException("verified Warp stored opacity writes unavailable");
            }
            requireTransaction.run();
            Object source = currentSource.get();
            Supplier<WarpAuthoringSnapshot> read = () -> {
                if (currentSource.get() != source) throw stale();
                return new EditorWarpAuthoringReadAccess(resolver).read(id, source);
            };
            if (!read.get().equals(expected)) throw stale();
            Set<String> morphFormGuids = morphFormGuids(resolver, source);
            ValuePlan plan = planValues(expected, input, morphFormGuids);
            if (plan.defaultFormGuid().isPresent()
                    && plan.targetGuids().contains(plan.defaultFormGuid().get())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            var after = new WarpAuthoringSnapshot(
                    expected.deformerId(),
                    expected.sourceGuid(),
                    expected.rows(),
                    expected.columns(),
                    expected.quadTransform(),
                    expected.axes(),
                    expected.cells(),
                    expected.forms().stream()
                            .map(f -> new Form(
                                    f.formGuid(),
                                    plan.controlPoints().getOrDefault(f.formGuid(), f.controlPoints()),
                                    plan.opacities().containsKey(f.formGuid())
                                            ? Optional.of(plan.opacities().get(f.formGuid()))
                                            : f.opacity()))
                            .toList());
            if (after.equals(expected)) return null;
            var nativeForms = forms(resolver, source);
            if (!nativeForms
                    .keySet()
                    .equals(expected.forms().stream().map(Form::formGuid).collect(java.util.stream.Collectors.toSet())))
                throw stale();
            Runnable identityCheck = () -> {
                if (currentSource.get() != source) throw stale();
                var now = forms(resolver, source);
                if (!now.keySet().equals(nativeForms.keySet())
                        || now.entrySet().stream().anyMatch(e -> e.getValue() != nativeForms.get(e.getKey())))
                    throw stale();
            };
            Set<String> admittedTargets = plan.targetGuids();
            writer.write(
                    nativeForms.get(admittedTargets.iterator().next()),
                    property,
                    actionLabel,
                    () -> {
                        identityCheck.run();
                        if (!read.get().equals(expected)) throw stale();
                        for (var form : expected.forms()) {
                            var positions = plan.controlPoints().get(form.formGuid());
                            if (positions != null && !positions.equals(form.controlPoints())) {
                                set(resolver, nativeForms.get(form.formGuid()), positions);
                            }
                            var opacity = plan.opacities().get(form.formGuid());
                            if (opacity != null
                                    && Float.compare(opacity, form.opacity().orElseThrow()) != 0) {
                                setOpacity(resolver, nativeForms.get(form.formGuid()), opacity);
                            }
                        }
                    },
                    () -> {
                        identityCheck.run();
                        return read.get().equals(after);
                    },
                    () -> {
                        identityCheck.run();
                        var now = read.get();
                        if (!sameLayout(expected, now)) throw stale();
                        // Native abort can already have restored earlier contributions. Restore
                        // the independent ordinary domain plus explicitly admitted default/shared
                        // targets, never un-targeted protected forms.
                        var restorable = new HashSet<>(independentNonDefault(expected, plan.defaultFormGuid()));
                        restorable.addAll(admittedTargets);
                        restorable.removeAll(morphFormGuids);
                        for (int i = 0; i < expected.forms().size(); i++) {
                            var old = expected.forms().get(i);
                            var live = now.forms().get(i);
                            if (!restorable.contains(old.formGuid()) && !old.equals(live)) throw stale();
                        }
                        for (int i = 0; i < expected.forms().size(); i++) {
                            var old = expected.forms().get(i);
                            var live = now.forms().get(i);
                            if (!old.controlPoints().equals(live.controlPoints())) {
                                set(resolver, nativeForms.get(old.formGuid()), old.controlPoints());
                            }
                            if (opacityWrite && !old.opacity().equals(live.opacity())) {
                                if (!restorable.contains(old.formGuid())
                                        || old.opacity().isEmpty()
                                        || old.opacity().get() < 0f
                                        || old.opacity().get() > 1f) throw stale();
                                setOpacity(
                                        resolver,
                                        nativeForms.get(old.formGuid()),
                                        old.opacity().get());
                            }
                        }
                    },
                    () -> {
                        identityCheck.run();
                        return read.get().equals(expected);
                    });
            return null;
        });
    }

    static Map<String, List<Point2>> replacements(WarpAuthoringSnapshot before, List<WarpKeyformPositions> edits) {
        var valueEdits = List.copyOf(edits).stream()
                .map(e -> new WarpKeyformValues(
                        e.coordinates(), e.formGuid(), Optional.of(e.controlPoints()), Optional.empty()))
                .toList();
        return planValues(before, valueEdits, Set.of()).controlPoints();
    }

    private static ValuePlan planValues(
            WarpAuthoringSnapshot before, List<WarpKeyformValues> edits, Set<String> morphFormGuids) {
        for (var axis : before.axes()) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous Warp keys");
            }
        }
        var cells = new HashMap<Map<String, Float>, Cell>();
        var ordinaryCellsByForm = new HashMap<String, Set<Map<String, Float>>>();
        for (var cell : before.cells()) {
            var coords = tuple(cell.coordinates());
            if (cells.putIfAbsent(coords, cell) != null) {
                throw new IllegalArgumentException("duplicate Warp cell tuple");
            }
            ordinaryCellsByForm
                    .computeIfAbsent(cell.formGuid(), ignored -> new HashSet<>())
                    .add(coords);
        }
        var formsByGuid = new HashMap<String, Form>();
        before.forms().forEach(f -> formsByGuid.put(f.formGuid(), f));

        Optional<String> defaultFormGuid = optionalDefaultFormGuid(before, cells);
        long expectedPointCount = ((long) before.rows() + 1) * ((long) before.columns() + 1);

        var seenTuples = new HashSet<Map<String, Float>>();
        var editedCellsByForm = new HashMap<String, Set<Map<String, Float>>>();
        var canonicalByForm = new HashMap<String, WarpKeyformValues>();
        var controlPoints = new HashMap<String, List<Point2>>();
        var opacities = new HashMap<String, Float>();

        for (var edit : List.copyOf(edits)) {
            var coords = tuple(edit.coordinates());
            if (coords.size() != before.axes().size()
                    || before.axes().stream()
                            .anyMatch(a -> !coords.containsKey(a.parameterGuid())
                                    || !a.keys().contains(coords.get(a.parameterGuid())))) {
                throw new IllegalArgumentException("Warp batch requires every declared parameter/key");
            }
            if (!seenTuples.add(coords)) {
                throw new IllegalArgumentException("duplicate Warp batch coordinate target");
            }
            var cell = cells.get(coords);
            if (cell == null || !cell.formGuid().equals(edit.formGuid())) {
                throw new IllegalArgumentException("missing or mismatched Warp batch target");
            }
            if (morphFormGuids.contains(edit.formGuid())) {
                throw new IllegalArgumentException("Warp ordinary keyform aliases a morph target");
            }
            var oldForm = formsByGuid.get(edit.formGuid());
            if (oldForm == null) {
                throw new IllegalArgumentException("missing stored Warp form");
            }
            edit.controlPoints().ifPresent(points -> {
                if (points.size() != expectedPointCount) {
                    throw new IllegalArgumentException("wrong Warp control point count");
                }
            });
            edit.opacity().ifPresent(value -> {
                float oldOpacity = oldForm.opacity()
                        .orElseThrow(() -> new UnsupportedOperationException("stored Warp opacity is unknown"));
                if (oldOpacity < 0f || oldOpacity > 1f) {
                    throw new UnsupportedOperationException("stored Warp opacity is outside supported range");
                }
            });

            editedCellsByForm
                    .computeIfAbsent(edit.formGuid(), ignored -> new HashSet<>())
                    .add(coords);
            var prior = canonicalByForm.putIfAbsent(edit.formGuid(), edit);
            if (prior != null && !samePayload(prior, edit)) {
                throw new IllegalArgumentException("conflicting sibling payloads for shared Warp form");
            }
            edit.controlPoints().ifPresent(points -> controlPoints.put(edit.formGuid(), points));
            edit.opacity().ifPresent(opacity -> opacities.put(edit.formGuid(), opacity));
        }

        for (var edited : editedCellsByForm.entrySet()) {
            var allSiblings = ordinaryCellsByForm.get(edited.getKey());
            if (allSiblings == null || !edited.getValue().equals(allSiblings)) {
                throw new IllegalArgumentException(
                        "shared Warp ordinary form requires all sibling cells to be explicitly enumerated");
            }
        }

        return new ValuePlan(
                Map.copyOf(controlPoints),
                Map.copyOf(opacities),
                Set.copyOf(editedCellsByForm.keySet()),
                defaultFormGuid);
    }

    private static boolean samePayload(WarpKeyformValues a, WarpKeyformValues b) {
        if (!a.controlPoints().equals(b.controlPoints())) return false;
        if (a.opacity().isPresent() != b.opacity().isPresent()) return false;
        return a.opacity().isEmpty()
                || Float.compare(a.opacity().get(), b.opacity().get()) == 0;
    }

    private static Optional<String> optionalDefaultFormGuid(
            WarpAuthoringSnapshot snapshot, Map<Map<String, Float>, Cell> cells) {
        var defaults = new HashMap<String, Float>();
        for (var axis : snapshot.axes()) {
            if (!axis.keys().contains(axis.defaultValue())) {
                return Optional.empty();
            }
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        var base = cells.get(defaults);
        return base == null ? Optional.empty() : Optional.of(base.formGuid());
    }

    private static Set<String> independentNonDefault(WarpAuthoringSnapshot snapshot, Optional<String> defaultFormGuid) {
        var references = new HashMap<String, Integer>();
        for (var cell : snapshot.cells()) references.merge(cell.formGuid(), 1, Integer::sum);
        defaultFormGuid.ifPresent(references::remove);
        return references.entrySet().stream()
                .filter(e -> e.getValue() == 1)
                .map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toSet());
    }

    private static Set<String> morphFormGuids(VerifiedMemberResolver resolver, Object source) {
        if (!resolver.hasAlias("cubism.editor-model.morph-target.keyform-guid")) {
            return Set.of();
        }
        Object set = resolver.invoke("cubism.editor-model.parameter-controllable.morph-target-set", source);
        if (set == null) return Set.of();
        Object rawTargets = resolver.invoke("cubism.editor-model.morph-target-set.morph-targets", set);
        if (!(rawTargets instanceof List<?> targets) || targets.isEmpty()) return Set.of();
        var guids = new HashSet<String>();
        for (Object target : targets) {
            Object nativeGuid = resolver.invoke("cubism.editor-model.morph-target.keyform-guid", target);
            if (nativeGuid == null) continue;
            Object value = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (value instanceof String text && !text.isBlank()) {
                guids.add(text);
            }
        }
        return Set.copyOf(guids);
    }

    private static Map<String, Float> tuple(List<Coordinate> coordinates) {
        var values = new HashMap<String, Float>();
        for (var coordinate : coordinates)
            if (values.putIfAbsent(coordinate.parameterGuid(), coordinate.value()) != null)
                throw new IllegalArgumentException("duplicate Warp coordinate dimension");
        return Map.copyOf(values);
    }

    private static Map<String, Object> forms(VerifiedMemberResolver resolver, Object source) {
        Object grid = resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        Object raw = resolver.invoke("cubism.editor-model.warp-source.keyforms", source);
        if (!(raw instanceof List<?> list)) throw stale();
        var result = new HashMap<String, Object>();
        for (Object form : list) {
            Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", form);
            Object gridRows =
                    resolver.invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid);
            if (!(gridRows instanceof List<?> rows) || rows.isEmpty()) continue;
            Object value = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (!(value instanceof String guid) || result.putIfAbsent(guid, form) != null) throw stale();
        }
        return result;
    }

    private static void set(VerifiedMemberResolver resolver, Object form, List<Point2> points) {
        var values = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            values[2 * i] = points.get(i).x();
            values[2 * i + 1] = points.get(i).y();
        }
        resolver.invoke("cubism.editor-model.warp-form.set-positions", form, values);
    }

    private static void setOpacity(VerifiedMemberResolver resolver, Object form, float opacity) {
        resolver.invoke("cubism.editor-model.deformer-form.set-opacity", form, opacity);
    }

    private static boolean sameLayout(WarpAuthoringSnapshot a, WarpAuthoringSnapshot b) {
        return a.deformerId().equals(b.deformerId())
                && a.sourceGuid().equals(b.sourceGuid())
                && a.rows() == b.rows()
                && a.columns() == b.columns()
                && a.quadTransform() == b.quadTransform()
                && a.axes().equals(b.axes())
                && a.cells().equals(b.cells())
                && a.forms().stream()
                        .map(Form::formGuid)
                        .toList()
                        .equals(b.forms().stream().map(Form::formGuid).toList());
    }

    private static IllegalStateException stale() {
        return new IllegalStateException("stored Warp source/form/layout changed");
    }
}
