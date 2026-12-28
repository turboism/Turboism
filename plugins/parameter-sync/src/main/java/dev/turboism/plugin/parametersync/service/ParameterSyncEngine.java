package dev.turboism.plugin.parametersync.service;

import dev.turboism.plugin.parametersync.domain.ProgrammaticSuppressionGuard;
import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.model.Parameter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Normalized parameter synchronization engine.
 *
 * <p>When any synchronized parameter is manually changed on the UI, its normalized progress
 * (percentage in its min-max range) is derived and immediately applied to all other synchronized parameters.</p>
 */
public final class ParameterSyncEngine {

    private static final float ZERO_RANGE_EPSILON = 1e-6f;
    private static final float MIDPOINT_PROGRESS = 0.5f;
    private static final float VALUE_CHANGE_TOLERANCE = 1e-4f;

    private final ProgrammaticSuppressionGuard suppressionGuard;

    /** Creates a new {@code ParameterSyncEngine} instance. */
    public ParameterSyncEngine() {
        this(new ProgrammaticSuppressionGuard());
    }

    /**
     * Creates a new {@code ParameterSyncEngine} instance.
     *
     * @param suppressionGuard the suppression guard
     */
    public ParameterSyncEngine(final ProgrammaticSuppressionGuard suppressionGuard) {
        this.suppressionGuard = Objects.requireNonNull(suppressionGuard, "suppressionGuard");
    }

    /**
     * Returns the guard used to suppress synchronization feedback from programmatic writes.
     *
     * @return the suppression guard
     */
    public ProgrammaticSuppressionGuard suppressionGuard() {
        return suppressionGuard;
    }

    /**
     * Planned parameter values associated with a triggering value change.
     *
     * @param triggerId the trigger id
     * @param triggerValue the trigger value
     * @param plannedValues the planned values
     */
    public record SyncPlan(String triggerId, float triggerValue, Map<String, Float> plannedValues) {
        /**
         * Returns whether the plan contains no target parameter changes.
         *
         * @return {@code true} if is empty
         */
        public boolean isEmpty() {
            return plannedValues.isEmpty();
        }
    }

    /**
     * Calculates the synchronized values for all other synchronized parameters in the active set.
     *
     * @param changedParamId the changed param id
     * @param newValue the new value
     * @param ruleSet the rule set
     * @param parameterLookup the parameter lookup
     * @return the plan sync
     */
    public SyncPlan planSync(
            final String changedParamId,
            final float newValue,
            final SyncRuleSet ruleSet,
            final Function<String, Optional<Parameter>> parameterLookup) {
        Objects.requireNonNull(changedParamId, "changedParamId");
        Objects.requireNonNull(ruleSet, "ruleSet");
        Objects.requireNonNull(parameterLookup, "parameterLookup");

        if (!ruleSet.isGlobalEnabled() || !ruleSet.isSynchronized(changedParamId) || ruleSet.synchronizedCount() < 2) {
            return new SyncPlan(changedParamId, newValue, Map.of());
        }

        final Optional<Parameter> changedParamOpt = parameterLookup.apply(changedParamId);
        if (changedParamOpt.isEmpty()) {
            return new SyncPlan(changedParamId, newValue, Map.of());
        }
        final Parameter changedParam = changedParamOpt.get();

        final float min = changedParam.getMinimumValue();
        final float max = changedParam.getMaximumValue();
        final float range = max - min;
        final float t;
        if (Math.abs(range) < ZERO_RANGE_EPSILON) {
            t = MIDPOINT_PROGRESS;
        } else {
            final float clamped = Math.max(min, Math.min(max, newValue));
            t = (clamped - min) / range;
        }

        final Map<String, Float> plannedValues = new LinkedHashMap<>();

        // Apply normalized progress to all other synchronized parameters
        for (final String targetId : ruleSet.synchronizedIds()) {
            if (targetId.equals(changedParamId)) {
                continue;
            }
            final Optional<Parameter> targetOpt = parameterLookup.apply(targetId);
            if (targetOpt.isEmpty()) {
                continue;
            }
            final Parameter targetParam = targetOpt.get();
            final float tgtMin = targetParam.getMinimumValue();
            final float tgtMax = targetParam.getMaximumValue();
            final float computedVal = tgtMin + t * (tgtMax - tgtMin);
            plannedValues.put(targetId, computedVal);
        }

        return new SyncPlan(changedParamId, newValue, Collections.unmodifiableMap(plannedValues));
    }

    /**
     * Executes synchronization, registering every written value in the suppression guard.
     *
     * @param changedParamId the changed param id
     * @param newValue the new value
     * @param ruleSet the rule set
     * @param parameterLookup the parameter lookup
     * @return the execute sync
     */
    public Map<String, Float> executeSync(
            final String changedParamId,
            final float newValue,
            final SyncRuleSet ruleSet,
            final Function<String, Optional<Parameter>> parameterLookup) {
        final SyncPlan plan = planSync(changedParamId, newValue, ruleSet, parameterLookup);
        if (plan.isEmpty()) {
            return Map.of();
        }

        for (final Map.Entry<String, Float> entry : plan.plannedValues().entrySet()) {
            final String targetId = entry.getKey();
            final float targetVal = entry.getValue();
            final Optional<Parameter> targetOpt = parameterLookup.apply(targetId);
            if (targetOpt.isPresent()) {
                final Parameter targetParam = targetOpt.get();
                final float beforeVal = targetParam.getValue();
                if (Math.abs(beforeVal - targetVal) < VALUE_CHANGE_TOLERANCE) {
                    continue;
                }
                suppressionGuard.markProgrammaticWrite(targetId, targetVal);
                try {
                    targetParam.setValue(targetVal);
                    if (Float.compare(beforeVal, targetParam.getValue()) == 0) {
                        suppressionGuard.clearParameter(targetId);
                    }
                } catch (RuntimeException failure) {
                    suppressionGuard.clearParameter(targetId);
                }
            }
        }

        return plan.plannedValues();
    }
}
