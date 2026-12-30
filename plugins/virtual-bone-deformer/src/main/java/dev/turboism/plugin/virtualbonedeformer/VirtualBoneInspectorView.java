package dev.turboism.plugin.virtualbonedeformer;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds the declarative Inspector palette panel shown when a Virtual Bone node is selected in
 * Cubism's Parts tree.
 */
final class VirtualBoneInspectorView {

    static final String ACTION_RENAME = "vbone.inspector.rename";
    static final String ACTION_TOGGLE_ENABLED = "vbone.inspector.toggle-enabled";
    static final String ACTION_SET_X = "vbone.inspector.set-x";
    static final String ACTION_SET_Y = "vbone.inspector.set-y";
    static final String ACTION_SET_ROTATION = "vbone.inspector.set-rotation";
    static final String ACTION_SET_SCALE_X = "vbone.inspector.set-scale-x";
    static final String ACTION_SET_SCALE_Y = "vbone.inspector.set-scale-y";
    static final String ACTION_SET_LENGTH = "vbone.inspector.set-length";
    static final String ACTION_SET_SKINNING_METHOD = "vbone.inspector.set-skinning-method";
    static final String ACTION_TOGGLE_IK_PREFIX = "vbone.inspector.toggle-ik:";
    static final String ACTION_REMOVE_IK_PREFIX = "vbone.inspector.remove-ik:";
    static final String ACTION_TOGGLE_TRANSFORM_PREFIX = "vbone.inspector.toggle-transform:";
    static final String ACTION_REMOVE_TRANSFORM_PREFIX = "vbone.inspector.remove-transform:";
    static final String ACTION_ENABLE_PHYSICS = "vbone.inspector.enable-physics";
    static final String ACTION_TOGGLE_PHYSICS_ENABLED = "vbone.inspector.toggle-physics-enabled";
    static final String ACTION_REMOVE_PHYSICS = "vbone.inspector.remove-physics";
    static final String ACTION_SET_PHYSICS_INERTIA = "vbone.inspector.set-physics-inertia";
    static final String ACTION_SET_PHYSICS_STRENGTH = "vbone.inspector.set-physics-strength";
    static final String ACTION_SET_PHYSICS_DAMPING = "vbone.inspector.set-physics-damping";
    static final String ACTION_SET_PHYSICS_GRAVITY = "vbone.inspector.set-physics-gravity";
    static final String ACTION_SET_PHYSICS_WIND = "vbone.inspector.set-physics-wind";
    static final String ACTION_BAKE = "vbone.inspector.bake";
    static final String ACTION_COMPILE = "vbone.inspector.compile";
    static final String ACTION_RESET = "vbone.inspector.reset";
    static final String ACTION_DETACH_PARENT = "vbone.inspector.detach-parent";
    static final String ACTION_CLEAR_NATIVE_CHILDREN = "vbone.inspector.clear-native-children";

    private static final String CONTROL_NAME = "vbone.inspector.name";
    private static final String CONTROL_ENABLED = "vbone.inspector.enabled";
    private static final String CONTROL_X = "vbone.inspector.x";
    private static final String CONTROL_Y = "vbone.inspector.y";
    private static final String CONTROL_ROTATION = "vbone.inspector.rotation";
    private static final String CONTROL_SCALE_X = "vbone.inspector.scaleX";
    private static final String CONTROL_SCALE_Y = "vbone.inspector.scaleY";
    private static final String CONTROL_LENGTH = "vbone.inspector.length";
    private static final String CONTROL_SKINNING_METHOD = "vbone.inspector.skinningMethod";
    private static final String CONTROL_IK_ENABLED_PREFIX = "vbone.inspector.ik.enabled.";
    private static final String CONTROL_IK_REMOVE_PREFIX = "vbone.inspector.ik.remove.";
    private static final String CONTROL_TRANSFORM_ENABLED_PREFIX = "vbone.inspector.transform.enabled.";
    private static final String CONTROL_TRANSFORM_REMOVE_PREFIX = "vbone.inspector.transform.remove.";
    private static final String CONTROL_PHYSICS_ENABLE = "vbone.inspector.physics.enable";
    private static final String CONTROL_PHYSICS_ENABLED = "vbone.inspector.physics.enabled";
    private static final String CONTROL_PHYSICS_REMOVE = "vbone.inspector.physics.remove";
    private static final String CONTROL_INERTIA = "vbone.inspector.inertia";
    private static final String CONTROL_STRENGTH = "vbone.inspector.strength";
    private static final String CONTROL_DAMPING = "vbone.inspector.damping";
    private static final String CONTROL_GRAVITY = "vbone.inspector.gravity";
    private static final String CONTROL_WIND = "vbone.inspector.wind";
    private static final String CONTROL_BAKE = "vbone.inspector.bake";
    private static final String CONTROL_COMPILE = "vbone.inspector.compile";
    private static final String CONTROL_RESET = "vbone.inspector.reset";
    private static final String CONTROL_DETACH_PARENT = "vbone.inspector.detachParent";
    private static final String CONTROL_CLEAR_NATIVE_CHILDREN = "vbone.inspector.clearNativeChildren";

