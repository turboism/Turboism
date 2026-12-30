package dev.turboism.plugin.parametersync.service;

import dev.turboism.plugin.parametersync.domain.ProgrammaticSuppressionGuard;
import dev.turboism.plugin.parametersync.domain.SyncGroupMember;
import dev.turboism.plugin.parametersync.domain.SyncMode;
import dev.turboism.plugin.parametersync.domain.SyncRule;
import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.model.Parameter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Multi-group parameter synchronization engine.
 *
 * <p>When any member parameter of one or more enabled {@link SyncRule} groups changes via user
 * interaction, this engine computes target values for all peer members in those groups using each
 * member's configured {@link SyncMode}, {@code ratio}, and {@code offset}. Cross-group shared
 * parameters are merged in single-hop group order without secondary cascading.</p>
 */
public final class ParameterSyncEngine {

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
     * Calculates single-hop synchronized values for all peer members across every enabled rule
     * containing {@code changedParamId}, preserving group order when parameters are shared across
     * multiple groups.
     *
     * @param changedParamId the changed param id
     * @param newValue the new value
     * @param ruleSet the rule set
     * @param parameterLookup the parameter lookup
     * @return the sync plan
     */
    public SyncPlan planSync(
            final String changedParamId,
            final float newValue,
            final SyncRuleSet ruleSet,
            final Function<String, Optional<Parameter>> parameterLookup) {
        Objects.requireNonNull(changedParamId, "changedParamId");
        Objects.requireNonNull(ruleSet, "ruleSet");
        Objects.requireNonNull(parameterLookup, "parameterLookup");

        final String cleanTriggerId = changedParamId.strip();
        if (cleanTriggerId.isEmpty() || !ruleSet.isGlobalEnabled()) {
            return new SyncPlan(changedParamId, newValue, Map.of());
        }

        final List<SyncRule> activeRules = ruleSet.findActiveRulesForParameter(cleanTriggerId);
        if (activeRules.isEmpty()) {
            return new SyncPlan(changedParamId, newValue, Map.of());
        }

        final Optional<Parameter> changedParamOpt = parameterLookup.apply(cleanTriggerId);
        if (changedParamOpt.isEmpty()) {
            return new SyncPlan(changedParamId, newValue, Map.of());
        }
        final Parameter changedParam = changedParamOpt.get();
        final float triggerMin = changedParam.getMinimumValue();
        final float triggerMax = changedParam.getMaximumValue();

        final Map<String, Float> plannedValues = new LinkedHashMap<>();

        for (final SyncRule rule : activeRules) {
            final Optional<SyncGroupMember> triggerMemberOpt = rule.member(cleanTriggerId);
            if (triggerMemberOpt.isEmpty()) {
                continue;
            }
            final SyncGroupMember triggerMember = triggerMemberOpt.get();
            final ResolvedMember anchor = resolveAnchorMember(rule, parameterLookup);
            if (anchor == null) {
                continue;
            }

            final float refMin = anchor.parameter().getMinimumValue();
            final float refMax = anchor.parameter().getMaximumValue();
            final float refValue;
            if (triggerMember.parameterId().equals(anchor.member().parameterId())
                    && triggerMember.mode() == SyncMode.NORMALIZED_RANGE) {
                refValue = newValue;
            } else {
                refValue = triggerMember
                        .mode()
                        .computeSource(
                                newValue,
                                refMin,
                                refMax,
                                triggerMin,
                                triggerMax,
                                triggerMember.ratio(),
                                triggerMember.offset());
            }

            for (final SyncGroupMember targetMember : rule.members()) {
                final String targetId = targetMember.parameterId();
                if (targetId.equals(cleanTriggerId) || plannedValues.containsKey(targetId)) {
                    continue;
                }
                final Optional<Parameter> targetOpt = parameterLookup.apply(targetId);
                if (targetOpt.isEmpty()) {
                    continue;
                }
                final Parameter targetParam = targetOpt.get();
                final float tgtMin = targetParam.getMinimumValue();
                final float tgtMax = targetParam.getMaximumValue();
                final float computedVal;
                if (targetId.equals(anchor.member().parameterId())
                        && targetMember.mode() == SyncMode.NORMALIZED_RANGE) {
                    computedVal = Math.max(tgtMin, Math.min(tgtMax, refValue));
                } else {
                    computedVal = targetMember
                            .mode()
                            .computeTarget(
                                    refValue,
                                    refMin,
                                    refMax,
                                    tgtMin,
                                    tgtMax,
                                    targetMember.ratio(),
                                    targetMember.offset());
                }
                plannedValues.put(targetId, computedVal);
            }
        }

        return new SyncPlan(changedParamId, newValue, Collections.unmodifiableMap(plannedValues));
    }

    private static ResolvedMember resolveAnchorMember(
            final SyncRule rule, final Function<String, Optional<Parameter>> parameterLookup) {
        for (final SyncGroupMember member : rule.members()) {
            final Optional<Parameter> paramOpt = parameterLookup.apply(member.parameterId());
            if (paramOpt.isPresent()) {
                return new ResolvedMember(member, paramOpt.get());
            }
        }
        return null;
    }

    private record ResolvedMember(SyncGroupMember member, Parameter parameter) {}

    /**
     * Executes synchronization, registering every written value in the suppression guard.
     *
     * @param changedParamId the changed param id
     * @param newValue the new value
     * @param ruleSet the rule set
     * @param parameterLookup the parameter lookup
     * @return the planned values applied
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
