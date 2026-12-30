package dev.turboism.plugin.virtualbonedeformer.ui;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectAction;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectHandler;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectAction;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Coordinates Parts tree and Deformer tree synthetic custom objects, tree context-menu actions,
 * bone/rig mutations, and Inspector interactions for Virtual Bone Deformer.
 */
public final class VirtualBoneTreeCoordinator {

    /** Node action identifier for creating a child bone. */
    public static final String NODE_ACTION_CREATE_CHILD = "create-child-bone";
    /** Node action identifier for editing bone transform. */
    public static final String NODE_ACTION_EDIT = "edit-bone";
    /** Node action identifier for binding selected targets to a bone. */
    public static final String NODE_ACTION_BIND_TARGET = "bind-target";
    /** Node action identifier for adding an IK constraint. */
    public static final String NODE_ACTION_ADD_IK = "add-ik-constraint";
    /** Node action identifier for adding a transform constraint. */
    public static final String NODE_ACTION_ADD_TRANSFORM = "add-transform-constraint";
    /** Node action identifier for configuring 4-DOF physics. */
    public static final String NODE_ACTION_CONFIGURE_PHYSICS = "configure-physics";
    /** Node action identifier for baking to WarpDeformer. */
    public static final String NODE_ACTION_BAKE_WARP = "bake-to-warp";
    /** Node action identifier for compiling to native objects. */
    public static final String NODE_ACTION_COMPILE_NATIVE = "compile-native";
    /** Node action identifier for resetting rig pose. */
    public static final String NODE_ACTION_RESET_POSE = "reset-pose";
    /** Node action identifier for toggling rig enabled state. */
    public static final String NODE_ACTION_TOGGLE_ENABLED = "toggle-enabled";
    /** Node action identifier for detaching from parent. */
    public static final String NODE_ACTION_DETACH_PARENT = "detach-parent";
    /** Node action identifier for clearing attached native children. */
    public static final String NODE_ACTION_CLEAR_NATIVE_CHILDREN = "clear-native-children";
    /** Node action identifier for deleting a bone node. */
    public static final String NODE_ACTION_DELETE = "delete-bone";

    private static final double DEFAULT_BONE_LENGTH = 80.0;

    /** Host callbacks supplied by the plugin entrypoint. */
    public interface HostCallbacks {
        /**
         * Upserts a rig in memory, syncs trees/overlay, and persists sidecar JSON.
         *
         * @param rig updated rig
         */
        void upsertRig(VirtualBoneRig rig);

        /**
         * Persists rigs for {@code modelGuid}.
         *
         * @param modelGuid owning model GUID
         */
        void persistModelRigs(String modelGuid);

        /**
         * Bakes the rig to WarpDeformers.
         *
         * @param rig target rig
         */
        void bakeRigToWarpDeformers(VirtualBoneRig rig);

        /**
         * Compiles the rig to native objects.
         *
         * @param rig target rig
         */
        void compileRigToNativeObjects(VirtualBoneRig rig);

        /**
         * Creates a backing WarpDeformer if supported by the host.
         *
         * @param displayName display name
         * @param backingDeformerId backing deformer id
         */
        void createBackingWarpDeformerIfSupported(String displayName, String backingDeformerId);

        /**
         * Emits a user status notification.
         *
         * @param severity severity level
         * @param message localized message
         */
        void notifyStatus(String severity, String message);

        /**
         * Requests user confirmation before executing a destructive operation.
         *
         * @param dialogId stable dialog identifier
         * @param title localized dialog title
         * @param body localized dialog message body
         * @return {@code true} only when the user explicitly confirmed
         */
        boolean confirmDialog(String dialogId, String title, String body);

        /**
         * Builds the Inspector panel view for the selected bone.
         *
         * @param rig owning rig
         * @param bone selected bone
         * @return panel view
         */
        PanelView buildInspectorView(VirtualBoneRig rig, BoneDefinition bone);

        /**
         * Binds currently selected native targets to {@code bone} in {@code rig}.
         *
         * @param modelGuid owning model GUID
         * @param rig owning virtual bone rig
         * @param bone target bone
         */
        void bindSelectedTargetsToBone(String modelGuid, VirtualBoneRig rig, BoneDefinition bone);

        /**
         * Handles an Inspector mutation action on the rig/bone, including any validation warning.
         *
         * @param rig owning rig
         * @param bone selected bone
         * @param actionId inspector action id
         * @param event optional UI action event
         */
        void handleInspectorMutation(
                VirtualBoneRig rig, BoneDefinition bone, String actionId, Optional<UiActionEvent> event);

