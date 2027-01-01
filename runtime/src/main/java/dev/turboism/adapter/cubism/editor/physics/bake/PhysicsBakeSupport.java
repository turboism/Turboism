package dev.turboism.adapter.cubism.editor.physics.bake;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Leaf value records, scalar extractors, input-mask helpers, and pre-bound Stage 3 commit
 * call-site lifecycle management for {@code NativePhysicsBakeBridge}.
 */
public final class PhysicsBakeSupport {

    /** Alias for attribute keyframe removal. */
    public static final String ALIAS_ATTR_REMOVE_VALUE_AUTO = "cubism.editor-model.attr.remove-value-auto";

    /** Alias for mutable sequence double-value write. */
    public static final String ALIAS_SEQ_SET_DOUBLE_AUTO = "cubism.editor-model.mutable-sequence.set-double-value-auto";

    /** Alias for mutable sequence curve-type read. */
    public static final String ALIAS_SEQ_CURVE_TYPE = "cubism.editor-model.mutable-sequence.curve-type";

    /** Alias for mutable sequence curve-type write. */
    public static final String ALIAS_SEQ_SET_CURVE_TYPE = "cubism.editor-model.mutable-sequence.set-curve-type";

    /** Alias for mutable sequence point lookup. */
    public static final String ALIAS_SEQ_POINT = "cubism.editor-model.mutable-sequence.point";

    /** Alias for Bezier point position read. */
    public static final String ALIAS_BEZIER_PT_POS = "cubism.editor-model.bezier-point.pos";

    /** Alias for Bezier point value read. */
    public static final String ALIAS_BEZIER_PT_VALUE = "cubism.editor-model.bezier-point.value";

    /** Alias for Bezier point previous control handle read. */
    public static final String ALIAS_BEZIER_PT_PREV = "cubism.editor-model.bezier-point.prev";

    /** Alias for Bezier point next control handle read. */
    public static final String ALIAS_BEZIER_PT_NEXT = "cubism.editor-model.bezier-point.next";

    /** Alias for Bezier control-point position read. */
    public static final String ALIAS_BEZIER_CTRL_POS = "cubism.editor-model.bezier-ctrl-point.pos";

    /** Alias for Bezier control-point value read. */
    public static final String ALIAS_BEZIER_CTRL_VALUE = "cubism.editor-model.bezier-ctrl-point.value";

    /** Alias for Bezier control-point corner flag read. */
    public static final String ALIAS_BEZIER_CTRL_CORNER = "cubism.editor-model.bezier-ctrl-point.corner";

    /** Alias for Bezier control-point position write. */
    public static final String ALIAS_BEZIER_CTRL_SET_POS = "cubism.editor-model.bezier-ctrl-point.set-pos";

    /** Alias for Bezier control-point value write. */
    public static final String ALIAS_BEZIER_CTRL_SET_VALUE = "cubism.editor-model.bezier-ctrl-point.set-value";

    /** Alias for Bezier control-point corner flag write. */
    public static final String ALIAS_BEZIER_CTRL_SET_CORNER = "cubism.editor-model.bezier-ctrl-point.set-corner";

    private PhysicsBakeSupport() {}

    /** Animation bake target binding. */
    public static final class TargetContext {
        /** Logical animation name. */
        public final String animationName;

        /** Native animation file content object. */
        public final Object fileContent;

        /** Native scene source object. */
        public final Object sceneSource;

        /** Native model track source object. */
        public final Object trackSource;

        /**
         * Creates a new target context.
         *
         * @param animationName logical animation name
         * @param fileContent native animation file content object
         * @param sceneSource native scene source object
         * @param trackSource native model track source object
         */
        public TargetContext(
                final String animationName,
                final Object fileContent,
                final Object sceneSource,
                final Object trackSource) {
            this.animationName = animationName;
            this.fileContent = fileContent;
            this.sceneSource = sceneSource;
            this.trackSource = trackSource;
        }
    }

    /** Paired native float attribute and mutable sequence. */
    public static final class FloatAttrBinding {
        /** Native float attribute object. */
        public final Object attr;

        /** Native mutable sequence object. */
        public final Object sequence;

