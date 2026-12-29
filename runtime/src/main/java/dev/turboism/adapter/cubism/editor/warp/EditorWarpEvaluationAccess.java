package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.DeformerRef;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerEvaluationSupport.DeformerEvaluationMetadata;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Reads evaluated canvas-space Warp geometry and writes canvas-space control edits
 * through Cubism's native parent transforms.
 */
final class EditorWarpEvaluationAccess {

    private static final int POINT_OFFSET = 0;
    private static final int POINT_STRIDE = 2;
    private static final int MAX_BATCH_EDITS = 4096;
    private static final double MAX_CANVAS_ROUND_TRIP_RESIDUAL = 0.01;
    private static final float LOCAL_DELTA_EPSILON = 1.0E-6f;
    private static final String LABEL = "Set Warp canvas-space controls";
    private static final String BATCH_LABEL = "Set Warp ordinary canvas-space controls";

    private static final String DEFORMER_LABEL = "Warp";

    private static final String WARP_ROW = "cubism.editor-model.warp-source.row";
    private static final String WARP_COL = "cubism.editor-model.warp-source.col";
    private static final String WARP_QUAD = "cubism.editor-model.warp-source.quad-transform";
    private static final String WARP_KEYFORMS = "cubism.editor-model.warp-source.keyforms";
    private static final String WARP_POSITIONS = "cubism.editor-model.warp-form.positions";
    private static final String WARP_SET_POSITIONS = "cubism.editor-model.warp-form.set-positions";
    private static final String LOCAL_TO_CANVAS = "cubism.editor-model.deformer.transform-local-to-canvas";
    private static final String CANVAS_TO_LOCAL = "cubism.editor-model.deformer.transform-canvas-to-local";
    private static final String FORM_SET_UPDATED = "cubism.editor-model.form.set-updated";
    private static final String DEFORMER_SOURCE_SET_UPDATED_FLAG =
            "cubism.editor-model.deformer-source.set-updated-flag";
    private static final String TARGET_DEFORMER_SOURCE =
            "cubism.editor-model.parameter-controllable-source.target-deformer-source";
    private static final String LOCKED = "cubism.editor-model.parameter-controllable-source.locked";
    private static final String LOCKED_IN_HIERARCHY =
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy";
    private static final String MODEL_ALL_DEFORMERS = "cubism.editor-model.model.all-deformers";
    private static final String DEFORMER_SOURCE = "cubism.editor-model.deformer.source";
    private static final String KEYFORM_GRID = "cubism.editor-model.parameter-controllable.keyform-grid";
    private static final String KEYFORM_GRID_BINDINGS = "cubism.editor-model.keyform-grid.bindings";
    private static final String KEYFORM_BINDING_PARAM_GUID = "cubism.editor-model.keyform-binding.parameter-guid";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final Set<String> BATCH_CANVAS_ALIASES = Set.of(
            LOCAL_TO_CANVAS,
            CANVAS_TO_LOCAL,
            TARGET_DEFORMER_SOURCE,
            LOCKED,
            LOCKED_IN_HIERARCHY,
            MODEL_ALL_DEFORMERS,
            DEFORMER_SOURCE);

    private static final Set<String> READ_ALIASES = Set.of(
            EditorDeformerEvaluationSupport.CALCULATED_FORM,
            EditorDeformerEvaluationSupport.INTERPOLATED_FORM,
            EditorDeformerEvaluationSupport.CURRENT_KEYFORM,
            EditorDeformerEvaluationSupport.DEFAULT_KEYFORM,
            WARP_ROW,
            WARP_COL,
            WARP_QUAD,
            WARP_KEYFORMS,
            WARP_POSITIONS);