    private VirtualBoneInspectorView() {}

    /**
     * Renders an immutable Inspector view reflecting live state for one virtual bone inside its
     * owning rig.
     *
     * @param rig owning virtual bone rig
     * @param bone selected bone definition
     * @param i18n plugin localization bundle
     * @return declarative inspector panel view
     */
    static PanelView build(final VirtualBoneRig rig, final BoneDefinition bone, final PluginLocalization i18n) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(bone, "bone");
        Objects.requireNonNull(i18n, "i18n");

        final PanelView basicSection = buildBasicSection(rig, bone, i18n);
        final PanelView transformSection = buildTransformSection(bone, i18n);
        final PanelView constraintsSection = buildConstraintsSection(rig, bone, i18n);
        final PanelView physicsSection = buildPhysicsSection(rig, bone, i18n);
        final PanelView actionsSection = buildActionsSection(bone, i18n);

        return PanelView.column(basicSection, transformSection, constraintsSection, physicsSection, actionsSection);
    }

    private static PanelView buildBasicSection(
            final VirtualBoneRig rig, final BoneDefinition bone, final PluginLocalization i18n) {
        final SkinningMethod currentMethod = rig.warpBindings().stream()
                .map(WarpBindingDefinition::skinningMethod)
                .findFirst()
                .orElse(SkinningMethod.DQS);
        final List<PanelView.Option> skinningOptions = List.of(
                PanelView.option(SkinningMethod.DQS.name(), i18n.text("inspector.skinning.dqs")),
                PanelView.option(SkinningMethod.LBS.name(), i18n.text("inspector.skinning.lbs")));
        final String parentLabel = bone.parentBoneId()
                .flatMap(rig::findBone)
                .map(BoneDefinition::name)
                .or(() -> bone.parentNativeDeformerGuid())
                .orElseGet(() -> i18n.text("inspector.parent.root"));
        final String childrenSummary =
                String.valueOf(bone.childNativeObjectGuids().size());
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.basic"),
                true,
                PanelView.textInput(CONTROL_NAME, i18n.text("inspector.field.name"), bone.name(), ACTION_RENAME),
                PanelView.toggle(
                        CONTROL_ENABLED, i18n.text("inspector.field.enabled"), rig.enabled(), ACTION_TOGGLE_ENABLED),
                PanelView.select(
                        CONTROL_SKINNING_METHOD,
                        i18n.text("inspector.field.skinning_method"),
                        skinningOptions,
                        currentMethod.name(),
                        ACTION_SET_SKINNING_METHOD),
                PanelView.text(i18n.text("inspector.field.parent") + ": " + parentLabel, true),
                PanelView.text(i18n.text("inspector.field.native_children") + ": " + childrenSummary, true));
    }

    private static PanelView buildTransformSection(final BoneDefinition bone, final PluginLocalization i18n) {
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.transform"),
                true,
                PanelView.textInput(
                        CONTROL_X,
                        i18n.text("inspector.field.x"),
                        format(bone.poseTransform().x()),
                        ACTION_SET_X),
                PanelView.textInput(
                        CONTROL_Y,
                        i18n.text("inspector.field.y"),
                        format(bone.poseTransform().y()),
                        ACTION_SET_Y),
                PanelView.textInput(
                        CONTROL_ROTATION,
                        i18n.text("inspector.field.rotation"),
                        format(bone.poseTransform().rotationDeg()),
                        ACTION_SET_ROTATION),
                PanelView.textInput(
                        CONTROL_SCALE_X,
                        i18n.text("inspector.field.scale_x"),
                        format(bone.poseTransform().scaleX()),
                        ACTION_SET_SCALE_X),
                PanelView.textInput(
                        CONTROL_SCALE_Y,
                        i18n.text("inspector.field.scale_y"),
                        format(bone.poseTransform().scaleY()),
                        ACTION_SET_SCALE_Y),
                PanelView.textInput(
                        CONTROL_LENGTH, i18n.text("inspector.field.length"), format(bone.length()), ACTION_SET_LENGTH));
    }

    private static PanelView buildConstraintsSection(
            final VirtualBoneRig rig, final BoneDefinition bone, final PluginLocalization i18n) {
        final List<PanelView> items = new ArrayList<>();
        final String removeLabel = i18n.text("inspector.action.remove");
        for (final IkConstraintDefinition ik : rig.ikConstraints()) {
            if (ik.parentBoneId().equals(bone.boneId())
                    || ik.childBoneId().filter(bone.boneId()::equals).isPresent()) {
                items.add(PanelView.row(
                        PanelView.toggle(
                                CONTROL_IK_ENABLED_PREFIX + ik.id(),
                                i18n.format("inspector.constraint.ik_item", ik.name(), format(ik.mix())),
                                ik.enabled(),
                                ACTION_TOGGLE_IK_PREFIX + ik.id()),
                        PanelView.button(
                                CONTROL_IK_REMOVE_PREFIX + ik.id(), removeLabel, ACTION_REMOVE_IK_PREFIX + ik.id())));
            }
        }
        for (final TransformConstraintDefinition tc : rig.transformConstraints()) {
            if (tc.constrainedBoneIds().contains(bone.boneId())
                    || tc.targetBoneId().equals(bone.boneId())) {
                items.add(PanelView.row(
                        PanelView.toggle(
                                CONTROL_TRANSFORM_ENABLED_PREFIX + tc.id(),
                                i18n.format("inspector.constraint.transform_item", tc.name()),
                                tc.enabled(),
                                ACTION_TOGGLE_TRANSFORM_PREFIX + tc.id()),
                        PanelView.button(
                                CONTROL_TRANSFORM_REMOVE_PREFIX + tc.id(),
                                removeLabel,
                                ACTION_REMOVE_TRANSFORM_PREFIX + tc.id())));
            }
        }
        if (items.isEmpty()) {
            items.add(PanelView.text(i18n.text("inspector.constraints.none"), true));
        }
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.constraints"), true, items.toArray(PanelView[]::new));
    }

    private static PanelView buildPhysicsSection(
            final VirtualBoneRig rig, final BoneDefinition bone, final PluginLocalization i18n) {
        final Optional<SkeletalPhysicsConfig> physicsOpt = rig.physicsConfigs().stream()
                .filter(p -> p.boneId().equals(bone.boneId()))
                .findFirst();
        final boolean configured = physicsOpt.isPresent();
        final SkeletalPhysicsConfig cfg = physicsOpt.orElseGet(
                () -> SkeletalPhysicsConfig.defaults("phys_" + bone.boneId(), bone.name(), bone.boneId()));
        final PanelView headerControl = configured
                ? PanelView.row(
                        PanelView.toggle(
                                CONTROL_PHYSICS_ENABLED,
                                i18n.text("inspector.field.enabled"),
                                cfg.enabled(),
                                ACTION_TOGGLE_PHYSICS_ENABLED),
                        PanelView.button(
                                CONTROL_PHYSICS_REMOVE,
                                i18n.text("inspector.action.remove_physics"),
                                ACTION_REMOVE_PHYSICS))
                : PanelView.button(
                        CONTROL_PHYSICS_ENABLE, i18n.text("inspector.action.enable_physics"), ACTION_ENABLE_PHYSICS);
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.physics"),
                configured,
                headerControl,
                PanelView.textInput(
                        CONTROL_INERTIA,
                        i18n.text("inspector.field.inertia"),
                        format(cfg.inertia()),
                        ACTION_SET_PHYSICS_INERTIA,
                        configured),
                PanelView.textInput(
                        CONTROL_STRENGTH,
                        i18n.text("inspector.field.strength"),
                        format(cfg.strength()),
                        ACTION_SET_PHYSICS_STRENGTH,
                        configured),
                PanelView.textInput(
                        CONTROL_DAMPING,
                        i18n.text("inspector.field.damping"),
                        format(cfg.damping()),
                        ACTION_SET_PHYSICS_DAMPING,
                        configured),
                PanelView.textInput(
                        CONTROL_GRAVITY,
                        i18n.text("inspector.field.gravity"),
                        format(cfg.gravity()),
                        ACTION_SET_PHYSICS_GRAVITY,
                        configured),
                PanelView.textInput(
                        CONTROL_WIND,
                        i18n.text("inspector.field.wind"),
                        format(cfg.wind()),
                        ACTION_SET_PHYSICS_WIND,
                        configured));
    }

    private static PanelView buildActionsSection(final BoneDefinition bone, final PluginLocalization i18n) {
        final boolean hasParent = bone.parentBoneId().isPresent()
                || bone.parentNativeDeformerGuid().isPresent();
        final boolean hasNativeChildren = !bone.childNativeObjectGuids().isEmpty();
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.actions"),
                true,
                PanelView.row(
                        PanelView.button(CONTROL_BAKE, i18n.text("inspector.action.bake"), ACTION_BAKE),
                        PanelView.button(CONTROL_COMPILE, i18n.text("inspector.action.compile"), ACTION_COMPILE)),
                PanelView.row(
                        PanelView.button(
                                CONTROL_DETACH_PARENT,
                                i18n.text("action.detach_parent"),
                                ACTION_DETACH_PARENT,
                                hasParent),
                        PanelView.button(
                                CONTROL_CLEAR_NATIVE_CHILDREN,
                                i18n.text("action.clear_native_children"),
                                ACTION_CLEAR_NATIVE_CHILDREN,
                                hasNativeChildren)),
                PanelView.button(CONTROL_RESET, i18n.text("inspector.action.reset"), ACTION_RESET));
    }

    private static String format(final double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