        /**
         * Creates a new float attribute binding.
         *
         * @param attr native float attribute object
         * @param sequence native mutable sequence object
         */
        public FloatAttrBinding(final Object attr, final Object sequence) {
            this.attr = attr;
            this.sequence = sequence;
        }
    }

    /** Parameter lookup tables indexed by ID, native ID, GUID, and default value. */
    public static final class ParamIndex {
        /** Native parameter objects by SDK parameter ID. */
        public final Map<ParameterId, Object> byId;

        /** Native parameter ID objects by SDK parameter ID. */
        public final Map<ParameterId, Object> nativeIdById;

        /** SDK parameter IDs by native GUID string. */
        public final Map<String, ParameterId> byGuid;

        /** Parameter default float values by SDK parameter ID. */
        public final Map<ParameterId, Float> defaultsById;

        /**
         * Creates a new parameter index.
         *
         * @param byId native parameter objects by SDK parameter ID
         * @param nativeIdById native parameter ID objects by SDK parameter ID
         * @param byGuid SDK parameter IDs by native GUID string
         * @param defaultsById parameter default float values by SDK parameter ID
         */
        public ParamIndex(
                final Map<ParameterId, Object> byId,
                final Map<ParameterId, Object> nativeIdById,
                final Map<String, ParameterId> byGuid,
                final Map<ParameterId, Float> defaultsById) {
            this.byId = byId;
            this.nativeIdById = nativeIdById;
            this.byGuid = byGuid;
            this.defaultsById = defaultsById;
        }
    }

    /**
     * Captured playhead position for restoration in {@code finally}.
     *
     * @param sceneTime native scene time object
     * @param frame captured frame index
     */
    public record PlayheadSnapshot(Object sceneTime, int frame) {}

    /**
     * Native Bezier point preserved across a partial-range splice.
     *
     * @param frame frame index
     * @param sourcePoint native Bezier point object
     */
    public record SplicedBezierPoint(int frame, Object sourcePoint) {}

    /**
     * Pre-sampled input parameter series for background simulation.
     *
     * @param nativeParam native parameter object
     * @param constantValue constant value when {@code samples} is {@code null}
     * @param samples per-frame samples, or {@code null} when constant
     */
    public record PreSampledInput(Object nativeParam, float constantValue, float[] samples) {}

    /**
     * Sparse physics-baked samples aligned by parallel frame and value arrays.
     *
     * @param frames stepped scene frame indices
     * @param values physics output values corresponding to {@code frames}
     */
    public record BakedTrackSamples(int[] frames, double[] values) {
        /**
         * Validates non-null, equal-length frame and value arrays.
         *
         * @param frames stepped scene frame indices
         * @param values physics output values corresponding to {@code frames}
         */
        public BakedTrackSamples {
            Objects.requireNonNull(frames, "frames");
            Objects.requireNonNull(values, "values");
            if (frames.length != values.length) {
                throw new IllegalArgumentException(
                        "BakedTrackSamples frame/value length mismatch: " + frames.length + " vs " + values.length);
            }
        }
    }

    /**
     * Reads a physics output parameter value from {@code outputMap} keyed by native parameter ID,
     * falling back to {@code paramValueSite} only when absent.
     *
     * @param outputMap per-step physics output map
     * @param nativeParamId native parameter ID key, or {@code null}
     * @param nativeParam native parameter object fallback, or {@code null}
     * @param paramValueSite verified parameter value getter call site
     * @return sampled double output value
     */
    public static double readPhysicsOutputValue(
            final Map<Object, ?> outputMap,
            final Object nativeParamId,
            final Object nativeParam,
            final VerifiedMethodCallSite paramValueSite) {
        if (nativeParamId != null) {
            final Object mapped = outputMap.get(nativeParamId);
            if (mapped instanceof Number number) {
                return number.doubleValue();
            }
        }
        return nativeParam == null ? 0.0 : doubleValue(paramValueSite.invoke(nativeParam), "physics output value");
    }

