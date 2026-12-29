package dev.turboism.plugin.virtualbonedeformer;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.action.UiActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Pure value-transformation dispatcher for Virtual Bone Inspector edits (transform, skinning,
 * naming, and 4-DOF skeletal physics tuning).
 */
final class VirtualBoneInspectorActions {

    private VirtualBoneInspectorActions() {}

    /**
     * Validation warning produced when an Inspector input violates a model invariant.
     *
     * @param messageKey localization key for the warning message (expects field name as {@code {0}})
     * @param fieldKey localization key for the invalid field's display label
     */
    record ValidationWarning(String messageKey, String fieldKey) {}

    /**
     * Result of dispatching an Inspector mutation action.
     *
     * @param updatedRig updated rig when a valid mutation was produced
     * @param warning localized validation warning when input was rejected
     */
    record ActionOutcome(Optional<VirtualBoneRig> updatedRig, Optional<ValidationWarning> warning) {
        static ActionOutcome none() {
            return new ActionOutcome(Optional.empty(), Optional.empty());
        }

        static ActionOutcome updated(final VirtualBoneRig rig) {
            return new ActionOutcome(Optional.of(rig), Optional.empty());
        }

        static ActionOutcome warned(final String messageKey, final String fieldKey) {
            return new ActionOutcome(Optional.empty(), Optional.of(new ValidationWarning(messageKey, fieldKey)));
        }
    }

    /**
     * Applies a pure rig/bone mutation for an Inspector action, returning either the updated rig
     * or a validation warning when a physics input is invalid or out of bounds.
     *
     * @param rig owning virtual bone rig
     * @param bone selected bone definition
     * @param actionId inspector action identifier
     * @param event optional typed UI action payload
     * @return mutation outcome containing an updated rig and/or validation warning
     */
    static ActionOutcome apply(
            final VirtualBoneRig rig,
            final BoneDefinition bone,
            final String actionId,
            final Optional<UiActionEvent> event) {
        return switch (actionId) {
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_INERTIA ->
                applyPhysicsDouble(
                        rig,
                        bone,
                        event,
                        "inspector.field.inertia",
                        "status.physics_invalid_non_negative",
                        v -> v >= 0.0,
                        (c, v) -> copyPhysics(c, v, c.strength(), c.damping(), c.gravity(), c.wind()));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_STRENGTH ->
                applyPhysicsDouble(
                        rig,
                        bone,
                        event,
                        "inspector.field.strength",
                        "status.physics_invalid_non_negative",
                        v -> v >= 0.0,
                        (c, v) -> copyPhysics(c, c.inertia(), v, c.damping(), c.gravity(), c.wind()));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_DAMPING ->
                applyPhysicsDouble(
                        rig,
                        bone,
                        event,
                        "inspector.field.damping",
                        "status.physics_invalid_damping",
                        v -> v >= 0.0 && v <= 1.0,
                        (c, v) -> copyPhysics(c, c.inertia(), c.strength(), v, c.gravity(), c.wind()));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_GRAVITY ->
                applyPhysicsDouble(
                        rig,
                        bone,
                        event,
                        "inspector.field.gravity",
                        "status.physics_invalid_number",
                        Double::isFinite,
                        (c, v) -> copyPhysics(c, c.inertia(), c.strength(), c.damping(), v, c.wind()));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_WIND ->
                applyPhysicsDouble(
                        rig,
                        bone,
                        event,
                        "inspector.field.wind",
                        "status.physics_invalid_number",
                        Double::isFinite,
                        (c, v) -> copyPhysics(c, c.inertia(), c.strength(), c.damping(), c.gravity(), v));
            default ->
                applyMutation(rig, bone, actionId, event)
                        .map(ActionOutcome::updated)
                        .orElseGet(ActionOutcome::none);
        };
    }

