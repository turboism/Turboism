package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Axis;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Cell;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Coordinate;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.DeformerKeyformCodec;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Form;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.KeyformEdit;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationKeyformForm;
import dev.turboism.sdk.cubism.model.RotationKeyformValues;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** One compare-and-set operation on ordinary stored Rotation forms. */
final class EditorRotationKeyformAccess {
    @FunctionalInterface
    interface Writer extends EditorDeformerKeyformSupport.Writer {}

    private static final DeformerKeyformCodec<RotationAuthoringSnapshot, RotationDeformerForm> CODEC =
            new DeformerKeyformCodec<>(
                    "Rotation",
                    EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                    EditorRotationAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                    EditorRotationAuthoringSelectorContract.WRITE_ALIASES,
                    EditorRotationAuthoringSelectorContract.OPACITY_WRITE_ALIASES,
                    EditorRotationAuthoringSelectorContract.COLOR_WRITE_ALIASES,
                    "cubism.editor-model.rotation-source.keyforms",
                    (resolver, id, source) -> new EditorRotationAuthoringReadAccess(resolver).read(id, source),
                    snapshot -> snapshot.axes().stream()
                            .map(a -> new Axis(a.parameterGuid(), a.defaultValue(), a.keys()))
                            .toList(),
                    snapshot -> snapshot.cells().stream()
                            .map(c -> new Cell(c.formGuid(), coordinates(c.coordinates())))
                            .toList(),
                    snapshot -> snapshot.forms().stream()
                            .map(f -> new Form<>(
                                    f.formGuid(), f.value(), f.opacity(), f.multiplyColor(), f.screenColor()))
                            .toList(),
                    EditorRotationKeyformAccess::sameLayout,
                    EditorRotationKeyformAccess::rebuildSnapshot,
                    null,
                    EditorRotationKeyformAccess::set);

    private EditorRotationKeyformAccess() {}

    static void writeBatch(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            RotationAuthoringSnapshot expected,
            List<RotationKeyformForm> edits,
            Runnable requireTransaction,
            Writer writer) {
        writeBatch(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeBatch(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            RotationAuthoringSnapshot expected,
            List<RotationKeyformForm> edits,
            Runnable requireTransaction,
            Writer writer) {
        Objects.requireNonNull(expected, "expected");
        var input = List.copyOf(edits);
        if (input.size() > RotationAuthoringSnapshot.MAX_FORMS) {
            throw new IllegalArgumentException("Rotation batch target/control budget exceeded");
        }
        var valueEdits = input.stream().map(EditorRotationKeyformAccess::toEdit).toList();
        EditorDeformerKeyformSupport.dispatchWrite(
                CODEC,
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                valueEdits,
                "Rotation stored keyform batch",
                "keyformFormsBatch",
                "Set Rotation ordinary keyform forms",
                false,
                false,
                requireTransaction,
                writer);
    }

    static void writeValues(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            RotationAuthoringSnapshot expected,
            List<RotationKeyformValues> edits,
            Runnable requireTransaction,
            Writer writer) {
        writeValues(resolver, id, currentSource, null, expected, edits, requireTransaction, writer);
    }

    static void writeValues(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            RotationAuthoringSnapshot expected,
            List<RotationKeyformValues> edits,
            Runnable requireTransaction,
            Writer writer) {
        Objects.requireNonNull(expected, "expected");
        var input = List.copyOf(edits);
        if (input.size() > RotationAuthoringSnapshot.MAX_FORMS) {
            throw new IllegalArgumentException("Rotation batch target/control budget exceeded");
        }
        boolean opacityWrite = input.stream().anyMatch(e -> e.opacity().isPresent());
        boolean colorWrite = input.stream()
                .anyMatch(e -> e.multiplyColor().isPresent() || e.screenColor().isPresent());
        var valueEdits = input.stream().map(EditorRotationKeyformAccess::toEdit).toList();
        EditorDeformerKeyformSupport.dispatchWrite(
                CODEC,
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                valueEdits,
                "Rotation stored keyform values batch",
                "keyformValuesBatch",
                "Set Rotation ordinary keyform values",
                opacityWrite,
                colorWrite,
                requireTransaction,
                writer);
    }

    static Map<String, RotationDeformerForm> replacements(
            RotationAuthoringSnapshot before, List<RotationKeyformForm> edits) {
        var valueEdits = List.copyOf(edits).stream()
                .map(EditorRotationKeyformAccess::toEdit)
                .toList();
        return EditorDeformerKeyformSupport.planValues(CODEC, before, valueEdits, Set.of())
                .values();
    }

    private static List<Coordinate> coordinates(List<RotationAuthoringSnapshot.Coordinate> coordinates) {
        return coordinates.stream()
                .map(c -> new Coordinate(c.parameterGuid(), c.value()))
                .toList();
    }

    private static KeyformEdit<RotationDeformerForm> toEdit(RotationKeyformForm edit) {
        return new KeyformEdit<>(
                coordinates(edit.coordinates()),
                edit.formGuid(),
                Optional.of(edit.value()),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static KeyformEdit<RotationDeformerForm> toEdit(RotationKeyformValues edit) {
        return new KeyformEdit<>(
                coordinates(edit.coordinates()),
                edit.formGuid(),
                edit.value(),
                edit.opacity(),
                edit.multiplyColor(),
                edit.screenColor());
    }

    private static RotationAuthoringSnapshot rebuildSnapshot(
            RotationAuthoringSnapshot expected,
            Map<String, RotationDeformerForm> values,
            Map<String, Float> opacities,
            Map<String, Color> multiplyColors,
            Map<String, Color> screenColors) {
        return new RotationAuthoringSnapshot(
                expected.deformerId(),
                expected.sourceGuid(),
                expected.baseAngle(),
                expected.axes(),
                expected.cells(),
                expected.forms().stream()
                        .map(f -> new RotationAuthoringSnapshot.Form(
                                f.formGuid(),
                                values.getOrDefault(f.formGuid(), f.value()),
                                opacities.containsKey(f.formGuid())
                                        ? Optional.of(opacities.get(f.formGuid()))
                                        : f.opacity(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList());
    }

    private static void set(VerifiedMemberResolver resolver, Object form, RotationDeformerForm value) {
        resolver.invoke("cubism.editor-model.rotation-form.set-angle", form, value.angle());
        resolver.invoke("cubism.editor-model.rotation-form.set-origin-x", form, value.originX());
        resolver.invoke("cubism.editor-model.rotation-form.set-origin-y", form, value.originY());
        resolver.invoke("cubism.editor-model.rotation-form.set-scale", form, value.scale());
        resolver.invoke("cubism.editor-model.rotation-form.set-reflect-x", form, value.reflectedX());
        resolver.invoke("cubism.editor-model.rotation-form.set-reflect-y", form, value.reflectedY());
    }

    private static boolean sameLayout(RotationAuthoringSnapshot a, RotationAuthoringSnapshot b) {
        return a.deformerId().equals(b.deformerId())
                && a.sourceGuid().equals(b.sourceGuid())
                && a.baseAngle() == b.baseAngle()
                && a.axes().equals(b.axes())
                && a.cells().equals(b.cells())
                && a.forms().stream()
                        .map(RotationAuthoringSnapshot.Form::formGuid)
                        .toList()
                        .equals(b.forms().stream()
                                .map(RotationAuthoringSnapshot.Form::formGuid)
                                .toList());
    }
}
