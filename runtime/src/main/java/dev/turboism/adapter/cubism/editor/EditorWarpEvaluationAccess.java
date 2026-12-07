package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.EditorObjectReadCore.DeformerRef;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Reads evaluated canvas-space Warp geometry and writes canvas-space control edits
 * through Cubism's native parent transforms.
 */
final class EditorWarpEvaluationAccess {

    private static final int POINT_OFFSET = 0;
    private static final int POINT_STRIDE = 2;
    private static final double MAX_CANVAS_ROUND_TRIP_RESIDUAL = 0.01;
    private static final float LOCAL_DELTA_EPSILON = 1.0E-6f;
    private static final String LABEL = "Set Warp canvas-space controls";

    private static final String CALCULATED_FORM = "cubism.editor-model.parameter-controllable.calculated-form";
    private static final String INTERPOLATED_FORM = "cubism.editor-model.parameter-controllable.interpolated-form";
    private static final String CURRENT_KEYFORM = "cubism.editor-model.deformer.current-keyform";
    private static final String DEFAULT_KEYFORM = "cubism.editor-model.parameter-controllable-source.default-key-form";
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
    private static final String DEFORMER_SOURCE_GUID = "cubism.editor-model.deformer-source.guid";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String FORM_GUID = "cubism.editor-history.semantic.form.guid";
    private static final String FORM_GUID_VALUE = "cubism.editor-model.form-guid.value";
    private static final String MORPH_TARGET_SET = "cubism.editor-model.parameter-controllable.morph-target-set";
    private static final String MORPH_TARGETS = "cubism.editor-model.morph-target-set.morph-targets";
    private static final String DEFAULT_KEYFORM_LOCKED = "cubism.editor-model.model-source.default-keyform-locked";

    private static final Set<String> READ_ALIASES = Set.of(
            CALCULATED_FORM,
            INTERPOLATED_FORM,
            CURRENT_KEYFORM,
            DEFAULT_KEYFORM,
            WARP_ROW,
            WARP_COL,
            WARP_QUAD,
            WARP_KEYFORMS,
            WARP_POSITIONS);

    private static final Set<String> WRITE_ALIASES = Set.of(
            CALCULATED_FORM,
            INTERPOLATED_FORM,
            CURRENT_KEYFORM,
            DEFAULT_KEYFORM,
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

    private static final Set<String> SOURCE_GUID_ALIASES = Set.of(DEFORMER_SOURCE_GUID, GUID_VALUE);
    private static final Set<String> FORM_GUID_ALIASES = Set.of(FORM_GUID, FORM_GUID_VALUE);
    private static final Set<String> MORPH_ALIASES = Set.of(MORPH_TARGET_SET, MORPH_TARGETS);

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

    EditorWarpEvaluationAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    WarpEvaluationSnapshot read(
            final DeformerId id, final Object source, final Object instance, final Object modelSource) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Evaluated Warp reads require the Editor thread");
        }
        requireReadAuthorized();
        final int rows = integer(resolver.invoke(WARP_ROW, source), "Warp row count");
        final int columns = integer(resolver.invoke(WARP_COL, source), "Warp column count");
        final boolean quad = flag(resolver.invoke(WARP_QUAD, source), "Warp quad flag");
        final long count = ((long) rows + 1L) * ((long) columns + 1L);
        if (rows < 1 || columns < 1 || count > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES) {
            throw new IllegalArgumentException("Warp control count exceeds sample budget");
        }

        final Object calculated = resolver.invoke(CALCULATED_FORM, instance);
        final Object interpolated = resolver.invoke(INTERPOLATED_FORM, instance);
        if (calculated == null || interpolated == null) {
            throw new UnsupportedOperationException("Calculated or interpolated Warp form is unavailable");
        }
        final List<Point2> canvasPoints = points(resolver.invoke(WARP_POSITIONS, calculated), count, "canvas");
        final List<Point2> localPoints = points(resolver.invoke(WARP_POSITIONS, interpolated), count, "local");

        final Object currentForm = resolver.invoke(CURRENT_KEYFORM, instance);
        final Object defaultForm = resolver.invoke(DEFAULT_KEYFORM, source);
        final List<?> storedForms = list(resolver.invoke(WARP_KEYFORMS, source));
        final boolean currentStored =
                currentForm != null && storedForms.stream().anyMatch(stored -> stored == currentForm);
        final boolean currentIsDefault = currentForm != null && currentForm == defaultForm;
        final Optional<String> currentGuid = currentStored ? readFormGuid(currentForm) : Optional.empty();
        final String sourceGuid = readSourceGuid(source, id);
        final boolean defaultLocked = readDefaultKeyformLocked(modelSource);
        final boolean hasMorphs = readHasMorphTargets(source);