    /**
     * Applies a pure rig/bone mutation for an Inspector action, returning the updated rig when the
     * action produced a valid change.
     *
     * @param rig owning virtual bone rig
     * @param bone selected bone definition
     * @param actionId inspector action identifier
     * @param event optional typed UI action payload
     * @return updated rig if a pure mutation was applied
     */
    static Optional<VirtualBoneRig> applyMutation(
            final VirtualBoneRig rig,
            final BoneDefinition bone,
            final String actionId,
            final Optional<UiActionEvent> event) {
        return switch (actionId) {
            case VirtualBoneInspectorView.ACTION_RENAME ->
                extractTextValue(event)
                        .filter(t -> !t.isBlank())
                        .map(name -> mutateBone(rig, bone.boneId(), b -> b.withName(name)));
            case VirtualBoneInspectorView.ACTION_TOGGLE_ENABLED ->
                Optional.of(rig.withEnabled(extractBooleanValue(event).orElse(!rig.enabled())));
            case VirtualBoneInspectorView.ACTION_SET_X ->
                parseDouble(event)
                        .map(v -> mutateBone(
                                rig,
                                bone.boneId(),
                                b -> b.withPoseTransform(b.poseTransform()
                                        .withTranslation(v, b.poseTransform().y()))));
            case VirtualBoneInspectorView.ACTION_SET_Y ->
                parseDouble(event)
                        .map(v -> mutateBone(
                                rig,
                                bone.boneId(),
                                b -> b.withPoseTransform(b.poseTransform()
                                        .withTranslation(b.poseTransform().x(), v))));
            case VirtualBoneInspectorView.ACTION_SET_ROTATION ->
                parseDouble(event)
                        .map(v -> mutateBone(
                                rig,
                                bone.boneId(),
                                b -> b.withPoseTransform(b.poseTransform().withRotationDeg(v))));
            case VirtualBoneInspectorView.ACTION_SET_SCALE_X ->
                parseDouble(event)
                        .map(v -> mutateBone(
                                rig,
                                bone.boneId(),
                                b -> b.withPoseTransform(b.poseTransform()
                                        .withScale(v, b.poseTransform().scaleY()))));
            case VirtualBoneInspectorView.ACTION_SET_SCALE_Y ->
                parseDouble(event)
                        .map(v -> mutateBone(
                                rig,
                                bone.boneId(),
                                b -> b.withPoseTransform(b.poseTransform()
                                        .withScale(b.poseTransform().scaleX(), v))));
            case VirtualBoneInspectorView.ACTION_SET_LENGTH ->
                parseDouble(event).filter(v -> v >= 0.0).map(v -> mutateBone(rig, bone.boneId(), b -> b.withLength(v)));
            case VirtualBoneInspectorView.ACTION_SET_SKINNING_METHOD ->
                extractTextValue(event).map(text -> {
                    final SkinningMethod method = SkinningMethod.valueOf(text);
                    final List<WarpBindingDefinition> updated = rig.warpBindings().stream()
                            .map(wb -> new WarpBindingDefinition(
                                    wb.warpDeformerId(),
                                    wb.warpDeformerGuid(),
                                    method,
                                    wb.maxRotationStepDeg(),
                                    wb.controlPointWeights(),
                                    wb.autoWeightRadius(),
                                    wb.autoWeightFalloff()))
                            .toList();
                    return rig.withWarpBindings(updated);
                });
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_INERTIA ->
                parseDouble(event)
                        .filter(v -> v >= 0.0)
                        .map(v -> updateBonePhysics(
                                rig, bone, c -> copyPhysics(c, v, c.strength(), c.damping(), c.gravity(), c.wind())));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_STRENGTH ->
                parseDouble(event)
                        .filter(v -> v >= 0.0)
                        .map(v -> updateBonePhysics(
                                rig, bone, c -> copyPhysics(c, c.inertia(), v, c.damping(), c.gravity(), c.wind())));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_DAMPING ->
                parseDouble(event)
                        .filter(v -> v >= 0.0 && v <= 1.0)
                        .map(v -> updateBonePhysics(
                                rig, bone, c -> copyPhysics(c, c.inertia(), c.strength(), v, c.gravity(), c.wind())));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_GRAVITY ->
                parseDouble(event)
                        .map(v -> updateBonePhysics(
                                rig, bone, c -> copyPhysics(c, c.inertia(), c.strength(), c.damping(), v, c.wind())));
            case VirtualBoneInspectorView.ACTION_SET_PHYSICS_WIND ->
                parseDouble(event)
                        .map(v -> updateBonePhysics(
                                rig,
                                bone,
                                c -> copyPhysics(c, c.inertia(), c.strength(), c.damping(), c.gravity(), v)));
            case VirtualBoneInspectorView.ACTION_CLEAR_NATIVE_CHILDREN ->
                Optional.of(mutateBone(rig, bone.boneId(), b -> b.withChildNativeObjectGuids(List.of())));
            default -> Optional.empty();
        };
    }