    /**
     * Splices optimized Bezier points from {@code tempSequence} into {@code targetSequence} within
     * {@code [fromFrame, toFrame]}, preserving outward boundary handles when out-of-range neighbors exist.
     *
     * @param callSites pre-bound Stage 3 commit call sites
     * @param tempSequence temporary sequence holding optimized curve points
     * @param targetSequence destination sequence to splice into
     * @param optimizedPoints native Bezier points returned by {@code tempSequence}
     * @param fromFrame inclusive start frame of the baked range
     * @param toFrame inclusive end frame of the baked range
     * @param hasOutOfRangeBefore whether keyframes exist strictly before {@code fromFrame}
     * @param hasOutOfRangeAfter whether keyframes exist strictly after {@code toFrame}
     */
    public static void spliceOptimizedBezierPoints(
            final CommitCallSites callSites,
            final Object tempSequence,
            final Object targetSequence,
            final Object[] optimizedPoints,
            final int fromFrame,
            final int toFrame,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter) {
        final List<SplicedBezierPoint> splicedPoints = new ArrayList<>(optimizedPoints.length);
        int firstSplicedFrame = Integer.MAX_VALUE;
        int lastSplicedFrame = Integer.MIN_VALUE;
        for (final Object point : optimizedPoints) {
            if (point == null) {
                continue;
            }
            final int frame = intValue(callSites.bezierPtPos.invoke(point), "optimized keyframe frame");
            if (frame < fromFrame || frame > toFrame) {
                continue;
            }
            final double value = doubleValue(callSites.bezierPtValue.invoke(point), "optimized keyframe value");
            callSites.seqSetDoubleAuto.invoke(targetSequence, frame, value);
            if (frame < toFrame) {
                final Object curveType = callSites.seqCurveType.invoke(tempSequence, frame);
                if (curveType != null) {
                    callSites.seqSetCurveType.invoke(targetSequence, frame, curveType);
                }
            }
            firstSplicedFrame = Math.min(firstSplicedFrame, frame);
            lastSplicedFrame = Math.max(lastSplicedFrame, frame);
            splicedPoints.add(new SplicedBezierPoint(frame, point));
        }
        // Restore fitted Bezier handles in a second pass after all keys and curve types are inserted,
        // so auto-tangent recalculation does not clobber adjacent handles. At range boundaries with
        // out-of-range neighbors, copy only the inward-facing handle to preserve neighbor geometry.
        for (final SplicedBezierPoint spliced : splicedPoints) {
            final Object targetPoint = callSites.seqPoint.invoke(targetSequence, spliced.frame());
            if (targetPoint == null) {
                continue;
            }
            final boolean copyPrev = !(spliced.frame() == firstSplicedFrame && hasOutOfRangeBefore);
            final boolean copyNext = !(spliced.frame() == lastSplicedFrame && hasOutOfRangeAfter);
            if (copyPrev) {
                copyBezierHandle(
                        callSites,
                        callSites.bezierPtPrev.invoke(spliced.sourcePoint()),
                        callSites.bezierPtPrev.invoke(targetPoint));
            }
            if (copyNext) {
                copyBezierHandle(
                        callSites,
                        callSites.bezierPtNext.invoke(spliced.sourcePoint()),
                        callSites.bezierPtNext.invoke(targetPoint));
            }
        }
    }

    /**
     * Copies position, value, and corner flag between two native Bezier control handles.
     *
     * @param callSites pre-bound Stage 3 commit call sites
     * @param sourceCtrlPoint source control handle, or {@code null}
     * @param targetCtrlPoint target control handle, or {@code null}
     */
    public static void copyBezierHandle(
            final CommitCallSites callSites, final Object sourceCtrlPoint, final Object targetCtrlPoint) {
        if (sourceCtrlPoint == null || targetCtrlPoint == null) {
            return;
        }
        final float pos = floatValue(callSites.bezierCtrlPos.invoke(sourceCtrlPoint), "bezier handle pos");
        final double value = doubleValue(callSites.bezierCtrlValue.invoke(sourceCtrlPoint), "bezier handle value");
        final boolean corner = flag(callSites.bezierCtrlCorner.invoke(sourceCtrlPoint), "bezier handle corner");
        callSites.bezierCtrlSetPos.invoke(targetCtrlPoint, pos);
        callSites.bezierCtrlSetValue.invoke(targetCtrlPoint, value);
        callSites.bezierCtrlSetCorner.invoke(targetCtrlPoint, corner);
    }