        return new WarpEvaluationSnapshot(
                id,
                sourceGuid,
                rows,
                columns,
                quad,
                canvasPoints,
                localPoints,
                currentGuid,
                currentStored,
                currentIsDefault,
                defaultLocked,
                hasMorphs);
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
            final Object currentForm = resolver.invoke(CURRENT_KEYFORM, instance);
            final List<?> storedForms = list(resolver.invoke(WARP_KEYFORMS, source));
            if (currentForm == null || storedForms.stream().noneMatch(stored -> stored == currentForm)) {
                throw new IllegalStateException("Current Warp form is not a stored keyform");
            }
            final Object defaultForm = resolver.invoke(DEFAULT_KEYFORM, source);
            if (currentForm == defaultForm && readDefaultKeyformLockedFailClosed(modelSource)) {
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
            final Object interpolatedForm = resolver.invoke(INTERPOLATED_FORM, instance);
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
                if (resolver.invoke(CURRENT_KEYFORM, instance) != currentForm) {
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
        for (Object candidate : list(resolver.invoke(MODEL_ALL_DEFORMERS, model))) {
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
        return flag(resolver.invoke(LOCKED, source), "Warp locked flag")
                || flag(resolver.invoke(LOCKED_IN_HIERARCHY, source), "Warp hierarchy locked flag");
    }

    private String readSourceGuid(final Object source, final DeformerId fallbackId) {
        if (!resolver.authorizesFeature(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.objects.read",
                SOURCE_GUID_ALIASES)) {
            return fallbackId.value();
        }
        final Object guid = resolver.invoke(DEFORMER_SOURCE_GUID, source);
        final Object value = guid == null ? null : resolver.invoke(GUID_VALUE, guid);
        return (value instanceof String text && !text.isBlank()) ? text : fallbackId.value();
    }

    private Optional<String> readFormGuid(final Object form) {
        if (!resolver.authorizesFeature(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-history.semantic-read",
                FORM_GUID_ALIASES)) {
            return Optional.empty();
        }
        final Object guid = resolver.invoke(FORM_GUID, form);
        final Object value = guid == null ? null : resolver.invoke(FORM_GUID_VALUE, guid);
        return (value instanceof String text && !text.isBlank()) ? Optional.of(text) : Optional.empty();
    }

    private boolean readHasMorphTargets(final Object source) {
        if (!resolver.authorizesFeature(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.morph-target.read",
                MORPH_ALIASES)) {
            return false;
        }
        final Object morphSet = resolver.invoke(MORPH_TARGET_SET, source);
        return morphSet != null
                && !list(resolver.invoke(MORPH_TARGETS, morphSet)).isEmpty();
    }

    private boolean readDefaultKeyformLocked(final Object modelSource) {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                Set.of(DEFAULT_KEYFORM_LOCKED))) {
            return false;
        }
        return flag(resolver.invoke(DEFAULT_KEYFORM_LOCKED, modelSource), "Default keyform locked flag");
    }

    private boolean readDefaultKeyformLockedFailClosed(final Object modelSource) {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                Set.of(DEFAULT_KEYFORM_LOCKED))) {
            return true;
        }
        return flag(resolver.invoke(DEFAULT_KEYFORM_LOCKED, modelSource), "Default keyform locked flag");
    }

    private void requireReadAuthorized() {
        final boolean admitted = EditorReviewedGeneration.admits(resolver);
        final boolean authorized = resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                READ_ALIASES);
        if (!admitted || !authorized) {
            final List<String> missing = READ_ALIASES.stream()
                    .filter(alias -> !resolver.authorizesFeature(
                            EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                            EditorObjectReadSelectorContract.CAPABILITY_ID,
                            Set.of(alias)))
                    .sorted()
                    .toList();
            throw new UnsupportedOperationException("Verified evaluated Warp reads are unavailable (admitted="
                    + admitted
                    + ", compat="
                    + resolver.isCompatibilityBinding()
                    + ", version="
                    + resolver.cubismVersion()
                    + ", missing="
                    + missing
                    + ")");
        }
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

    private static int integer(final Object raw, final String label) {
        if (raw instanceof Integer value) {
            return value;
        }
        throw new IllegalStateException(label + " is not an integer");
    }

    private static boolean flag(final Object raw, final String label) {
        if (raw instanceof Boolean value) {
            return value;
        }
        throw new IllegalStateException(label + " is not a boolean");
    }

    private static List<?> list(final Object raw) {
        if (raw instanceof List<?> items) {
            return List.copyOf(items);
        }
        throw new IllegalStateException("Expected native list");
    }

    private static IllegalStateException stale(final String message) {
        return new IllegalStateException(message);
    }
}