    private static ActionOutcome applyPhysicsDouble(
            final VirtualBoneRig rig,
            final BoneDefinition bone,
            final Optional<UiActionEvent> event,
            final String fieldKey,
            final String rangeWarningKey,
            final java.util.function.DoublePredicate validator,
            final java.util.function.BiFunction<SkeletalPhysicsConfig, Double, SkeletalPhysicsConfig> updater) {
        final Optional<Double> parsed = parseDouble(event);
        if (parsed.isEmpty()) {
            return ActionOutcome.warned("status.physics_invalid_number", fieldKey);
        }
        final double value = parsed.get();
        if (!validator.test(value)) {
            return ActionOutcome.warned(rangeWarningKey, fieldKey);
        }
        return ActionOutcome.updated(updateBonePhysics(rig, bone, cfg -> updater.apply(cfg, value)));
    }

    private static SkeletalPhysicsConfig copyPhysics(
            final SkeletalPhysicsConfig cfg,
            final double inertia,
            final double strength,
            final double damping,
            final double gravity,
            final double wind) {
        return new SkeletalPhysicsConfig(
                cfg.id(),
                cfg.name(),
                cfg.order(),
                cfg.boneId(),
                cfg.xInfluence(),
                cfg.yInfluence(),
                cfg.rotateInfluence(),
                cfg.scaleXInfluence(),
                cfg.shearXInfluence(),
                inertia,
                strength,
                damping,
                cfg.massInverse(),
                wind,
                gravity,
                cfg.mix(),
                cfg.limit(),
                cfg.stepRate(),
                cfg.enabled());
    }

    private static VirtualBoneRig mutateBone(
            final VirtualBoneRig rig, final String boneId, final UnaryOperator<BoneDefinition> mutator) {
        final List<BoneDefinition> updated = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition b : rig.bones()) {
            updated.add(b.boneId().equals(boneId) ? mutator.apply(b) : b);
        }
        return rig.withBones(updated);
    }

    private static VirtualBoneRig updateBonePhysics(
            final VirtualBoneRig rig, final BoneDefinition bone, final UnaryOperator<SkeletalPhysicsConfig> mutator) {
        final List<SkeletalPhysicsConfig> next =
                new ArrayList<>(rig.physicsConfigs().size() + 1);
        boolean found = false;
        for (final SkeletalPhysicsConfig cfg : rig.physicsConfigs()) {
            if (!found && cfg.boneId().equals(bone.boneId())) {
                next.add(mutator.apply(cfg));
                found = true;
            } else {
                next.add(cfg);
            }
        }
        if (!found) {
            next.add(
                    mutator.apply(SkeletalPhysicsConfig.defaults("phys_" + bone.boneId(), bone.name(), bone.boneId())));
        }
        return rig.withPhysicsConfigs(next);
    }

    private static Optional<String> extractTextValue(final Optional<UiActionEvent> event) {
        if (event == null || event.isEmpty()) {
            return Optional.empty();
        }
        final UiActionEvent.Value value = event.get().value();
        if (value instanceof UiActionEvent.TextValue text) {
            return Optional.of(text.value());
        }
        if (value instanceof UiActionEvent.SelectionValue sel) {
            return Optional.of(sel.value());
        }
        return Optional.empty();
    }

    private static Optional<Boolean> extractBooleanValue(final Optional<UiActionEvent> event) {
        if (event == null || event.isEmpty()) {
            return Optional.empty();
        }
        final UiActionEvent.Value value = event.get().value();
        if (value instanceof UiActionEvent.ToggleValue toggle) {
            return Optional.of(toggle.value());
        }
        return Optional.empty();
    }

    private static Optional<Double> parseDouble(final Optional<UiActionEvent> event) {
        return extractTextValue(event).flatMap(text -> {
            try {
                final double v = Double.parseDouble(text.trim());
                return Double.isFinite(v) ? Optional.of(v) : Optional.empty();
            } catch (final NumberFormatException ignored) {
                return Optional.empty();
            }
        });
    }
}