        /**
         * Returns the Inspector action id for detaching parent.
         *
         * @return action id
         */
        String inspectorActionDetachParent();

        /**
         * Returns the Inspector action id for clearing attached native children.
         *
         * @return action id
         */
        String inspectorActionClearNativeChildren();

        /**
         * Returns the Inspector action id for baking.
         *
         * @return action id
         */
        String inspectorActionBake();

        /**
         * Returns the Inspector action id for compiling.
         *
         * @return action id
         */
        String inspectorActionCompile();

        /**
         * Returns the Inspector action id for resetting pose.
         *
         * @return action id
         */
        String inspectorActionReset();

        /**
         * Resolves the icon for a Parts tree status.
         *
         * @param status parts tree status
         * @return raster image icon
         */
        UiRasterImage partsIcon(PartsTreeCustomObjectStatus status);

        /**
         * Resolves the icon for a Deformer tree status.
         *
         * @param status deformer tree status
         * @return raster image icon
         */
        UiRasterImage deformerIcon(DeformerTreeCustomObjectStatus status);
    }

    private final String customTypeId;
    private final PluginLocalization i18n;
    private final VirtualBoneSessionState state;
    private final PartsTreeCustomObjectRegistry partsTreeRegistry;
    private final DeformerTreeCustomObjectRegistry deformerTreeRegistry;
    private final HostCallbacks host;

    /**
     * Creates a new tree coordinator.
     *
     * @param customTypeId custom object type identifier
     * @param i18n plugin localization
     * @param state session state store
     * @param partsTreeRegistry optional Parts tree registry
     * @param deformerTreeRegistry optional Deformer tree registry
     * @param host host callbacks
     */
    public VirtualBoneTreeCoordinator(
            final String customTypeId,
            final PluginLocalization i18n,
            final VirtualBoneSessionState state,
            final PartsTreeCustomObjectRegistry partsTreeRegistry,
            final DeformerTreeCustomObjectRegistry deformerTreeRegistry,
            final HostCallbacks host) {
        this.customTypeId = Objects.requireNonNull(customTypeId, "customTypeId");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.state = Objects.requireNonNull(state, "state");
        this.partsTreeRegistry = partsTreeRegistry;
        this.deformerTreeRegistry = deformerTreeRegistry;
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Registers the Virtual Bone custom object type in the Parts tree registry if available.
     *
     * @return registration handle if registered
     */
    public Optional<Registration> registerPartsTreeType() {
        if (partsTreeRegistry == null || !partsTreeRegistry.isAvailable()) {
            return Optional.empty();
        }
        final List<PartsTreeCustomObjectAction> actions = List.of(
                PartsTreeCustomObjectAction.item(NODE_ACTION_CREATE_CHILD, i18n.text("action.create_child_bone")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_EDIT, i18n.text("action.edit_bone")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_BIND_TARGET, i18n.text("action.bind_target")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_ADD_IK, i18n.text("action.add_ik_constraint")),
                PartsTreeCustomObjectAction.item(
                        NODE_ACTION_ADD_TRANSFORM, i18n.text("action.add_transform_constraint")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_CONFIGURE_PHYSICS, i18n.text("action.configure_physics")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_BAKE_WARP, i18n.text("action.bake_to_warp")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_COMPILE_NATIVE, i18n.text("action.compile_native")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_RESET_POSE, i18n.text("action.reset_pose")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_TOGGLE_ENABLED, i18n.text("action.toggle_enabled")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_DELETE, i18n.text("action.delete_bone")));
        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                customTypeId,
                i18n.text("type.virtual_bone"),
                Optional.of(host.partsIcon(PartsTreeCustomObjectStatus.ACTIVE)),
                actions,
                new BonePartsTreeHandler());
        return Optional.of(partsTreeRegistry.registerType(type));
    }

