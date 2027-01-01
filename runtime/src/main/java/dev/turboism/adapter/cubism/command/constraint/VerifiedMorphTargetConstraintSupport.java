package dev.turboism.adapter.cubism.command.constraint;

import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Helpers for morph-target blend-weight constraint selection, key matching, and readback
 * verification.
 */
public final class VerifiedMorphTargetConstraintSupport {

    /** Native Cubism key-value conflict tolerance ({@code 0.001f}). */
    public static final float KEY_TOLERANCE = 0.001f;

    /** Readback floating-point comparison tolerance for persisted blend weights. */
    public static final float WEIGHT_TOLERANCE = 1e-5f;

    /** Selector alias for single-entry {@code MorphTargetBlendWeightConstraintSet.remove}. */
    public static final String EXTENDED_MORPH_CONSTRAINT_REMOVE_ENTRY =
            "cubism.editor-command.extended.morph-constraint-set.remove-entry";

    /** Selector alias for {@code MorphTargetBlendWeightConstraint.getConstraintParameterValue}. */
    public static final String EXTENDED_MORPH_CONSTRAINT_GET_PARAMETER_VALUE =
            "cubism.editor-command.extended.morph-constraint.get-constraint-parameter-value";

    /** Selector alias for {@code MorphTargetBlendWeightConstraint.getBlendWeight}. */
    public static final String EXTENDED_MORPH_CONSTRAINT_GET_BLEND_WEIGHT =
            "cubism.editor-command.extended.morph-constraint.get-blend-weight";

    /**
     * Prebound verified call-site handles used for morph-target constraint selection and readback.
     *
     * @param findConstraints handle for {@code getConstraintsByMorphTargetAndConstraint}
     * @param getParameterValue handle for {@code getConstraintParameterValue}
     * @param getBlendWeight handle for {@code getBlendWeight}
     * @param morphTargetUtilsInstance handle for {@code MorphTargetUtils.INSTANCE}
     * @param morphTargetUtilsIsSupported handle for {@code MorphTargetUtils.isSupported}
     * @param morphTargetParamUtilsInstance handle for {@code MorphTargetParameterUtils.INSTANCE}
     * @param morphTargetParamUtilsHasMorphTarget handle for {@code MorphTargetParameterUtils.hasMorphTarget}
     * @param controllableSourceClass class check for {@code ACParameterControllableSource}
     * @param controllableGetMorphTargetSet handle for {@code getMorphTargetSet}
     * @param morphTargetSetGetConstraintSet handle for {@code getBlendWeightConstraintSet}
     */
    public record Handles(
            VerifiedMethodCallSite findConstraints,
            VerifiedMethodCallSite getParameterValue,
            VerifiedMethodCallSite getBlendWeight,
            VerifiedFieldHandle morphTargetUtilsInstance,
            VerifiedMethodCallSite morphTargetUtilsIsSupported,
            VerifiedFieldHandle morphTargetParamUtilsInstance,
            VerifiedMethodCallSite morphTargetParamUtilsHasMorphTarget,
            VerifiedClassCheck controllableSourceClass,
            VerifiedMethodCallSite controllableGetMorphTargetSet,
            VerifiedMethodCallSite morphTargetSetGetConstraintSet) {}

    private VerifiedMorphTargetConstraintSupport() {}