    private static final Set<String> WRITE_ALIASES = Set.of(
            EditorDeformerEvaluationSupport.CALCULATED_FORM,
            EditorDeformerEvaluationSupport.INTERPOLATED_FORM,
            EditorDeformerEvaluationSupport.CURRENT_KEYFORM,
            EditorDeformerEvaluationSupport.DEFAULT_KEYFORM,
            WARP_ROW,
            WARP_COL,
            WARP_QUAD,
            WARP_KEYFORMS,
            WARP_POSITIONS,
            WARP_SET_POSITIONS,
            LOCAL_TO_CANVAS,
            CANVAS_TO_LOCAL,
            FORM_SET_UPDATED,
            DEFORMER_SOURCE_SET_UPDATED_FLAG,
            TARGET_DEFORMER_SOURCE,
            LOCKED,
            LOCKED_IN_HIERARCHY,
            MODEL_ALL_DEFORMERS,
            DEFORMER_SOURCE);

    @FunctionalInterface
    interface Writer {
        void write(
                String label,
                Runnable mutation,
                BooleanSupplier applied,
                Runnable compensation,
                BooleanSupplier restored);
    }

    private static final EditorCallSiteScope<GeneratedEditorWarpEvaluationCallSites> CALL_SITES_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedEditorWarpEvaluationCallSites::bind,
                    GeneratedEditorWarpEvaluationCallSites::isClosed,
                    GeneratedEditorWarpEvaluationCallSites::close);

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorWarpEvaluationCallSites preboundCallSites;

    EditorWarpEvaluationAccess(final VerifiedMemberResolver resolver) {
        this(resolver, null);
    }

    EditorWarpEvaluationAccess(
            final VerifiedMemberResolver resolver, final GeneratedEditorWarpEvaluationCallSites preboundCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.preboundCallSites = preboundCallSites;
    }

    WarpEvaluationSnapshot read(
            final DeformerId id, final Object source, final Object instance, final Object modelSource) {
        EditorDeformerEvaluationSupport.requireEditorThread(DEFORMER_LABEL);
        EditorDeformerEvaluationSupport.requireReadAuthorized(resolver, READ_ALIASES, DEFORMER_LABEL);
        final int rows = EditorAuthoringCoercions.requireInt(
                resolver.invoke(WARP_ROW, source), () -> new IllegalStateException("Warp row count is not an integer"));
        final int columns = EditorAuthoringCoercions.requireInt(
                resolver.invoke(WARP_COL, source),
                () -> new IllegalStateException("Warp column count is not an integer"));
        final boolean quad = EditorAuthoringCoercions.requireBoolean(
                resolver.invoke(WARP_QUAD, source), () -> new IllegalStateException("Warp quad flag is not a boolean"));
        final long count = ((long) rows + 1L) * ((long) columns + 1L);
        if (rows < 1 || columns < 1 || count > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES) {
            throw new IllegalArgumentException("Warp control count exceeds sample budget");
        }

        final Object calculated = resolver.invoke(EditorDeformerEvaluationSupport.CALCULATED_FORM, instance);
        final Object interpolated = resolver.invoke(EditorDeformerEvaluationSupport.INTERPOLATED_FORM, instance);
        if (calculated == null || interpolated == null) {
            throw new UnsupportedOperationException("Calculated or interpolated Warp form is unavailable");
        }
        final List<Point2> canvasPoints = points(resolver.invoke(WARP_POSITIONS, calculated), count, "canvas");
        final List<Point2> localPoints = points(resolver.invoke(WARP_POSITIONS, interpolated), count, "local");

        final DeformerEvaluationMetadata metadata = EditorDeformerEvaluationSupport.readMetadata(
                resolver,
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                WARP_KEYFORMS,
                id,
                source,
                instance,
                modelSource);

        return new WarpEvaluationSnapshot(
                id,
                metadata.sourceGuid(),
                rows,
                columns,
                quad,
                canvasPoints,
                localPoints,
                metadata.currentKeyformGuid(),
                metadata.currentKeyformStored(),
                metadata.currentKeyformIsDefault(),
                metadata.defaultKeyformLocked(),
                metadata.hasMorphTargets());
    }

    void writeCanvasPositions(
            final DeformerId id,
            final Supplier<DeformerRef> currentRef,
            final Object modelSource,
            final Object model,
            final WarpEvaluationSnapshot expected,
            final List<Point2> canvasControlPoints,
            final Runnable requireTransaction,
            final Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final List<Point2> targetCanvasList = List.copyOf(Objects.requireNonNull(canvasControlPoints, "points"));
        final long expectedCount = ((long) expected.rows() + 1L) * ((long) expected.columns() + 1L);
        if (targetCanvasList.size() != expectedCount) {
            throw new IllegalArgumentException("Canvas control point count does not match Warp grid dimensions");
        }
        final float[] targetCanvas = flattenFinite(targetCanvasList);

        EditorHostThread.dispatch(LABEL, () -> {
            requireWriteAuthorized();
            requireTransaction.run();
            final DeformerRef ref = currentRef.get();
            final Object source = ref.source();
            final Object instance = ref.instance();

            final WarpEvaluationSnapshot live = read(id, source, instance, modelSource);
            if (!live.equals(expected)) {
                throw stale("Evaluated Warp state changed before write");
            }
            if (isLocked(source)) {
                throw new IllegalStateException("Target Warp deformer is locked");
            }
            final Object currentForm = resolver.invoke(EditorDeformerEvaluationSupport.CURRENT_KEYFORM, instance);
            final List<?> storedForms = EditorAuthoringCoercions.copyList(
                    resolver.invoke(WARP_KEYFORMS, source), () -> new IllegalStateException("Expected native list"));
            if (currentForm == null || storedForms.stream().noneMatch(stored -> stored == currentForm)) {
                throw new IllegalStateException("Current Warp form is not a stored keyform");
            }
            final Object defaultForm = resolver.invoke(EditorDeformerEvaluationSupport.DEFAULT_KEYFORM, source);
            if (currentForm == defaultForm
                    && EditorDeformerEvaluationSupport.readDefaultKeyformLockedFailClosed(resolver, modelSource)) {
                throw new IllegalStateException("Default keyform is locked");
            }

            final Object parentSource = resolver.invoke(TARGET_DEFORMER_SOURCE, source);
            final float[] targetLocal;
            if (parentSource == null) {
                targetLocal = targetCanvas.clone();
            } else {
                final Object parentInstance = findDeformerInstance(model, parentSource);
                targetLocal = inverseAndVerify(parentInstance, targetCanvas);
            }

            final float[] originalStored = floats(resolver.invoke(WARP_POSITIONS, currentForm), expectedCount);
            final Object interpolatedForm =
                    resolver.invoke(EditorDeformerEvaluationSupport.INTERPOLATED_FORM, instance);
            if (interpolatedForm == null) {
                throw new IllegalStateException("Interpolated Warp form is unavailable");
            }
            final float[] interpolatedLocal = floats(resolver.invoke(WARP_POSITIONS, interpolatedForm), expectedCount);
            final float[] updatedStored = computeTargetStored(originalStored, interpolatedLocal, targetLocal);
            if (Arrays.equals(originalStored, updatedStored)) {
                return null;
            }

            final Runnable identityCheck = () -> {
                final DeformerRef now = currentRef.get();
                if (now.source() != source || now.instance() != instance) {
                    throw stale("Warp source or instance identity changed during write");
                }
                if (resolver.invoke(EditorDeformerEvaluationSupport.CURRENT_KEYFORM, instance) != currentForm) {
                    throw stale("Current Warp keyform changed during write");
                }
            };

            writer.write(
                    LABEL,
                    () -> {
                        identityCheck.run();
                        applyStoredPositions(source, currentForm, updatedStored);
                    },
                    () -> {
                        identityCheck.run();
                        return Arrays.equals(
                                floats(resolver.invoke(WARP_POSITIONS, currentForm), expectedCount), updatedStored);
                    },
                    () -> {
                        identityCheck.run();
                        applyStoredPositions(source, currentForm, originalStored);
                    },
                    () -> {
                        identityCheck.run();
                        return Arrays.equals(
                                floats(resolver.invoke(WARP_POSITIONS, currentForm), expectedCount), originalStored);
                    });
            return null;
        });
    }

    void writeOrdinaryCanvasPositions(
            final DeformerId id,
            final Supplier<DeformerRef> currentRef,
            final Object modelSource,
            final Object model,
            final WarpAuthoringSnapshot expected,
            final List<WarpKeyformPositions> edits,
            final Runnable requireTransaction,
            final EditorWarpKeyformAccess.Writer writer) {
        Objects.requireNonNull(expected, "expected");
        final List<WarpKeyformPositions> input = List.copyOf(Objects.requireNonNull(edits, "edits"));
        if (input.size() > MAX_BATCH_EDITS
                || input.stream().mapToLong(e -> e.controlPoints().size()).sum()
                        > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES) {
            throw new IllegalArgumentException("Warp batch target/control budget exceeded");
        }
        final long expectedCount = ((long) expected.rows() + 1L) * ((long) expected.columns() + 1L);
        final List<float[]> flattenedInputs = new ArrayList<>(input.size());
        for (final WarpKeyformPositions edit : input) {
            Objects.requireNonNull(edit, "edit");
            if (edit.controlPoints().size() != expectedCount) {
                throw new IllegalArgumentException("Canvas control point count does not match Warp grid dimensions");
            }
            flattenedInputs.add(flattenFinite(edit.controlPoints()));
        }

        EditorHostThread.dispatch(BATCH_LABEL, () -> {
            requireBatchCanvasWriteAuthorized();
            requireTransaction.run();
            final DeformerRef ref = currentRef.get();
            final Object source = ref.source();
            if (isLocked(source)) {
                throw new IllegalStateException("Target Warp deformer is locked");
            }
            final WarpAuthoringSnapshot live = new EditorWarpAuthoringReadAccess(resolver).read(id, source);
            if (!live.equals(expected)) {
                throw stale("stored Warp source/form/layout changed");
            }
            if (input.isEmpty()) {
                return null;
            }

            final List<WarpKeyformPositions> localEdits =
                    resolveLocalEdits(source, model, expected, input, flattenedInputs, expectedCount);

            EditorWarpKeyformAccess.writeBatch(
                    resolver,
                    id,
                    () -> currentRef.get().source(),
                    modelSource,
                    expected,
                    localEdits,
                    requireTransaction,
                    writer);
            return null;
        });
    }

    private List<WarpKeyformPositions> resolveLocalEdits(
            final Object source,
            final Object model,
            final WarpAuthoringSnapshot expected,
            final List<WarpKeyformPositions> input,
            final List<float[]> flattenedInputs,
            final long expectedCount) {
        if (preboundCallSites != null && !preboundCallSites.isClosed()) {
            return resolveLocalEditsWithSites(
                    preboundCallSites, source, model, expected, input, flattenedInputs, expectedCount);
        }
        return CALL_SITES_SCOPE.withHandles(
                resolver,
                sites -> resolveLocalEditsWithSites(
                        sites, source, model, expected, input, flattenedInputs, expectedCount));
    }

    private List<WarpKeyformPositions> resolveLocalEditsWithSites(
            final GeneratedEditorWarpEvaluationCallSites sites,
            final Object source,
            final Object model,
            final WarpAuthoringSnapshot expected,
            final List<WarpKeyformPositions> input,
            final List<float[]> flattenedInputs,
            final long expectedCount) {
        final VerifiedMethodCallSite targetDeformerSource = sites.targetDeformerSource();
        final Object parentSource = targetDeformerSource.invoke(source);
        if (parentSource == null) {
            return input;
        }
        final List<String> sharedAxes =
                findSharedAncestorParameterAxes(sites, targetDeformerSource, parentSource, expected);
        if (!sharedAxes.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot batch-write canvas-space keyforms when an ancestor deformer shares bound parameter axes with this WarpDeformer: "
                            + String.join(", ", sharedAxes)
                            + ". Evaluate and write each keyform at its parameter pose instead.");
        }
        final Object parentInstance = findDeformerInstance(model, parentSource);
        final List<WarpKeyformPositions> transformed = new ArrayList<>(input.size());
        for (int i = 0; i < input.size(); i++) {
            final WarpKeyformPositions edit = input.get(i);
            final float[] local = inverseAndVerify(parentInstance, flattenedInputs.get(i));
            final List<Point2> localPoints = points(local, expectedCount, "local");
            transformed.add(new WarpKeyformPositions(edit.coordinates(), edit.formGuid(), localPoints));
        }
        return List.copyOf(transformed);
    }

    private List<String> findSharedAncestorParameterAxes(
            final GeneratedEditorWarpEvaluationCallSites sites,
            final VerifiedMethodCallSite targetDeformerSource,
            final Object firstParentSource,
            final WarpAuthoringSnapshot expected) {
        if (expected.axes().isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite keyformGrid = sites.keyformGrid();
        final VerifiedMethodCallSite keyformGridBindings = sites.keyformGridBindings();
        final VerifiedMethodCallSite keyformBindingParamGuid = sites.keyformBindingParamGuid();
        final VerifiedMethodCallSite guidValue = sites.guidValue();
        final Map<String, String> axisIdByGuid = new LinkedHashMap<>();
        for (final WarpAuthoringSnapshot.Axis axis : expected.axes()) {
            axisIdByGuid.put(axis.parameterGuid(), axis.parameterId().value());
        }
        final Set<String> sharedAxisIds = new LinkedHashSet<>();
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Object cursor = firstParentSource;
        while (cursor != null && visited.add(cursor)) {
            final Object grid = keyformGrid.invoke(cursor);
            if (grid != null) {
                final List<?> bindings = EditorAuthoringCoercions.copyList(
                        keyformGridBindings.invoke(grid), () -> new IllegalStateException("Expected native list"));
                for (final Object binding : bindings) {
                    final Object rawGuid = keyformBindingParamGuid.invoke(binding);
                    final Object guidText = rawGuid == null ? null : guidValue.invoke(rawGuid);
                    if (guidText instanceof String text && axisIdByGuid.containsKey(text)) {
                        sharedAxisIds.add(axisIdByGuid.get(text));
                    }
                }
            }
            cursor = targetDeformerSource.invoke(cursor);
        }
        return List.copyOf(sharedAxisIds);
    }

    private void requireBatchCanvasWriteAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                        BATCH_CANVAS_ALIASES)
                || !resolver.authorizesFeature(
                        EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_ALIASES)) {
            throw new UnsupportedOperationException("Verified batch canvas-space Warp writes are unavailable");
        }
    }

    private void applyStoredPositions(final Object source, final Object form, final float[] positions) {
        resolver.invoke(WARP_SET_POSITIONS, form, positions.clone());
        resolver.invoke(FORM_SET_UPDATED, form);
        resolver.invoke(DEFORMER_SOURCE_SET_UPDATED_FLAG, source);
    }

    private float[] inverseAndVerify(final Object parentInstance, final float[] targetCanvas) {
        final float[] local = new float[targetCanvas.length];
        resolver.invoke(
                CANVAS_TO_LOCAL,
                parentInstance,
                targetCanvas.clone(),
                local,
                targetCanvas.length / POINT_STRIDE,
                POINT_OFFSET,
                POINT_STRIDE);
        for (float value : local) {
            if (!Float.isFinite(value)) {
                throw new IllegalStateException("Parent canvas-to-local transform produced non-finite coordinates");
            }
        }
        final float[] roundTrip = new float[local.length];
        resolver.invoke(
                LOCAL_TO_CANVAS,
                parentInstance,
                local.clone(),
                roundTrip,
                local.length / POINT_STRIDE,
                POINT_OFFSET,
                POINT_STRIDE);
        for (int i = POINT_OFFSET; i < targetCanvas.length; i += POINT_STRIDE) {
            final double residual = Math.hypot(roundTrip[i] - targetCanvas[i], roundTrip[i + 1] - targetCanvas[i + 1]);
            if (!Double.isFinite(residual) || residual > MAX_CANVAS_ROUND_TRIP_RESIDUAL) {
                throw new IllegalStateException(
                        "Parent canvas-to-local inverse exceeded round-trip tolerance: residual=" + residual);
            }
        }
        return local;
    }

    private Object findDeformerInstance(final Object model, final Object parentSource) {
        for (Object candidate : EditorAuthoringCoercions.copyList(
                resolver.invoke(MODEL_ALL_DEFORMERS, model), () -> new IllegalStateException("Expected native list"))) {
            if (resolver.invoke(DEFORMER_SOURCE, candidate) == parentSource) {
                return candidate;
            }
        }
        throw stale("Parent deformer instance is missing from active model");
    }

    private static float[] computeTargetStored(
            final float[] originalStored, final float[] interpolatedLocal, final float[] targetLocal) {
        if (nearlyEqual(originalStored, interpolatedLocal)) {
            return targetLocal.clone();
        }
        final float[] updated = new float[originalStored.length];
        for (int i = 0; i < originalStored.length; i++) {
            final float value = originalStored[i] + (targetLocal[i] - interpolatedLocal[i]);
            if (!Float.isFinite(value)) {
                throw new IllegalStateException("Computed stored Warp coordinate is non-finite");
            }
            updated[i] = value;
        }
        return updated;
    }

    private static boolean nearlyEqual(final float[] left, final float[] right) {
        if (left.length != right.length) {
            return false;
        }
        for (int i = 0; i < left.length; i++) {
            if (Math.abs(left[i] - right[i]) > LOCAL_DELTA_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private boolean isLocked(final Object source) {
        return EditorAuthoringCoercions.requireBoolean(
                        resolver.invoke(LOCKED, source),
                        () -> new IllegalStateException("Warp locked flag is not a boolean"))
                || EditorAuthoringCoercions.requireBoolean(
                        resolver.invoke(LOCKED_IN_HIERARCHY, source),
                        () -> new IllegalStateException("Warp hierarchy locked flag is not a boolean"));
    }

    private void requireWriteAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                        WRITE_ALIASES)
                || !resolver.authorizesFeature(
                        EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_ALIASES)) {
            throw new UnsupportedOperationException("Verified canvas-space Warp writes are unavailable");
        }
    }

    private static float[] flattenFinite(final List<Point2> points) {
        final float[] result = new float[points.size() * POINT_STRIDE];
        for (int i = 0; i < points.size(); i++) {
            final Point2 point = Objects.requireNonNull(points.get(i), "point");
            if (!Float.isFinite(point.x()) || !Float.isFinite(point.y())) {
                throw new IllegalArgumentException("Canvas control point coordinates must be finite");
            }
            result[i * POINT_STRIDE] = point.x();
            result[i * POINT_STRIDE + 1] = point.y();
        }
        return result;
    }

    private static List<Point2> points(final Object raw, final long expectedCount, final String label) {
        final float[] array = floats(raw, expectedCount);
        final var result = new ArrayList<Point2>((int) expectedCount);
        for (int i = 0; i < array.length; i += POINT_STRIDE) {
            if (!Float.isFinite(array[i]) || !Float.isFinite(array[i + 1])) {
                throw new IllegalStateException("Non-finite Warp " + label + " control coordinate");
            }
            result.add(new Point2(array[i], array[i + 1]));
        }
        return List.copyOf(result);
    }

    private static float[] floats(final Object raw, final long expectedCount) {
        if (!(raw instanceof float[] array) || array.length != expectedCount * POINT_STRIDE) {
            throw new IllegalStateException("Warp control point buffer size does not match grid");
        }
        return array.clone();
    }

    private static IllegalStateException stale(final String message) {
        return new IllegalStateException(message);
    }
}