    /**
     * Registers the Virtual Bone custom object type in the Deformer tree registry if available.
     *
     * @return registration handle if registered
     */
    public Optional<Registration> registerDeformerTreeType() {
        if (deformerTreeRegistry == null || !deformerTreeRegistry.isAvailable()) {
            return Optional.empty();
        }
        final List<DeformerTreeCustomObjectAction> actions = List.of(
                DeformerTreeCustomObjectAction.item(NODE_ACTION_CREATE_CHILD, i18n.text("action.create_child_bone")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_EDIT, i18n.text("action.edit_bone")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_BIND_TARGET, i18n.text("action.bind_target")),
                DeformerTreeCustomObjectAction.separatedItem(
                        NODE_ACTION_DETACH_PARENT, i18n.text("action.detach_parent")),
                DeformerTreeCustomObjectAction.item(
                        NODE_ACTION_CLEAR_NATIVE_CHILDREN, i18n.text("action.clear_native_children")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_ADD_IK, i18n.text("action.add_ik_constraint")),
                DeformerTreeCustomObjectAction.item(
                        NODE_ACTION_ADD_TRANSFORM, i18n.text("action.add_transform_constraint")),
                DeformerTreeCustomObjectAction.item(
                        NODE_ACTION_CONFIGURE_PHYSICS, i18n.text("action.configure_physics")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_BAKE_WARP, i18n.text("action.bake_to_warp")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_COMPILE_NATIVE, i18n.text("action.compile_native")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_RESET_POSE, i18n.text("action.reset_pose")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_TOGGLE_ENABLED, i18n.text("action.toggle_enabled")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_DELETE, i18n.text("action.delete_bone")));
        final DeformerTreeCustomObjectType type = new DeformerTreeCustomObjectType(
                customTypeId,
                i18n.text("type.virtual_bone"),
                Optional.of(host.deformerIcon(DeformerTreeCustomObjectStatus.ACTIVE)),
                actions,
                new BoneDeformerTreeHandler());
        return Optional.of(deformerTreeRegistry.registerType(type));
    }

    /**
     * Creates a new default virtual bone rig for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     */
    public void createNewRig(final String modelGuid) {
        final String rigId = "rig_" + UUID.randomUUID().toString().substring(0, 8);
        final String backingDeformerId = BoneDeformerIdentity.forRig(rigId);
        host.createBackingWarpDeformerIfSupported("RootBone", backingDeformerId);
        final BoneDefinition rootBone = new BoneDefinition(
                "bone_root",
                "RootBone",
                Optional.empty(),
                DEFAULT_BONE_LENGTH,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(backingDeformerId),
                Optional.empty(),
                List.of(),
                Optional.of(backingDeformerId));
        final VirtualBoneRig rig = new VirtualBoneRig(
                rigId,
                modelGuid,
                "VirtualBoneRig",
                Optional.empty(),
                List.of(rootBone),
                List.of(),
                List.of(),
                List.of(),
                List.of(WarpBindingDefinition.defaults(backingDeformerId, backingDeformerId)),
                List.of(),
                true);
        host.upsertRig(rig);
        host.notifyStatus("INFO", i18n.format("status.created", rig.displayName()));
    }