    /**
     * Returns all constraint entries for {@code (morphTargetGuid, constraintGuid)} whose key value
     * falls within {@link #KEY_TOLERANCE} of {@code targetKeyValue}.
     *
     * @param handles prebound morph constraint handles
     * @param constraints host {@code MorphTargetBlendWeightConstraintSet} instance
     * @param morphTargetGuid host morph-target parameter GUID
     * @param constraintGuid host constraint parameter GUID
     * @param targetKeyValue target constraint key value
     * @return matching host constraint entries (empty if none match)
     */
    public static List<Object> matchingEntries(
            final Handles handles,
            final Object constraints,
            final Object morphTargetGuid,
            final Object constraintGuid,
            final float targetKeyValue) {
        final Object matched = handles.findConstraints().invoke(constraints, morphTargetGuid, constraintGuid);
        if (!(matched instanceof Iterable<?> entries)) {
            return List.of();
        }
        final List<Object> matching = new ArrayList<>();
        for (final Object entry : entries) {
            if (entry == null) {
                continue;
            }
            final Object value = handles.getParameterValue().invoke(entry);
            if (value instanceof Number number && Math.abs(number.floatValue() - targetKeyValue) <= KEY_TOLERANCE) {
                matching.add(entry);
            }
        }
        return matching;
    }

    /**
     * Verifies whether a constraint entry matching {@code targetKeyValue} (and, when non-null,
     * {@code expectedBlendWeight}) exists on {@code constraints}.
     *
     * @param handles prebound morph constraint handles
     * @param constraints host {@code MorphTargetBlendWeightConstraintSet} instance
     * @param morphTargetGuid host morph-target parameter GUID
     * @param constraintGuid host constraint parameter GUID
     * @param targetKeyValue target constraint key value
     * @param expectedBlendWeight expected persisted blend weight, or {@code null} to check key presence only
     * @return {@code true} if a matching entry is present
     */
    public static boolean hasMatchingConstraint(
            final Handles handles,
            final Object constraints,
            final Object morphTargetGuid,
            final Object constraintGuid,
            final float targetKeyValue,
            final Float expectedBlendWeight) {
        final List<Object> entries =
                matchingEntries(handles, constraints, morphTargetGuid, constraintGuid, targetKeyValue);
        if (expectedBlendWeight == null) {
            return !entries.isEmpty();
        }
        for (final Object entry : entries) {
            final Object weight = handles.getBlendWeight().invoke(entry);
            if (weight instanceof Number number
                    && Math.abs(number.floatValue() - expectedBlendWeight.floatValue()) <= WEIGHT_TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects deduplicated blend-weight constraint sets from the eligible selected objects.
     *
     * @param handles prebound morph constraint handles
     * @param selectedObjects currently selected host objects
     * @param action requested constraint edit action
     * @param morphTargetGuid host morph-target parameter GUID (may be {@code null} for {@code CLEAR})
     * @return deduplicated eligible host constraint sets
     */
    public static List<Object> selectedEligibleConstraintSets(
            final Handles handles,
            final List<?> selectedObjects,
            final EditorMorphTargetConstraintEditRequest.Action action,
            final Object morphTargetGuid) {
        final Object morphTargetUtils = handles.morphTargetUtilsInstance().readStatic();
        final boolean requireBound = action != EditorMorphTargetConstraintEditRequest.Action.CLEAR;
        final Object morphParamUtils =
                requireBound ? handles.morphTargetParamUtilsInstance().readStatic() : null;
        if (morphTargetUtils == null || (requireBound && morphParamUtils == null)) {
            return List.of();
        }
        final List<Object> result = new ArrayList<>();
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object candidate : selectedObjects) {
            if (candidate == null
                    || !handles.controllableSourceClass().isInstance(candidate)
                    || !Boolean.TRUE.equals(
                            handles.morphTargetUtilsIsSupported().invoke(morphTargetUtils, candidate))
                    || (requireBound
                            && !Boolean.TRUE.equals(handles.morphTargetParamUtilsHasMorphTarget()
                                    .invoke(morphParamUtils, candidate, morphTargetGuid)))) {
                continue;
            }
            final Object morphTargetSet =
                    handles.controllableGetMorphTargetSet().invoke(candidate);
            final Object constraints = morphTargetSet == null
                    ? null
                    : handles.morphTargetSetGetConstraintSet().invoke(morphTargetSet);
            if (constraints != null && seen.add(constraints)) {
                result.add(constraints);
            }
        }
        return result;
    }
}