    /**
     * Verifies that every stepped sample in {@code samples} was persisted to {@code sequence} within
     * {@code epsilon} and that persisted keyframe counts match {@code samples.frames().length}.
     *
     * @param sequenceDoubleValueSite verified mutable sequence double-value getter call site
     * @param sequence native mutable sequence object
     * @param samples sparse stepped physics samples
     * @param persistedFrames frame indices read back from the attribute
     * @param fromFrame inclusive start frame of the baked range
     * @param toFrame inclusive end frame of the baked range
     * @param preservedOutOfRangeFrames out-of-range frames expected to be preserved
     * @param epsilon maximum allowed numeric tolerance
     * @return verified sample count
     */
    public static int verifyEveryFrameSamples(
            final VerifiedMethodCallSite sequenceDoubleValueSite,
            final Object sequence,
            final BakedTrackSamples samples,
            final Set<Integer> persistedFrames,
            final int fromFrame,
            final int toFrame,
            final Set<Integer> preservedOutOfRangeFrames,
            final double epsilon) {
        final int[] frames = samples.frames();
        final double[] values = samples.values();
        for (int i = 0; i < frames.length; i++) {
            final int frame = frames[i];
            if (!persistedFrames.contains(frame)) {
                throw new IllegalStateException(
                        "Physics bake readback failed: missing persisted keyframe at frame " + frame + ".");
            }
            final double actual = doubleValue(sequenceDoubleValueSite.invoke(sequence, frame), "baked keyframe value");
            if (!Double.isFinite(actual) || Math.abs(actual - values[i]) > epsilon) {
                throw new IllegalStateException("Physics bake readback value mismatch at frame "
                        + frame
                        + ": expected "
                        + values[i]
                        + ", actual "
                        + actual);
            }
        }
        if (preservedOutOfRangeFrames.isEmpty() && persistedFrames.size() != frames.length) {
            throw new IllegalStateException("Physics bake readback frame count mismatch: expected "
                    + frames.length
                    + ", actual "
                    + persistedFrames.size());
        }
        if (!preservedOutOfRangeFrames.isEmpty()) {
            int inRangePersistedCount = 0;
            for (final int persistedFrame : persistedFrames) {
                if (persistedFrame >= fromFrame && persistedFrame <= toFrame) {
                    inRangePersistedCount++;
                }
            }
            if (inRangePersistedCount != frames.length) {
                throw new IllegalStateException("Physics bake readback in-range frame count mismatch: expected "
                        + frames.length
                        + ", actual "
                        + inRangePersistedCount);
            }
        }
        return frames.length;
    }

    /**
     * Extracts a required {@link String} value or throws {@link IllegalStateException}.
     *
     * @param raw raw value
     * @param label diagnostic label
     * @return string value
     */
    public static String text(final Object raw, final String label) {
        if (!(raw instanceof String value)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return value;
    }

    /**
     * Extracts a required {@code int} value or throws {@link IllegalStateException}.
     *
     * @param raw raw value
     * @param label diagnostic label
     * @return int value
     */
    public static int intValue(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return number.intValue();
    }

    /**
     * Extracts a required {@code float} value or throws {@link IllegalStateException}.
     *
     * @param raw raw value
     * @param label diagnostic label
     * @return float value
     */
    public static float floatValue(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return number.floatValue();
    }

    /**
     * Extracts a required {@code double} value or throws {@link IllegalStateException}.
     *
     * @param raw raw value
     * @param label diagnostic label
     * @return double value
     */
    public static double doubleValue(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return number.doubleValue();
    }

    /**
     * Extracts a required {@code boolean} value or throws {@link IllegalStateException}.
     *
     * @param raw raw value
     * @param label diagnostic label
     * @return boolean value
     */
    public static boolean flag(final Object raw, final String label) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return value;
    }

    /**
     * Returns {@code value} when finite and strictly positive, otherwise {@code fallback}.
     *
     * @param value candidate value
     * @param fallback fallback value
     * @return positive finite value
     */
    public static double positiveOrDefault(final double value, final double fallback) {
        return Double.isFinite(value) && value > 0.0 ? value : fallback;
    }

    /** Pre-bound Stage 3 call sites scoped to one Undo commit. */
    public static class CommitCallSites implements AutoCloseable {

        /** Mutable sequence double-value write site. */
        public final VerifiedMethodCallSite seqSetDoubleAuto;

        /** Attribute value removal site (partial range only). */
        public final VerifiedMethodCallSite attrRemoveValueAuto;