    /**
     * Synchronizes Parts tree nodes and Deformer tree nodes for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     */
    public void syncTrees(final String modelGuid) {
        final Map<String, VirtualBoneRig> modelRigs = state.rigMapForModel(modelGuid);
        if (partsTreeRegistry != null && partsTreeRegistry.isAvailable()) {
            for (final VirtualBoneRig rig : modelRigs.values()) {
                final List<String> linkedTargets = rig.warpBindings().stream()
                        .map(wb -> wb.warpDeformerGuid().isBlank() ? wb.warpDeformerId() : wb.warpDeformerGuid())
                        .toList();
                final PartsTreeCustomObjectStatus status =
                        rig.enabled() ? PartsTreeCustomObjectStatus.ACTIVE : PartsTreeCustomObjectStatus.PAUSED;
                for (final BoneDefinition bone : rig.bones()) {
                    final String nodeId = VirtualBoneSessionState.encodeNodeId(rig.rigId(), bone.boneId());
                    final List<String> targets = mergeLinkedTargets(bone, linkedTargets);
                    final PartsTreeCustomObject customObject = PartsTreeCustomObject.builder(
                                    modelGuid, nodeId, customTypeId, bone.name())
                            .parentPartId(rig.parentPartId())
                            .status(status)
                            .statusBadge(badgeForBone(rig, bone))
                            .tooltip(tooltipForBone(rig, bone))
                            .visible(bone.visible())
                            .locked(bone.locked())
                            .iconOverride(Optional.of(host.partsIcon(status)))
                            .linkedTargetGuids(targets)
                            .build();
                    partsTreeRegistry.upsertObject(customObject);
                }
            }
        }
        if (deformerTreeRegistry != null && deformerTreeRegistry.isAvailable()) {
            for (final VirtualBoneRig rig : modelRigs.values()) {
                final List<String> linkedTargets = rig.warpBindings().stream()
                        .map(wb -> wb.warpDeformerGuid().isBlank() ? wb.warpDeformerId() : wb.warpDeformerGuid())
                        .toList();
                final DeformerTreeCustomObjectStatus status =
                        rig.enabled() ? DeformerTreeCustomObjectStatus.ACTIVE : DeformerTreeCustomObjectStatus.PAUSED;
                for (final BoneDefinition bone : rig.bones()) {
                    final String nodeId = VirtualBoneSessionState.encodeNodeId(rig.rigId(), bone.boneId());
                    final Optional<String> parentObjectId = bone.parentBoneId()
                            .map(parentBoneId -> VirtualBoneSessionState.encodeNodeId(rig.rigId(), parentBoneId));
                    final Optional<String> parentNativeGuid =
                            parentObjectId.isPresent() ? Optional.empty() : bone.parentNativeDeformerGuid();
                    final List<String> targets = mergeLinkedTargets(bone, linkedTargets);
                    final DeformerTreeCustomObject customObject = DeformerTreeCustomObject.builder(
                                    modelGuid, nodeId, customTypeId, bone.name())
                            .parentObjectId(parentObjectId)
                            .parentNativeDeformerGuid(parentNativeGuid)
                            .childNativeObjectGuids(bone.childNativeObjectGuids())
                            .status(status)
                            .statusBadge(badgeForBone(rig, bone))
                            .tooltip(tooltipForBone(rig, bone))
                            .visible(bone.visible())
                            .locked(bone.locked())
                            .iconOverride(Optional.of(host.deformerIcon(status)))
                            .linkedTargetGuids(targets)
                            .build();
                    deformerTreeRegistry.upsertObject(customObject);
                }
            }
        }
    }

    /**
     * Removes synthetic tree objects for the given unloaded rigs.
     *
     * @param modelGuid owning model GUID
     * @param removedRigs unloaded rigs
     */
    public void removeTreeNodes(final String modelGuid, final List<VirtualBoneRig> removedRigs) {
        for (final VirtualBoneRig rig : removedRigs) {
            for (final BoneDefinition bone : rig.bones()) {
                final String nodeId = VirtualBoneSessionState.encodeNodeId(rig.rigId(), bone.boneId());
                if (partsTreeRegistry != null) {
                    partsTreeRegistry.removeObject(modelGuid, nodeId);
                }
                if (deformerTreeRegistry != null) {
                    deformerTreeRegistry.removeObject(modelGuid, nodeId);
                }
            }
        }
    }

    private final class BonePartsTreeHandler implements PartsTreeCustomObjectHandler {

        @Override
        public void onSelected(final PartsTreeCustomObject object) {
            state.updateSelectedBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onVisibilityToggled(final PartsTreeCustomObject object, final boolean visible) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withVisible(visible));
        }

