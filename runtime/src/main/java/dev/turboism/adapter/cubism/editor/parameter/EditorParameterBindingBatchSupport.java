package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.object.ExtendedInterpolationSync;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Stateless validation, numeric, and refresh-scope helpers shared by parameter-binding batch operations. */
final class EditorParameterBindingBatchSupport {

    static final float EPSILON = 0.000001F;

    private EditorParameterBindingBatchSupport() {}

    static boolean sameSortedKeys(final List<Float> actual, final List<Float> expected) {
        if (actual.size() != expected.size()) {
            return false;
        }
        final ArrayList<Float> left = new ArrayList<>(actual);
        final ArrayList<Float> right = new ArrayList<>(expected);
        left.sort(Float::compare);
        right.sort(Float::compare);
        for (int index = 0; index < left.size(); index++) {
            if (Math.abs(left.get(index) - right.get(index)) > 0.0001F) {
                return false;
            }
        }
        return true;
    }

    static List<Float> keyValues(final Object value) {
        if (!(value instanceof List<?> keys)) {
            throw new IllegalStateException("Editor keyform values are not a list.");
        }
        final ArrayList<Float> result = new ArrayList<>(keys.size());
        for (Object key : keys) {
            if (!(key instanceof Number number)) {
                throw new IllegalStateException("Editor keyform values are not numeric.");
            }
            final float valueAsFloat = number.floatValue();
            if (!Float.isFinite(valueAsFloat)) {
                throw new IllegalStateException("Editor keyform values must be finite.");
            }
            result.add(valueAsFloat == 0.0F ? 0.0F : valueAsFloat);
        }
        return List.copyOf(result);
    }

    static void requireDistinct(final List<Float> values) {
        for (int index = 0; index < values.size(); index++) {
            for (int other = 0; other < index; other++) {
                if (near(values.get(index), values.get(other))) {
                    throw new IllegalStateException("Mapped binding points would collide.");
                }
            }
        }
    }

    static float clamp(final float value, final float minimum, final float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    static float number(final Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Editor parameter range is not numeric.");
        }
        return number.floatValue();
    }

    static boolean near(final float left, final float right) {
        return Math.abs(left - right) <= EPSILON;
    }

    static List<ParameterBindingTarget> targets(final List<ParameterBindingTarget> targets) {
        final List<ParameterBindingTarget> copy = List.copyOf(Objects.requireNonNull(targets, "targets"));
        if (copy.isEmpty()) throw new IllegalArgumentException("targets must not be empty");
        if (copy.stream().distinct().count() != copy.size()) {
            throw new IllegalArgumentException("targets must not contain duplicates");
        }
        return copy;
    }

    static boolean isPartPaletteTarget(final ParameterBindingTarget target) {
        return target.type() == ParameterBindingTargetType.ART_MESH
                || target.type() == ParameterBindingTargetType.ART_PATH
                || target.type() == ParameterBindingTargetType.GLUE
                || target.type() == ParameterBindingTargetType.PART
                || target.type() == ParameterBindingTargetType.ALIAS;
    }

    static Set<EditorRefreshRequirement> batchRequirements(final List<ParameterBindingTarget> targets) {
        final EnumSet<EditorRefreshRequirement> requirements = EnumSet.of(
                EditorRefreshRequirement.MODEL_INSTANCES,
                EditorRefreshRequirement.PARAMETER_PALETTE,
                EditorRefreshRequirement.CANVAS,
                EditorRefreshRequirement.MARK_DIRTY);
        for (ParameterBindingTarget target : targets) {
            requirements.add(
                    isPartPaletteTarget(target)
                            ? EditorRefreshRequirement.PART_PALETTE
                            : EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        return requirements;
    }

    static void refresh(
            final GeneratedEditorParameterCallSites callSites,
            final EditorParameterBindingBatchAccess.TargetLookup targetLookup,
            final String identity,
            final Object modelSource,
            final Object model,
            final Object app,
            final List<ParameterBindingTarget> targets) {
        for (final ParameterBindingTarget target : targets) {
            ExtendedInterpolationSync.rebuild(targetLookup.find(identity, modelSource, model, target));
        }
        callSites.modelSourceUpdateInstances().invoke(modelSource);
        final Object pack = callSites.appControllerCompletePack().invoke(app);
        callSites.completePackUpdateParameter().invoke(pack, Boolean.TRUE);
        if (targets.stream().anyMatch(EditorParameterBindingBatchSupport::isPartPaletteTarget)) {
            callSites.completePackUpdatePartPalette().invoke(pack, Boolean.TRUE);
        }
        if (targets.stream().anyMatch(t -> !isPartPaletteTarget(t))) {
            callSites.completePackUpdateDeformerPalette().invoke(pack, Boolean.TRUE);
        }
        callSites.completePackRepaintCanvas().invoke(pack, Boolean.TRUE);
    }

    /** Computes a zero-allocation 64-bit SplitMix64 fingerprint for rollback equality checks. */
    static final class Fingerprint {
        private static final long SPLITMIX_GAMMA = 0x9E3779B97F4A7C15L;
        private static final long MIX_MULTIPLIER_A = 0xBF58476D1CE4E5B9L;
        private static final long MIX_MULTIPLIER_B = 0x94D049BB133111EBL;
        private static final long UNSIGNED_INT_MASK = 0xFFFFFFFFL;
        private static final int SHIFT_A = 30;
        private static final int SHIFT_B = 27;
        private static final int SHIFT_C = 31;

        private long state = SPLITMIX_GAMMA;

        void integer(final int value) {
            state = mix(state ^ (value & UNSIGNED_INT_MASK));
        }

        void text(final String value) {
            integer(value.length());
            for (int i = 0; i < value.length(); i++) state = mix(state ^ value.charAt(i));
        }

        long finish() {
            return mix(state);
        }

        private static long mix(long value) {
            value += SPLITMIX_GAMMA;
            value = (value ^ (value >>> SHIFT_A)) * MIX_MULTIPLIER_A;
            value = (value ^ (value >>> SHIFT_B)) * MIX_MULTIPLIER_B;
            return value ^ (value >>> SHIFT_C);
        }
    }
}