        /** Bezier point position read site. */
        public final VerifiedMethodCallSite bezierPtPos;

        /** Bezier point value read site. */
        public final VerifiedMethodCallSite bezierPtValue;

        /** Mutable sequence curve-type read site. */
        public final VerifiedMethodCallSite seqCurveType;

        /** Mutable sequence curve-type write site. */
        public final VerifiedMethodCallSite seqSetCurveType;

        /** Mutable sequence point lookup site. */
        public final VerifiedMethodCallSite seqPoint;

        /** Bezier point previous handle read site. */
        public final VerifiedMethodCallSite bezierPtPrev;

        /** Bezier point next handle read site. */
        public final VerifiedMethodCallSite bezierPtNext;

        /** Bezier control-point position read site. */
        public final VerifiedMethodCallSite bezierCtrlPos;

        /** Bezier control-point value read site. */
        public final VerifiedMethodCallSite bezierCtrlValue;

        /** Bezier control-point corner read site. */
        public final VerifiedMethodCallSite bezierCtrlCorner;

        /** Bezier control-point position write site. */
        public final VerifiedMethodCallSite bezierCtrlSetPos;

        /** Bezier control-point value write site. */
        public final VerifiedMethodCallSite bezierCtrlSetValue;

        /** Bezier control-point corner write site. */
        public final VerifiedMethodCallSite bezierCtrlSetCorner;

        private final List<VerifiedMethodCallSite> boundSites;

        /**
         * Creates a non-owning view over externally managed call sites.
         *
         * @param seqSetDoubleAuto sequence set-double site
         * @param attrRemoveValueAuto attribute remove site
         * @param bezierPtPos Bezier point position site
         * @param bezierPtValue Bezier point value site
         * @param seqCurveType sequence curve-type read site
         * @param seqSetCurveType sequence curve-type write site
         * @param seqPoint sequence point site
         * @param bezierPtPrev Bezier point prev site
         * @param bezierPtNext Bezier point next site
         * @param bezierCtrlPos Bezier control position read site
         * @param bezierCtrlValue Bezier control value read site
         * @param bezierCtrlCorner Bezier control corner read site
         * @param bezierCtrlSetPos Bezier control position write site
         * @param bezierCtrlSetValue Bezier control value write site
         * @param bezierCtrlSetCorner Bezier control corner write site
         */
        public CommitCallSites(
                final VerifiedMethodCallSite seqSetDoubleAuto,
                final VerifiedMethodCallSite attrRemoveValueAuto,
                final VerifiedMethodCallSite bezierPtPos,
                final VerifiedMethodCallSite bezierPtValue,
                final VerifiedMethodCallSite seqCurveType,
                final VerifiedMethodCallSite seqSetCurveType,
                final VerifiedMethodCallSite seqPoint,
                final VerifiedMethodCallSite bezierPtPrev,
                final VerifiedMethodCallSite bezierPtNext,
                final VerifiedMethodCallSite bezierCtrlPos,
                final VerifiedMethodCallSite bezierCtrlValue,
                final VerifiedMethodCallSite bezierCtrlCorner,
                final VerifiedMethodCallSite bezierCtrlSetPos,
                final VerifiedMethodCallSite bezierCtrlSetValue,
                final VerifiedMethodCallSite bezierCtrlSetCorner) {
            this.seqSetDoubleAuto = seqSetDoubleAuto;
            this.attrRemoveValueAuto = attrRemoveValueAuto;
            this.bezierPtPos = bezierPtPos;
            this.bezierPtValue = bezierPtValue;
            this.seqCurveType = seqCurveType;
            this.seqSetCurveType = seqSetCurveType;
            this.seqPoint = seqPoint;
            this.bezierPtPrev = bezierPtPrev;
            this.bezierPtNext = bezierPtNext;
            this.bezierCtrlPos = bezierCtrlPos;
            this.bezierCtrlValue = bezierCtrlValue;
            this.bezierCtrlCorner = bezierCtrlCorner;
            this.bezierCtrlSetPos = bezierCtrlSetPos;
            this.bezierCtrlSetValue = bezierCtrlSetValue;
            this.bezierCtrlSetCorner = bezierCtrlSetCorner;
            this.boundSites = List.of();
        }