        @Override
        public void onLockToggled(final PartsTreeCustomObject object, final boolean locked) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withLocked(locked));
        }

        @Override
        public void onReparentRequested(final PartsTreeCustomObject object, final Optional<PartId> targetPartId) {
            state.lookupRigAndBone(object.modelGuid(), object.objectId())
                    .ifPresent(pair -> host.upsertRig(pair.rig().withParentPartId(targetPartId)));
        }

        @Override
        public void onDeleteRequested(final PartsTreeCustomObject object) {
            deleteBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onAction(final PartsTreeCustomObject object, final String actionId) {
            handleBoneAction(object.modelGuid(), object.objectId(), actionId);
        }

        @Override
        public Optional<PanelView> buildInspectorView(final PartsTreeCustomObject object) {
            return state.lookupRigAndBone(object.modelGuid(), object.objectId())
                    .map(pair -> host.buildInspectorView(pair.rig(), pair.bone()));
        }

        @Override
        public void onInspectorAction(
                final PartsTreeCustomObject object, final String actionId, final Optional<UiActionEvent> event) {
            handleBoneInspectorAction(object.modelGuid(), object.objectId(), actionId, event);
        }
    }

    private final class BoneDeformerTreeHandler implements DeformerTreeCustomObjectHandler {

        @Override
        public void onSelected(final DeformerTreeCustomObject object) {
            state.updateSelectedBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onVisibilityToggled(final DeformerTreeCustomObject object, final boolean visible) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withVisible(visible));
        }

        @Override
        public void onLockToggled(final DeformerTreeCustomObject object, final boolean locked) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withLocked(locked));
        }

        @Override
        public void onReparentRequested(final DeformerTreeCustomObject object, final DeformerTreeParentTarget target) {
            reparentBoneInDeformerTree(object.modelGuid(), object.objectId(), target);
        }

        @Override
        public void onNativeChildAttachRequested(
                final DeformerTreeCustomObject parentObject, final String nativeObjectGuid) {
            attachNativeChildToBone(parentObject.modelGuid(), parentObject.objectId(), nativeObjectGuid);
        }

        @Override
        public void onDeleteRequested(final DeformerTreeCustomObject object) {
            deleteBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onAction(final DeformerTreeCustomObject object, final String actionId) {
            handleBoneAction(object.modelGuid(), object.objectId(), actionId);
        }

        @Override
        public Optional<PanelView> buildInspectorView(final DeformerTreeCustomObject object) {
            return state.lookupRigAndBone(object.modelGuid(), object.objectId())
                    .map(pair -> host.buildInspectorView(pair.rig(), pair.bone()));
        }

        @Override
        public void onInspectorAction(
                final DeformerTreeCustomObject object, final String actionId, final Optional<UiActionEvent> event) {
            handleBoneInspectorAction(object.modelGuid(), object.objectId(), actionId, event);
        }
    }

    private void handleBoneAction(final String modelGuid, final String objectId, final String actionId) {
        state.lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            switch (actionId) {
                case NODE_ACTION_CREATE_CHILD -> addChildBone(pair.rig(), pair.bone());
                case NODE_ACTION_EDIT -> editBoneTransform(modelGuid, objectId, pair.bone());
                case NODE_ACTION_BIND_TARGET -> host.bindSelectedTargetsToBone(modelGuid, pair.rig(), pair.bone());
                case NODE_ACTION_ADD_IK -> addIkConstraint(pair.rig(), pair.bone());
                case NODE_ACTION_ADD_TRANSFORM -> addTransformConstraint(pair.rig(), pair.bone());
                case NODE_ACTION_CONFIGURE_PHYSICS -> enablePhysicsOnBone(pair.rig(), pair.bone());
                case NODE_ACTION_BAKE_WARP -> host.bakeRigToWarpDeformers(pair.rig());
                case NODE_ACTION_COMPILE_NATIVE -> host.compileRigToNativeObjects(pair.rig());
                case NODE_ACTION_RESET_POSE -> resetRigPose(pair.rig());
                case NODE_ACTION_TOGGLE_ENABLED ->
                    host.upsertRig(pair.rig().withEnabled(!pair.rig().enabled()));
                case NODE_ACTION_DETACH_PARENT ->
                    reparentBoneInDeformerTree(modelGuid, objectId, DeformerTreeParentTarget.root());
                case NODE_ACTION_CLEAR_NATIVE_CHILDREN -> clearNativeChildren(modelGuid, objectId);
                case NODE_ACTION_DELETE -> deleteBoneNode(modelGuid, objectId);
                default -> {}
            }
        });
    }

    private void handleBoneInspectorAction(
            final String modelGuid, final String objectId, final String actionId, final Optional<UiActionEvent> event) {
        state.lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            if (host.inspectorActionDetachParent().equals(actionId)) {
                reparentBoneInDeformerTree(modelGuid, objectId, DeformerTreeParentTarget.root());
            } else if (host.inspectorActionClearNativeChildren().equals(actionId)) {
                clearNativeChildren(modelGuid, objectId);
            } else if (host.inspectorActionBake().equals(actionId)) {
                host.bakeRigToWarpDeformers(pair.rig());
            } else if (host.inspectorActionCompile().equals(actionId)) {
                host.compileRigToNativeObjects(pair.rig());
            } else if (host.inspectorActionReset().equals(actionId)) {
                resetRigPose(pair.rig());
            } else {
                host.handleInspectorMutation(pair.rig(), pair.bone(), actionId, event);
            }
        });
    }

    private void editBoneTransform(final String modelGuid, final String objectId, final BoneDefinition bone) {
        state.updateSelectedBoneNode(modelGuid, objectId);
        if (bone.locked()) {
            host.notifyStatus("WARNING", i18n.format("status.edit_bone_locked", bone.name()));
        } else {
            host.notifyStatus("INFO", i18n.format("status.edit_bone_ready", bone.name()));
        }
    }

    private void reparentBoneInDeformerTree(
            final String modelGuid, final String objectId, final DeformerTreeParentTarget target) {
        if (target == null) {
            return;
        }
        state.lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            if (target instanceof DeformerTreeParentTarget.Root) {
                mutateBone(
                        modelGuid,
                        objectId,
                        b -> b.withParentBoneId(Optional.empty()).withParentNativeDeformerGuid(Optional.empty()));
            } else if (target instanceof DeformerTreeParentTarget.NativeObject nativeTarget) {
                final String nativeGuid = nativeTarget.guid();
                mutateBone(modelGuid, objectId, b -> {
                    final List<String> filteredChildren = b.childNativeObjectGuids().stream()
                            .filter(g -> !g.equals(nativeGuid))
                            .toList();
                    return b.withParentBoneId(Optional.empty())
                            .withParentNativeDeformerGuid(Optional.of(nativeGuid))
                            .withChildNativeObjectGuids(filteredChildren);
                });
            } else if (target instanceof DeformerTreeParentTarget.CustomObject customTarget) {
                final Optional<String> targetRigId = VirtualBoneSessionState.decodeRigId(customTarget.objectId());
                final Optional<String> targetBoneId = VirtualBoneSessionState.decodeBoneId(customTarget.objectId());
                if (targetRigId.isEmpty()
                        || targetBoneId.isEmpty()
                        || !targetRigId.get().equals(pair.rig().rigId())) {
                    return;
                }
                final String newParentBoneId = targetBoneId.get();
                if (newParentBoneId.equals(pair.bone().boneId())
                        || isDescendantBone(pair.rig(), pair.bone().boneId(), newParentBoneId)) {
                    return;
                }
                mutateBone(
                        modelGuid,
                        objectId,
                        b -> b.withParentBoneId(Optional.of(newParentBoneId))
                                .withParentNativeDeformerGuid(Optional.empty()));
            }
        });
    }

    private void attachNativeChildToBone(
            final String modelGuid, final String parentObjectId, final String nativeObjectGuid) {
        if (nativeObjectGuid == null || nativeObjectGuid.isBlank()) {
            return;
        }
        state.lookupRigAndBone(modelGuid, parentObjectId).ifPresent(pair -> {
            if (hasAncestorNativeParent(pair.rig(), pair.bone(), nativeObjectGuid)) {
                return;
            }
            final Map<String, VirtualBoneRig> modelRigs = state.rigMapForModel(modelGuid);
            for (final VirtualBoneRig otherRig : List.copyOf(modelRigs.values())) {
                if (otherRig.rigId().equals(pair.rig().rigId())) {
                    continue;
                }
                boolean changed = false;
                final List<BoneDefinition> updatedOtherBones =
                        new ArrayList<>(otherRig.bones().size());
                for (final BoneDefinition otherBone : otherRig.bones()) {
                    if (otherBone.childNativeObjectGuids().contains(nativeObjectGuid)) {
                        changed = true;
                        updatedOtherBones.add(
                                otherBone.withChildNativeObjectGuids(otherBone.childNativeObjectGuids().stream()
                                        .filter(g -> !g.equals(nativeObjectGuid))
                                        .toList()));
                    } else {
                        updatedOtherBones.add(otherBone);
                    }
                }
                if (changed) {
                    host.upsertRig(otherRig.withBones(updatedOtherBones));
                }
            }
            final List<BoneDefinition> updatedBones =
                    new ArrayList<>(pair.rig().bones().size());
            for (final BoneDefinition b : pair.rig().bones()) {
                if (b.boneId().equals(pair.bone().boneId())) {
                    if (b.childNativeObjectGuids().contains(nativeObjectGuid)) {
                        updatedBones.add(b);
                    } else {
                        final List<String> nextChildren = new ArrayList<>(b.childNativeObjectGuids());
                        nextChildren.add(nativeObjectGuid);
                        updatedBones.add(b.withChildNativeObjectGuids(nextChildren));
                    }
                } else if (b.childNativeObjectGuids().contains(nativeObjectGuid)) {
                    updatedBones.add(b.withChildNativeObjectGuids(b.childNativeObjectGuids().stream()
                            .filter(g -> !g.equals(nativeObjectGuid))
                            .toList()));
                } else {
                    updatedBones.add(b);
                }
            }
            host.upsertRig(pair.rig().withBones(updatedBones));
        });
    }

    private static boolean isDescendantBone(
            final VirtualBoneRig rig, final String ancestorBoneId, final String candidateBoneId) {
        String cursor = candidateBoneId;
        for (int depth = 0; depth < rig.bones().size() + 1 && cursor != null; depth++) {
            final Optional<BoneDefinition> found = rig.findBone(cursor);
            if (found.isEmpty()) {
                return false;
            }
            final Optional<String> parent = found.get().parentBoneId();
            if (parent.isEmpty()) {
                return false;
            }
            if (ancestorBoneId.equals(parent.get())) {
                return true;
            }
            cursor = parent.get();
        }
        return true;
    }

    private static boolean hasAncestorNativeParent(
            final VirtualBoneRig rig, final BoneDefinition startBone, final String nativeGuid) {
        BoneDefinition cursor = startBone;
        for (int depth = 0; depth < rig.bones().size() + 1 && cursor != null; depth++) {
            if (cursor.parentNativeDeformerGuid().filter(nativeGuid::equals).isPresent()) {
                return true;
            }
            final Optional<String> parentBoneId = cursor.parentBoneId();
            if (parentBoneId.isEmpty()) {
                return false;
            }
            cursor = rig.findBone(parentBoneId.get()).orElse(null);
        }
        return false;
    }

    private void addChildBone(final VirtualBoneRig rig, final BoneDefinition parent) {
        final String childId = "bone_" + UUID.randomUUID().toString().substring(0, 6);
        final String backingDeformerId = BoneDeformerIdentity.forRigBone(rig.rigId(), childId);
        final BoneDefinition child = new BoneDefinition(
                childId,
                parent.name() + "_Child",
                Optional.of(parent.boneId()),
                Math.max(20.0, parent.length() * 0.8),
                new BoneTransform(parent.length(), 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(backingDeformerId),
                Optional.empty(),
                List.of(),
                Optional.of(backingDeformerId));
        final List<BoneDefinition> bones = new ArrayList<>(rig.bones());
        bones.add(child);
        host.upsertRig(rig.withBones(bones));
    }

    private void addIkConstraint(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String parentBoneId = bone.parentBoneId().orElse(bone.boneId());
        final Optional<String> childBoneId =
                bone.parentBoneId().isPresent() ? Optional.of(bone.boneId()) : Optional.empty();
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik_" + UUID.randomUUID().toString().substring(0, 6),
                bone.name() + " IK",
                rig.ikConstraints().size(),
                parentBoneId,
                childBoneId,
                Optional.empty(),
                bone.restTransform().x() + bone.length(),
                bone.restTransform().y(),
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final List<IkConstraintDefinition> list = new ArrayList<>(rig.ikConstraints());
        list.add(ik);
        host.upsertRig(rig.withIkConstraints(list));
    }

    private void addTransformConstraint(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String targetBoneId = bone.parentBoneId().orElse(bone.boneId());
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc_" + UUID.randomUUID().toString().substring(0, 6),
                bone.name() + " Transform",
                rig.transformConstraints().size(),
                targetBoneId,
                List.of(bone.boneId()),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                1.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                false,
                false,
                true);
        final List<TransformConstraintDefinition> list = new ArrayList<>(rig.transformConstraints());
        list.add(tc);
        host.upsertRig(rig.withTransformConstraints(list));
    }

    private void enablePhysicsOnBone(final VirtualBoneRig rig, final BoneDefinition bone) {
        final boolean alreadyExists =
                rig.physicsConfigs().stream().anyMatch(p -> p.boneId().equals(bone.boneId()));
        if (alreadyExists) {
            host.notifyStatus("INFO", i18n.format("status.physics_already_enabled", bone.name()));
            return;
        }
        final List<SkeletalPhysicsConfig> list = new ArrayList<>(rig.physicsConfigs());
        list.add(SkeletalPhysicsConfig.defaults(
                "phys_" + UUID.randomUUID().toString().substring(0, 6), bone.name() + " 4-DOF", bone.boneId()));
        host.upsertRig(rig.withPhysicsConfigs(list));
    }

    private void clearNativeChildren(final String modelGuid, final String objectId) {
        state.lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            final int childCount = pair.bone().childNativeObjectGuids().size();
            if (childCount == 0) {
                return;
            }
            final boolean confirmed = host.confirmDialog(
                    "virtual-bone-deformer.confirm.clear-native-children",
                    i18n.text("dialog.clear_native_children.title"),
                    i18n.format("dialog.clear_native_children.body", pair.bone().name(), String.valueOf(childCount)));
            if (!confirmed) {
                return;
            }
            mutateBone(modelGuid, objectId, b -> b.withChildNativeObjectGuids(List.of()));
        });
    }

    private void resetRigPose(final VirtualBoneRig rig) {
        final List<BoneDefinition> resetBones = rig.bones().stream()
                .map(b -> b.withPoseTransform(BoneTransform.IDENTITY))
                .toList();
        state.resetPhysics(rig.modelGuid());
        host.upsertRig(rig.withBones(resetBones));
        host.notifyStatus("INFO", i18n.text("status.reset"));
    }

    private void deleteBoneNode(final String modelGuid, final String objectId) {
        state.lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            final boolean isLastBone = pair.rig().bones().size() <= 1;
            final boolean confirmed = isLastBone
                    ? host.confirmDialog(
                            "virtual-bone-deformer.confirm.delete-last-bone",
                            i18n.text("dialog.delete_last_bone.title"),
                            i18n.format(
                                    "dialog.delete_last_bone.body",
                                    pair.bone().name(),
                                    pair.rig().displayName()))
                    : host.confirmDialog(
                            "virtual-bone-deformer.confirm.delete-bone",
                            i18n.text("dialog.delete_bone.title"),
                            i18n.format("dialog.delete_bone.body", pair.bone().name()));
            if (!confirmed) {
                return;
            }
            final List<BoneDefinition> remaining = pair.rig().bones().stream()
                    .filter(b -> !b.boneId().equals(pair.bone().boneId()))
                    .map(b -> b.parentBoneId()
                                    .filter(pair.bone().boneId()::equals)
                                    .isPresent()
                            ? b.withParentBoneId(pair.bone().parentBoneId())
                            : b)
                    .toList();
            if (partsTreeRegistry != null && partsTreeRegistry.isAvailable()) {
                partsTreeRegistry.removeObject(modelGuid, objectId);
            }
            if (deformerTreeRegistry != null && deformerTreeRegistry.isAvailable()) {
                deformerTreeRegistry.removeObject(modelGuid, objectId);
            }
            if (remaining.isEmpty()) {
                state.removeRig(modelGuid, pair.rig().rigId());
                host.persistModelRigs(modelGuid);
            } else {
                host.upsertRig(pair.rig().withBones(remaining));
            }
            host.notifyStatus("INFO", i18n.format("status.deleted", pair.bone().name()));
        });
    }

    private void mutateBone(
            final String modelGuid, final String objectId, final UnaryOperator<BoneDefinition> mutator) {
        state.lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            final List<BoneDefinition> updated =
                    new ArrayList<>(pair.rig().bones().size());
            for (final BoneDefinition bone : pair.rig().bones()) {
                updated.add(bone.boneId().equals(pair.bone().boneId()) ? mutator.apply(bone) : bone);
            }
            host.upsertRig(pair.rig().withBones(updated));
        });
    }

    private static List<String> mergeLinkedTargets(final BoneDefinition bone, final List<String> rigWarpTargets) {
        final Set<String> merged = new LinkedHashSet<>();
        if (bone.linkedTargetGuids().isEmpty()) {
            merged.addAll(rigWarpTargets);
        } else {
            merged.addAll(bone.linkedTargetGuids());
        }
        bone.backingDeformerId().ifPresent(merged::add);
        return List.copyOf(merged);
    }

    private static String tooltipForBone(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String base = rig.displayName() + " / " + bone.name();
        return bone.backingDeformerId().map(id -> base + " [" + id + "]").orElse(base);
    }

    private static String badgeForBone(final VirtualBoneRig rig, final BoneDefinition bone) {
        final boolean hasIk = rig.ikConstraints().stream()
                .anyMatch(ik -> ik.enabled()
                        && (ik.parentBoneId().equals(bone.boneId())
                                || ik.childBoneId()
                                        .filter(bone.boneId()::equals)
                                        .isPresent()));
        final boolean hasPhysics =
                rig.physicsConfigs().stream().anyMatch(p -> p.boneId().equals(bone.boneId()) && p.enabled());
        if (hasIk && hasPhysics) {
            return "IK+4DOF";
        }
        if (hasIk) {
            return "IK";
        }
        if (hasPhysics) {
            return "4DOF";
        }
        return "FK";
    }
}
