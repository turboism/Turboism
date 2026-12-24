package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Shared compare-and-set orchestration, grid validation, native lookup, and rollback for ordinary deformer keyforms. */
final class EditorDeformerKeyformSupport {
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
    }

    @FunctionalInterface
    interface SnapshotReader<S> {
        S read(VerifiedMemberResolver resolver, DeformerId id, Object source);
    }

    @FunctionalInterface
    interface SnapshotRebuilder<S, V> {
        S rebuild(
                S expected,
                Map<String, V> values,
                Map<String, Float> opacities,
                Map<String, Color> multiplyColors,
                Map<String, Color> screenColors);
    }

    @FunctionalInterface
    interface NativeValueWriter<V> {
        void write(VerifiedMemberResolver resolver, Object form, V value);
    }

    record Coordinate(String parameterGuid, float value) {}

    record Axis(String parameterGuid, float defaultValue, List<Float> keys) {}

    record Cell(String formGuid, List<Coordinate> coordinates) {}

    record Form<V>(
            String formGuid,
            V value,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {}

    record KeyformEdit<V>(
            List<Coordinate> coordinates,
            String formGuid,
            Optional<V> value,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {}

    record ValuePlan<V>(
            Map<String, V> values,
            Map<String, Float> opacities,
            Map<String, Color> multiplyColors,
            Map<String, Color> screenColors,
            Set<String> targetGuids,
            Optional<String> defaultFormGuid) {}

    record DeformerKeyformCodec<S, V>(
            String label,
            String adapterSliceId,
            String writeCapabilityId,
            Set<String> writeAliases,
            Set<String> opacityWriteAliases,
            Set<String> colorWriteAliases,
            String nativeKeyformsAlias,
            SnapshotReader<S> snapshotReader,
            Function<S, List<Axis>> axes,
            Function<S, List<Cell>> cells,
            Function<S, List<Form<V>>> forms,
            BiPredicate<S, S> sameLayout,
            SnapshotRebuilder<S, V> rebuildSnapshot,
            BiConsumer<S, V> payloadValidator,
            NativeValueWriter<V> nativeValueWriter) {
        DeformerKeyformCodec {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(adapterSliceId, "adapterSliceId");
            Objects.requireNonNull(writeCapabilityId, "writeCapabilityId");
            writeAliases = Set.copyOf(Objects.requireNonNull(writeAliases, "writeAliases"));
            opacityWriteAliases = Set.copyOf(Objects.requireNonNull(opacityWriteAliases, "opacityWriteAliases"));
            colorWriteAliases = Set.copyOf(Objects.requireNonNull(colorWriteAliases, "colorWriteAliases"));
            Objects.requireNonNull(nativeKeyformsAlias, "nativeKeyformsAlias");
            Objects.requireNonNull(snapshotReader, "snapshotReader");
            Objects.requireNonNull(axes, "axes");
            Objects.requireNonNull(cells, "cells");
            Objects.requireNonNull(forms, "forms");
            Objects.requireNonNull(sameLayout, "sameLayout");
            Objects.requireNonNull(rebuildSnapshot, "rebuildSnapshot");
            Objects.requireNonNull(nativeValueWriter, "nativeValueWriter");
        }
    }

    private EditorDeformerKeyformSupport() {}

    static <S, V> void dispatchWrite(
            DeformerKeyformCodec<S, V> codec,
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            S expected,
            List<KeyformEdit<V>> input,
            String dispatchLabel,
            String property,
            String actionLabel,
            boolean opacityWrite,
            boolean colorWrite,
            Runnable requireTransaction,
            Writer writer) {
        EditorHostThread.dispatch(dispatchLabel, () -> {
            if (!EditorReviewedGeneration.admits(resolver)
                    || !resolver.authorizesFeature(
                            codec.adapterSliceId(), codec.writeCapabilityId(), codec.writeAliases())) {
                throw new UnsupportedOperationException("verified " + codec.label() + " stored writes unavailable");
            }
            if (opacityWrite
                    && !resolver.authorizesFeature(
                            codec.adapterSliceId(), codec.writeCapabilityId(), codec.opacityWriteAliases())) {
                throw new UnsupportedOperationException(
                        "verified " + codec.label() + " stored opacity writes unavailable");
            }
            if (colorWrite
                    && !resolver.authorizesFeature(
                            codec.adapterSliceId(), codec.writeCapabilityId(), codec.colorWriteAliases())) {
                throw new UnsupportedOperationException(
                        "verified " + codec.label() + " stored color writes unavailable");
            }
            requireTransaction.run();
            Object source = currentSource.get();
            Supplier<S> read = () -> {
                if (currentSource.get() != source) throw stale(codec);
                return codec.snapshotReader().read(resolver, id, source);
            };
            if (!read.get().equals(expected)) throw stale(codec);
            Set<String> morphFormGuids = morphFormGuids(resolver, source);
            ValuePlan<V> plan = planValues(codec, expected, input, morphFormGuids);
            if (plan.defaultFormGuid().isPresent()
                    && plan.targetGuids().contains(plan.defaultFormGuid().get())) {
                EditorDefaultKeyformLockAccess.requireDefaultKeyformUnlocked(resolver, modelSource);
            }
            S after = codec.rebuildSnapshot()
                    .rebuild(expected, plan.values(), plan.opacities(), plan.multiplyColors(), plan.screenColors());
            if (after.equals(expected)) return null;
            List<Form<V>> expectedForms = codec.forms().apply(expected);
            var nativeForms = forms(codec, resolver, source);
            if (!nativeForms
                    .keySet()
                    .equals(expectedForms.stream().map(Form::formGuid).collect(Collectors.toSet()))) {
                throw stale(codec);
            }
            Runnable identityCheck = () -> {
                if (currentSource.get() != source) throw stale(codec);
                var now = forms(codec, resolver, source);
                if (!now.keySet().equals(nativeForms.keySet())
                        || now.entrySet().stream().anyMatch(e -> e.getValue() != nativeForms.get(e.getKey()))) {
                    throw stale(codec);
                }
            };
            Set<String> admittedTargets = plan.targetGuids();
            writer.write(
                    nativeForms.get(admittedTargets.iterator().next()),
                    property,
                    actionLabel,
                    () -> {
                        identityCheck.run();
                        if (!read.get().equals(expected)) throw stale(codec);
                        for (var form : expectedForms) {
                            var value = plan.values().get(form.formGuid());
                            if (value != null && !value.equals(form.value())) {
                                codec.nativeValueWriter().write(resolver, nativeForms.get(form.formGuid()), value);
                            }
                            var opacity = plan.opacities().get(form.formGuid());
                            if (opacity != null
                                    && Float.compare(opacity, form.opacity().orElseThrow()) != 0) {
                                setOpacity(resolver, nativeForms.get(form.formGuid()), opacity);
                            }
                            var multiplyColor = plan.multiplyColors().get(form.formGuid());
                            if (multiplyColor != null
                                    && !multiplyColor.equals(
                                            form.multiplyColor().orElseThrow())) {
                                setColor(
                                        resolver,
                                        "cubism.editor-model.deformer-form.multiply-color",
                                        nativeForms.get(form.formGuid()),
                                        multiplyColor);
                            }
                            var screenColor = plan.screenColors().get(form.formGuid());
                            if (screenColor != null
                                    && !screenColor.equals(form.screenColor().orElseThrow())) {
                                setColor(
                                        resolver,
                                        "cubism.editor-model.deformer-form.screen-color",
                                        nativeForms.get(form.formGuid()),
                                        screenColor);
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
                        if (!codec.sameLayout().test(expected, now)) throw stale(codec);
                        // Native abort can already have restored earlier contributions. Restore
                        // the independent ordinary domain plus explicitly admitted default/shared
                        // targets, never un-targeted protected forms.
                        var restorable = new HashSet<>(independentNonDefault(codec, expected, plan.defaultFormGuid()));
                        restorable.addAll(admittedTargets);
                        restorable.removeAll(morphFormGuids);
                        List<Form<V>> liveForms = codec.forms().apply(now);
                        for (int i = 0; i < expectedForms.size(); i++) {
                            var old = expectedForms.get(i);
                            var live = liveForms.get(i);
                            if (!restorable.contains(old.formGuid()) && !old.equals(live)) throw stale(codec);
                        }
                        for (int i = 0; i < expectedForms.size(); i++) {
                            var old = expectedForms.get(i);
                            var live = liveForms.get(i);
                            if (!old.value().equals(live.value())) {
                                codec.nativeValueWriter().write(resolver, nativeForms.get(old.formGuid()), old.value());
                            }
                            if (opacityWrite && !old.opacity().equals(live.opacity())) {
                                if (!restorable.contains(old.formGuid())
                                        || old.opacity().isEmpty()
                                        || old.opacity().get() < 0f
                                        || old.opacity().get() > 1f) throw stale(codec);
                                setOpacity(
                                        resolver,
                                        nativeForms.get(old.formGuid()),
                                        old.opacity().get());
                            }
                            if (colorWrite && !old.multiplyColor().equals(live.multiplyColor())) {
                                if (!restorable.contains(old.formGuid())
                                        || old.multiplyColor().isEmpty()) throw stale(codec);
                                setColor(
                                        resolver,
                                        "cubism.editor-model.deformer-form.multiply-color",
                                        nativeForms.get(old.formGuid()),
                                        old.multiplyColor().get());
                            }
                            if (colorWrite && !old.screenColor().equals(live.screenColor())) {
                                if (!restorable.contains(old.formGuid())
                                        || old.screenColor().isEmpty()) throw stale(codec);
                                setColor(
                                        resolver,
                                        "cubism.editor-model.deformer-form.screen-color",
                                        nativeForms.get(old.formGuid()),
                                        old.screenColor().get());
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

    static <S, V> ValuePlan<V> planValues(
            DeformerKeyformCodec<S, V> codec, S before, List<KeyformEdit<V>> edits, Set<String> morphFormGuids) {
        List<Axis> axes = codec.axes().apply(before);
        for (var axis : axes) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous " + codec.label() + " keys");
            }
        }
        var cells = new HashMap<Map<String, Float>, Cell>();
        var ordinaryCellsByForm = new HashMap<String, Set<Map<String, Float>>>();
        for (var cell : codec.cells().apply(before)) {
            var coords = tuple(codec, cell.coordinates());
            if (cells.putIfAbsent(coords, cell) != null) {
                throw new IllegalArgumentException("duplicate " + codec.label() + " cell tuple");
            }
            ordinaryCellsByForm
                    .computeIfAbsent(cell.formGuid(), ignored -> new HashSet<>())
                    .add(coords);
        }
        var formsByGuid = new HashMap<String, Form<V>>();
        codec.forms().apply(before).forEach(f -> formsByGuid.put(f.formGuid(), f));

        Optional<String> defaultFormGuid = optionalDefaultFormGuid(axes, cells);

        var seenTuples = new HashSet<Map<String, Float>>();
        var editedCellsByForm = new HashMap<String, Set<Map<String, Float>>>();
        var canonicalByForm = new HashMap<String, KeyformEdit<V>>();
        var values = new HashMap<String, V>();
        var opacities = new HashMap<String, Float>();
        var multiplyColors = new HashMap<String, Color>();
        var screenColors = new HashMap<String, Color>();

        for (var edit : List.copyOf(edits)) {
            var coords = tuple(codec, edit.coordinates());
            if (coords.size() != axes.size()
                    || axes.stream()
                            .anyMatch(a -> !coords.containsKey(a.parameterGuid())
                                    || !a.keys().contains(coords.get(a.parameterGuid())))) {
                throw new IllegalArgumentException(codec.label() + " batch requires every declared parameter/key");
            }
            if (!seenTuples.add(coords)) {
                throw new IllegalArgumentException("duplicate " + codec.label() + " batch coordinate target");
            }
            var cell = cells.get(coords);
            if (cell == null || !cell.formGuid().equals(edit.formGuid())) {
                throw new IllegalArgumentException("missing or mismatched " + codec.label() + " batch target");
            }
            if (morphFormGuids.contains(edit.formGuid())) {
                throw new IllegalArgumentException(codec.label() + " ordinary keyform aliases a morph target");
            }
            var oldForm = formsByGuid.get(edit.formGuid());
            if (oldForm == null) {
                throw new IllegalArgumentException("missing stored " + codec.label() + " form");
            }
            if (codec.payloadValidator() != null) {
                edit.value().ifPresent(value -> codec.payloadValidator().accept(before, value));
            }
            edit.opacity().ifPresent(value -> {
                float oldOpacity = oldForm.opacity()
                        .orElseThrow(() ->
                                new UnsupportedOperationException("stored " + codec.label() + " opacity is unknown"));
                if (oldOpacity < 0f || oldOpacity > 1f) {
                    throw new UnsupportedOperationException(
                            "stored " + codec.label() + " opacity is outside supported range");
                }
            });
            edit.multiplyColor().ifPresent(value -> {
                if (oldForm.multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("stored " + codec.label() + " multiply color is unknown");
                }
            });
            edit.screenColor().ifPresent(value -> {
                if (oldForm.screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("stored " + codec.label() + " screen color is unknown");
                }
            });

            editedCellsByForm
                    .computeIfAbsent(edit.formGuid(), ignored -> new HashSet<>())
                    .add(coords);
            var prior = canonicalByForm.putIfAbsent(edit.formGuid(), edit);
            if (prior != null && !samePayload(prior, edit)) {
                throw new IllegalArgumentException(
                        "conflicting sibling payloads for shared " + codec.label() + " form");
            }
            edit.value().ifPresent(value -> values.put(edit.formGuid(), value));
            edit.opacity().ifPresent(opacity -> opacities.put(edit.formGuid(), opacity));
            edit.multiplyColor().ifPresent(color -> multiplyColors.put(edit.formGuid(), color));
            edit.screenColor().ifPresent(color -> screenColors.put(edit.formGuid(), color));
        }

        for (var edited : editedCellsByForm.entrySet()) {
            var allSiblings = ordinaryCellsByForm.get(edited.getKey());
            if (allSiblings == null || !edited.getValue().equals(allSiblings)) {
                throw new IllegalArgumentException("shared " + codec.label()
                        + " ordinary form requires all sibling cells to be explicitly enumerated");
            }
        }

        return new ValuePlan<>(
                Map.copyOf(values),
                Map.copyOf(opacities),
                Map.copyOf(multiplyColors),
                Map.copyOf(screenColors),
                Set.copyOf(editedCellsByForm.keySet()),
                defaultFormGuid);
    }

    private static <V> boolean samePayload(KeyformEdit<V> a, KeyformEdit<V> b) {
        if (!a.value().equals(b.value())) return false;
        if (!a.multiplyColor().equals(b.multiplyColor()) || !a.screenColor().equals(b.screenColor())) return false;
        if (a.opacity().isPresent() != b.opacity().isPresent()) return false;
        return a.opacity().isEmpty()
                || Float.compare(a.opacity().get(), b.opacity().get()) == 0;
    }

    private static Optional<String> optionalDefaultFormGuid(List<Axis> axes, Map<Map<String, Float>, Cell> cells) {
        var defaults = new HashMap<String, Float>();
        for (var axis : axes) {
            if (!axis.keys().contains(axis.defaultValue())) {
                return Optional.empty();
            }
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        var base = cells.get(defaults);
        return base == null ? Optional.empty() : Optional.of(base.formGuid());
    }

    private static <S, V> Set<String> independentNonDefault(
            DeformerKeyformCodec<S, V> codec, S snapshot, Optional<String> defaultFormGuid) {
        var references = new HashMap<String, Integer>();
        for (var cell : codec.cells().apply(snapshot)) references.merge(cell.formGuid(), 1, Integer::sum);
        defaultFormGuid.ifPresent(references::remove);
        return references.entrySet().stream()
                .filter(e -> e.getValue() == 1)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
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

    private static Map<String, Float> tuple(DeformerKeyformCodec<?, ?> codec, List<Coordinate> coordinates) {
        var values = new HashMap<String, Float>();
        for (var coordinate : coordinates) {
            if (values.putIfAbsent(coordinate.parameterGuid(), coordinate.value()) != null) {
                throw new IllegalArgumentException("duplicate " + codec.label() + " coordinate dimension");
            }
        }
        return Map.copyOf(values);
    }

    private static Map<String, Object> forms(
            DeformerKeyformCodec<?, ?> codec, VerifiedMemberResolver resolver, Object source) {
        Object grid = resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        Object raw = resolver.invoke(codec.nativeKeyformsAlias(), source);
        if (!(raw instanceof List<?> list)) throw stale(codec);
        var result = new HashMap<String, Object>();
        for (Object form : list) {
            Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", form);
            Object gridRows =
                    resolver.invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid);
            if (!(gridRows instanceof List<?> rows) || rows.isEmpty()) continue;
            Object value = resolver.invoke("cubism.editor-model.form-guid.value", nativeGuid);
            if (!(value instanceof String guid) || result.putIfAbsent(guid, form) != null) throw stale(codec);
        }
        return result;
    }

    private static void setOpacity(VerifiedMemberResolver resolver, Object form, float opacity) {
        resolver.invoke("cubism.editor-model.deformer-form.set-opacity", form, opacity);
    }

    private static void setColor(VerifiedMemberResolver resolver, String colorAlias, Object form, Color color) {
        Object nativeColor = resolver.invoke(colorAlias, form);
        if (nativeColor == null) {
            throw new IllegalStateException("stored deformer color is null");
        }
        resolver.invoke("cubism.editor-model.float-color.set-red", nativeColor, Float.valueOf(color.red()));
        resolver.invoke("cubism.editor-model.float-color.set-green", nativeColor, Float.valueOf(color.green()));
        resolver.invoke("cubism.editor-model.float-color.set-blue", nativeColor, Float.valueOf(color.blue()));
        resolver.invoke("cubism.editor-model.float-color.set-alpha", nativeColor, Float.valueOf(color.alpha()));
    }

    private static IllegalStateException stale(DeformerKeyformCodec<?, ?> codec) {
        return new IllegalStateException("stored " + codec.label() + " source/form/layout changed");
    }
}
