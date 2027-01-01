package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Axis;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Cell;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Coordinate;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.DeformerKeyformCodec;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.Form;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerKeyformSupport.KeyformEdit;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import dev.turboism.sdk.cubism.model.WarpKeyformValues;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** One compare-and-set operation on ordinary stored Warp forms. */
final class EditorWarpKeyformAccess {
    @FunctionalInterface
    interface Writer extends EditorDeformerKeyformSupport.Writer {}

    private static final DeformerKeyformCodec<WarpAuthoringSnapshot, List<Point2>> CODEC = new DeformerKeyformCodec<>(
            "Warp",
            EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
            EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
            EditorWarpAuthoringSelectorContract.WRITE_ALIASES,
            EditorWarpAuthoringSelectorContract.OPACITY_WRITE_ALIASES,
            EditorWarpAuthoringSelectorContract.COLOR_WRITE_ALIASES,
            "cubism.editor-model.warp-source.keyforms",
            (resolver, id, source) -> new EditorWarpAuthoringReadAccess(resolver).read(id, source),
            snapshot -> snapshot.axes().stream()
                    .map(a -> new Axis(a.parameterGuid(), a.defaultValue(), a.keys()))
                    .toList(),
            snapshot -> snapshot.cells().stream()
                    .map(c -> new Cell(c.formGuid(), coordinates(c.coordinates())))
                    .toList(),
            snapshot -> snapshot.forms().stream()
                    .map(f -> new Form<>(
                            f.formGuid(), f.controlPoints(), f.opacity(), f.multiplyColor(), f.screenColor()))
                    .toList(),
            EditorWarpKeyformAccess::sameLayout,
            EditorWarpKeyformAccess::rebuildSnapshot,
            EditorWarpKeyformAccess::validateControlPointCount,
            EditorWarpKeyformAccess::set);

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
        var valueEdits = input.stream().map(EditorWarpKeyformAccess::toEdit).toList();
        EditorDeformerKeyformSupport.dispatchWrite(
                CODEC,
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
        boolean colorWrite = input.stream()
                .anyMatch(e -> e.multiplyColor().isPresent() || e.screenColor().isPresent());
        var valueEdits = input.stream().map(EditorWarpKeyformAccess::toEdit).toList();
        EditorDeformerKeyformSupport.dispatchWrite(
                CODEC,
                resolver,
                id,
                currentSource,
                modelSource,
                expected,
                valueEdits,
                "Warp stored keyform values batch",
                "keyformValuesBatch",
                "Set Warp ordinary keyform values",
                opacityWrite,
                colorWrite,
                requireTransaction,
                writer);
    }

    static Map<String, List<Point2>> replacements(WarpAuthoringSnapshot before, List<WarpKeyformPositions> edits) {
        var valueEdits =
                List.copyOf(edits).stream().map(EditorWarpKeyformAccess::toEdit).toList();
        return EditorDeformerKeyformSupport.planValues(CODEC, before, valueEdits, Set.of())
                .values();
    }

    private static List<Coordinate> coordinates(List<WarpAuthoringSnapshot.Coordinate> coordinates) {
        return coordinates.stream()
                .map(c -> new Coordinate(c.parameterGuid(), c.value()))
                .toList();
    }

    private static KeyformEdit<List<Point2>> toEdit(WarpKeyformPositions edit) {
        return new KeyformEdit<>(
                coordinates(edit.coordinates()),
                edit.formGuid(),
                Optional.of(edit.controlPoints()),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static KeyformEdit<List<Point2>> toEdit(WarpKeyformValues edit) {
        return new KeyformEdit<>(
                coordinates(edit.coordinates()),
                edit.formGuid(),
                edit.controlPoints(),
                edit.opacity(),
                edit.multiplyColor(),
                edit.screenColor());
    }

    private static void validateControlPointCount(WarpAuthoringSnapshot before, List<Point2> points) {
        long expectedPointCount = ((long) before.rows() + 1) * ((long) before.columns() + 1);
        if (points.size() != expectedPointCount) {
            throw new IllegalArgumentException("wrong Warp control point count");
        }
    }

    private static WarpAuthoringSnapshot rebuildSnapshot(
            WarpAuthoringSnapshot expected,
            Map<String, List<Point2>> values,
            Map<String, Float> opacities,
            Map<String, Color> multiplyColors,
            Map<String, Color> screenColors) {
        return new WarpAuthoringSnapshot(
                expected.deformerId(),
                expected.sourceGuid(),
                expected.rows(),
                expected.columns(),
                expected.quadTransform(),
                expected.axes(),
                expected.cells(),
                expected.forms().stream()
                        .map(f -> new WarpAuthoringSnapshot.Form(
                                f.formGuid(),
                                values.getOrDefault(f.formGuid(), f.controlPoints()),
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

    private static void set(VerifiedMemberResolver resolver, Object form, List<Point2> points) {
        var values = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            values[2 * i] = points.get(i).x();
            values[2 * i + 1] = points.get(i).y();
        }
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver, sites -> sites.warpFormSetPositions().invoke(form, values));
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
                        .map(WarpAuthoringSnapshot.Form::formGuid)
                        .toList()
                        .equals(b.forms().stream()
                                .map(WarpAuthoringSnapshot.Form::formGuid)
                                .toList());
    }
}