        /**
         * Binds and tracks call sites from {@code binder}, closing any already-opened sites on failure.
         *
         * @param binder alias-to-call-site binder
         * @param partialRange whether committing a partial frame range
         * @param curveMode requested output curve mode
         */
        public CommitCallSites(
                final Function<String, VerifiedMethodCallSite> binder,
                final boolean partialRange,
                final PhysicsSettings.CurveMode curveMode) {
            final List<VerifiedMethodCallSite> opened = new ArrayList<>(15);
            try {
                this.seqSetDoubleAuto = bindAndTrack(binder, ALIAS_SEQ_SET_DOUBLE_AUTO, opened);
                if (partialRange) {
                    this.attrRemoveValueAuto = bindAndTrack(binder, ALIAS_ATTR_REMOVE_VALUE_AUTO, opened);
                } else {
                    this.attrRemoveValueAuto = null;
                }
                if (partialRange && curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
                    this.bezierPtPos = bindAndTrack(binder, ALIAS_BEZIER_PT_POS, opened);
                    this.bezierPtValue = bindAndTrack(binder, ALIAS_BEZIER_PT_VALUE, opened);
                    this.seqCurveType = bindAndTrack(binder, ALIAS_SEQ_CURVE_TYPE, opened);
                    this.seqSetCurveType = bindAndTrack(binder, ALIAS_SEQ_SET_CURVE_TYPE, opened);
                    this.seqPoint = bindAndTrack(binder, ALIAS_SEQ_POINT, opened);
                    this.bezierPtPrev = bindAndTrack(binder, ALIAS_BEZIER_PT_PREV, opened);
                    this.bezierPtNext = bindAndTrack(binder, ALIAS_BEZIER_PT_NEXT, opened);
                    this.bezierCtrlPos = bindAndTrack(binder, ALIAS_BEZIER_CTRL_POS, opened);
                    this.bezierCtrlValue = bindAndTrack(binder, ALIAS_BEZIER_CTRL_VALUE, opened);
                    this.bezierCtrlCorner = bindAndTrack(binder, ALIAS_BEZIER_CTRL_CORNER, opened);
                    this.bezierCtrlSetPos = bindAndTrack(binder, ALIAS_BEZIER_CTRL_SET_POS, opened);
                    this.bezierCtrlSetValue = bindAndTrack(binder, ALIAS_BEZIER_CTRL_SET_VALUE, opened);
                    this.bezierCtrlSetCorner = bindAndTrack(binder, ALIAS_BEZIER_CTRL_SET_CORNER, opened);
                } else {
                    this.bezierPtPos = null;
                    this.bezierPtValue = null;
                    this.seqCurveType = null;
                    this.seqSetCurveType = null;
                    this.seqPoint = null;
                    this.bezierPtPrev = null;
                    this.bezierPtNext = null;
                    this.bezierCtrlPos = null;
                    this.bezierCtrlValue = null;
                    this.bezierCtrlCorner = null;
                    this.bezierCtrlSetPos = null;
                    this.bezierCtrlSetValue = null;
                    this.bezierCtrlSetCorner = null;
                }
                this.boundSites = opened;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                closeAll(opened, failure);
                throw failure;
            }
        }

        private static VerifiedMethodCallSite bindAndTrack(
                final Function<String, VerifiedMethodCallSite> binder,
                final String alias,
                final List<VerifiedMethodCallSite> opened) {
            final VerifiedMethodCallSite site = binder.apply(alias);
            opened.add(site);
            return site;
        }

        private static void closeAll(final List<VerifiedMethodCallSite> sites, final Throwable primaryFailure) {
            Throwable failure = primaryFailure;
            for (int i = sites.size() - 1; i >= 0; i--) {
                final VerifiedMethodCallSite site = sites.get(i);
                if (site == null) {
                    continue;
                }
                try {
                    site.close();
                } catch (final Throwable closeFailure) {
                    FatalErrors.rethrowIfFatal(closeFailure);
                    if (failure == null) {
                        failure = closeFailure;
                    } else {
                        failure.addSuppressed(closeFailure);
                    }
                }
            }
            if (primaryFailure == null && failure != null) {
                if (failure instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IllegalStateException("Failed to close pre-bound physics bake call sites.", failure);
            }
        }

        @Override
        public void close() {
            closeAll(boundSites, null);
        }
    }
}
