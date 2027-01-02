package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletionStage;

/** Custom permission, validation, unwrapping, and semantic-lifecycle hooks invoked by generated Cubism entity wrappers. */
final class PermissionCheckedEntityHooks {

    private PermissionCheckedEntityHooks() {}

    static void setMaskIds(
            final PermissionCheckedFacadeSupport facade, final Alias delegate, final List<ArtMeshId> ids) {
        facade.requireModelWrite("alias.setMaskIds");
        final List<ArtMeshId> copy = List.copyOf(Objects.requireNonNull(ids, "ids"));
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ALIAS_PROPERTIES, delegate.id().value(), () -> delegate.setMaskIds(copy));
    }

    static void createOpacityMorphKeyform(
            final PermissionCheckedFacadeSupport facade,
            final RotationDeformer rotation,
            final ParameterId parameterId,
            final float keyValue,
            final float absoluteOpacity) {
        facade.requireModelWrite("rotationDeformer.createOpacityMorphKeyform");
        if (Objects.requireNonNull(parameterId, "parameterId").value().isBlank()
                || !Float.isFinite(keyValue)
                || !Float.isFinite(absoluteOpacity)
                || absoluteOpacity < 0f
                || absoluteOpacity > 1f) throw new IllegalArgumentException("invalid Rotation opacity morph key");
        facade.runSemantic(
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
                rotation.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                rotation::morphSnapshot,
                () -> rotation.createOpacityMorphKeyform(parameterId, keyValue, absoluteOpacity));
    }

    static void setColorComposition(
            final PermissionCheckedFacadeSupport facade, final Alias delegate, final ColorComposition composition) {
        facade.requireModelWrite("alias.setColorComposition");
        final ColorComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setColorComposition(checked));
    }

    static List<AnimationScene> scenes(final PermissionCheckedFacadeSupport facade, final AnimationDocument delegate) {
        facade.requireModelRead("model.animationDocument.scenes");
        return delegate.scenes().stream()
                .map(scene -> (AnimationScene) new PermissionCheckedAnimationScene(facade, scene))
                .toList();
    }

    static AnimationScene duplicateScene(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String sceneGuid,
            final String newName) {
        facade.requireModelWrite("model.animationDocument.duplicateScene");
        final String subject = sceneGuid != null && !sceneGuid.isBlank() ? sceneGuid : delegate.animationName();
        final AnimationScene duplicated = facade.runSemanticWithOutcome(
                CubismOperation.MANAGE_ANIMATION_SCENES, subject, () -> delegate.duplicateScene(sceneGuid, newName));
        return new PermissionCheckedAnimationScene(facade, duplicated);
    }

    static void reorderScene(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String sceneGuid,
            final int targetIndex) {
        facade.requireModelWrite("model.animationDocument.reorderScene");
        final String subject = sceneGuid != null && !sceneGuid.isBlank() ? sceneGuid : delegate.animationName();
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_ANIMATION_SCENES, subject, () -> delegate.reorderScene(sceneGuid, targetIndex));
    }

    static void deleteScene(
            final PermissionCheckedFacadeSupport facade, final AnimationDocument delegate, final String sceneGuid) {
        facade.requireModelWrite("model.animationDocument.deleteScene");
        final String subject = sceneGuid != null && !sceneGuid.isBlank() ? sceneGuid : delegate.animationName();
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_ANIMATION_SCENES, subject, () -> delegate.deleteScene(sceneGuid));
    }

    static AnimationResourceEntry renameResource(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String resourceGuid,
            final String newName) {
        facade.requireModelWrite("model.animationDocument.renameResource");
        final String subject =
                resourceGuid != null && !resourceGuid.isBlank() ? resourceGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.renameResource(resourceGuid, newName));
    }

    static AnimationResourceEntry relinkResource(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String resourceGuid,
            final UserFileHandle file) {
        facade.requireModelWrite("model.animationDocument.relinkResource");
        facade.requireFileRead("model.animationDocument.relinkResource");
        final String subject =
                resourceGuid != null && !resourceGuid.isBlank() ? resourceGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> delegate.relinkResource(resourceGuid, file)));
    }

    static AnimationResourceGroup createResourceGroup(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String parentGroupGuid,
            final String name,
            final int index) {
        facade.requireModelWrite("model.animationDocument.createResourceGroup");
        final String subject =
                parentGroupGuid != null && !parentGroupGuid.isBlank() ? parentGroupGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.createResourceGroup(parentGroupGuid, name, index));
    }

    static AnimationResourceGroup renameResourceGroup(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String groupGuid,
            final String newName) {
        facade.requireModelWrite("model.animationDocument.renameResourceGroup");
        final String subject = groupGuid != null && !groupGuid.isBlank() ? groupGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.renameResourceGroup(groupGuid, newName));
    }

    static void moveResourceEntry(
            final PermissionCheckedFacadeSupport facade,
            final AnimationDocument delegate,
            final String entryGuid,
            final String targetGroupGuid,
            final int index) {
        facade.requireModelWrite("model.animationDocument.moveResourceEntry");
        final String subject = entryGuid != null && !entryGuid.isBlank() ? entryGuid : delegate.animationName();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.moveResourceEntry(entryGuid, targetGroupGuid, index));
    }

    static void removeResourceGroup(
            final PermissionCheckedFacadeSupport facade, final AnimationDocument delegate, final String groupGuid) {
        facade.requireModelWrite("model.animationDocument.removeResourceGroup");
        final String subject = groupGuid != null && !groupGuid.isBlank() ? groupGuid : delegate.animationName();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.removeResourceGroup(groupGuid));
    }

    static Optional<AnimationAttribute> timeRemappingAttribute(
            final PermissionCheckedFacadeSupport facade,
            final AnimationFormAnimation delegate,
            final String objectGuid,
            final AnimationFormScope scope) {
        facade.requireModelRead("model.animationForm.timeRemappingAttribute");
        return delegate.timeRemappingAttribute(objectGuid, scope)
                .map(attribute -> new PermissionCheckedAnimationAttribute(facade, attribute));
    }

    static List<AnimationFormObjectSnapshot> readObjectSnapshots(
            final PermissionCheckedFacadeSupport facade,
            final AnimationFormAnimation delegate,
            final Optional<AnimationFormScope> scope,
            final Optional<String> objectGuid,
            final Optional<Integer> sampleFrame) {
        facade.requireModelRead("model.animationForm.readObjectSnapshots");
        return delegate.readObjectSnapshots(scope, objectGuid, sampleFrame).stream()
                .map(snapshot -> new AnimationFormObjectSnapshot(
                        snapshot.track(),
                        snapshot.timeRemappingAttribute()
                                .map(attribute -> new PermissionCheckedAnimationAttribute(facade, attribute)),
                        snapshot.interpolatedFormState()))
                .toList();
    }

    static void setExpanded(
            final PermissionCheckedFacadeSupport facade,
            final AnimationParameterGroup delegate,
            final boolean expanded) {
        facade.requireModelWrite("model.animationParameterGroup.setExpanded");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.id(),
                () -> delegate.setExpanded(Boolean.valueOf(expanded)));
    }

    static void setFrameStepAttribute(
            final PermissionCheckedFacadeSupport facade,
            final AnimationParameterGroup delegate,
            final AnimationAttribute attribute) {
        facade.requireModelWrite("model.animationParameterGroup.setFrameStepAttribute");
        final AnimationAttribute unwrapped = unwrapAttribute(facade, attribute);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.id(),
                () -> delegate.setFrameStepAttribute(unwrapped));
    }

    static List<AnimationTrack> tracks(final PermissionCheckedFacadeSupport facade, final AnimationScene delegate) {
        facade.requireModelRead("model.animationScene.tracks");
        return delegate.tracks().stream()
                .map(track -> (AnimationTrack) new PermissionCheckedAnimationTrack(facade, track))
                .toList();
    }

    static AnimationTrack addTrack(
            final PermissionCheckedFacadeSupport facade,
            final AnimationScene delegate,
            final AnimationTrackKind kind,
            final String name,
            final AnimationTrackAssetBinding assetBinding) {
        facade.requireModelWrite("model.animationScene.addTrack");
        Objects.requireNonNull(assetBinding, "assetBinding");
        if (assetBinding instanceof AnimationTrackAssetBinding.FileAsset) {
            facade.requireFileRead("model.animationScene.addTrack");
        }
        final AnimationTrack added = facade.runSemanticWithOutcome(
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> delegate.addTrack(kind, name, assetBinding)));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    static AnimationSelectionRetimePlan planSelectionRetime(
            final PermissionCheckedFacadeSupport facade,
            final AnimationScene delegate,
            final AnimationSelectionRetimeRequest request) {
        facade.requireModelRead("model.animationScene.planSelectionRetime");
        final AnimationSelectionRetimeRequest checked = Objects.requireNonNull(request, "request");
        return delegate.planSelectionRetime(checked);
    }

    static AnimationBezierKeyPastePlan planBezierKeyPaste(
            final PermissionCheckedFacadeSupport facade,
            final AnimationScene delegate,
            final AnimationBezierKeyPasteRequest request) {
        facade.requireModelRead("model.animationScene.planBezierKeyPaste");
        final AnimationBezierKeyPasteRequest checked = Objects.requireNonNull(request, "request");
        return delegate.planBezierKeyPaste(checked);
    }

    static AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(
            final PermissionCheckedFacadeSupport facade,
            final AnimationScene delegate,
            final AnimationCyclicPhaseOffsetRequest request) {
        facade.requireModelRead("model.animationScene.planCyclicPhaseOffset");
        final AnimationCyclicPhaseOffsetRequest checked = Objects.requireNonNull(request, "request");
        return delegate.planCyclicPhaseOffset(checked);
    }

    static List<AnimationTrack> parameterControllerTracks(
            final PermissionCheckedFacadeSupport facade, final AnimationScene delegate) {
        facade.requireModelRead("model.animationScene.parameterControllerTracks");
        return delegate.parameterControllerTracks().stream()
                .map(track -> (AnimationTrack) new PermissionCheckedAnimationTrack(facade, track))
                .toList();
    }

    static List<AnimationTrack> children(final PermissionCheckedFacadeSupport facade, final AnimationTrack delegate) {
        facade.requireModelRead("model.animationTrack.children");
        return delegate.children().stream()
                .map(child -> (AnimationTrack) new PermissionCheckedAnimationTrack(facade, child))
                .toList();
    }

    static List<AnimationAttribute> attributes(
            final PermissionCheckedFacadeSupport facade, final AnimationTrack delegate) {
        facade.requireModelRead("model.animationTrack.attributes");
        return delegate.attributes().stream()
                .map(attribute -> (AnimationAttribute) new PermissionCheckedAnimationAttribute(facade, attribute))
                .toList();
    }

    static AnimationTrack addChildTrack(
            final PermissionCheckedFacadeSupport facade,
            final AnimationTrack delegate,
            final AnimationTrackKind kind,
            final String name,
            final AnimationTrackAssetBinding assetBinding) {
        facade.requireModelWrite("model.animationTrack.addChildTrack");
        Objects.requireNonNull(assetBinding, "assetBinding");
        if (assetBinding instanceof AnimationTrackAssetBinding.FileAsset) {
            facade.requireFileRead("model.animationTrack.addChildTrack");
        }
        final AnimationTrack added = facade.runSemanticWithOutcome(
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> delegate.addChildTrack(kind, name, assetBinding)));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    static void bindAsset(
            final PermissionCheckedFacadeSupport facade,
            final AnimationTrack delegate,
            final AnimationTrackAssetBinding assetBinding) {
        facade.requireModelWrite("model.animationTrack.bindAsset");
        Objects.requireNonNull(assetBinding, "assetBinding");
        if (assetBinding instanceof AnimationTrackAssetBinding.FileAsset) {
            facade.requireFileRead("model.animationTrack.bindAsset");
        }
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> EditorTrackAssetGrantBridge.runWithCallerPlugin(
                        facade.pluginId(), () -> delegate.bindAsset(assetBinding)));
    }

    static CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final PermissionCheckedFacadeSupport facade,
            final AnimationTrack delegate,
            final MotionSyncSettings.UserFileTrackBakeRequest request) {
        facade.requireModelWrite("model.animationTrack.bakeMotionSyncAsync");
        facade.requireFileRead("model.animationTrack.bakeMotionSyncAsync");
        final MotionSyncSettings.TrackBakeRequest bakeRequest = resolveUserFileTrackBakeRequest(facade, request);
        return facade.runSemanticAsyncWithOutcome(
                CubismOperation.BAKE_MOTION_SYNC, delegate.guid(), () -> delegate.bakeMotionSyncAsync(bakeRequest));
    }

    static Optional<ParameterControllers> parameterControllers(
            final PermissionCheckedFacadeSupport facade, final AnimationTrack delegate) {
        facade.requireModelRead("model.animationTrack.parameterControllers");
        return delegate.parameterControllers()
                .map(controllers -> new PermissionCheckedParameterControllers(facade, delegate.guid(), controllers));
    }

    static Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect(
            final PermissionCheckedFacadeSupport facade, final AnimationTrack delegate) {
        facade.requireModelRead("model.animationTrack.paramCtrlGroupsEffect");
        return delegate.paramCtrlGroupsEffect().map(effect -> {
            final List<AnimationParamCtrlGroupsEffect.Group> wrappedGroups = effect.groups().stream()
                    .map(group -> new AnimationParamCtrlGroupsEffect.Group(
                            group.headControllerGuid(),
                            group.controllerGuids(),
                            group.expanded(),
                            group.blendAttribute().map(attr -> new PermissionCheckedAnimationAttribute(facade, attr))))
                    .toList();
            final List<AnimationAttribute> wrappedAttrs = effect.markerAttributes().stream()
                    .map(attr -> (AnimationAttribute) new PermissionCheckedAnimationAttribute(facade, attr))
                    .toList();
            return new AnimationParamCtrlGroupsEffect(effect.active(), effect.name(), wrappedGroups, wrappedAttrs);
        });
    }

    static List<AnimationParameterGroup> parameterGroups(
            final PermissionCheckedFacadeSupport facade, final AnimationTrack delegate) {
        facade.requireModelRead("model.animationTrack.parameterGroups");
        return delegate.parameterGroups().stream()
                .map(group -> (AnimationParameterGroup) new PermissionCheckedAnimationParameterGroup(facade, group))
                .toList();
    }

    static void setVisualFrameStepAttribute(
            final PermissionCheckedFacadeSupport facade,
            final AnimationTrack delegate,
            final AnimationAttribute attribute) {
        facade.requireModelWrite("model.animationTrack.setVisualFrameStepAttribute");
        final AnimationAttribute unwrapped = unwrapAttribute(facade, attribute);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setVisualFrameStepAttribute(unwrapped));
    }

    static void setControlPoints(
            final PermissionCheckedFacadeSupport facade,
            final ArtPath delegate,
            final List<ArtPathPoint> controlPoints) {
        facade.requireModelWrite("artPath.setControlPoints");
        final List<ArtPathPoint> copy = List.copyOf(Objects.requireNonNull(controlPoints, "controlPoints"));
        facade.runSemantic(
                CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                delegate.id().value(),
                delegate::controlPoints,
                () -> delegate.setControlPoints(copy));
    }

    static void setDivNum(final PermissionCheckedFacadeSupport facade, final ArtPath delegate, final int divNum) {
        facade.requireModelWrite("artPath.setDivNum");
        if (divNum < 1 || divNum > 200) {
            throw new IllegalArgumentException("divNum must be in [1, 200], got: " + divNum);
        }
        facade.runSemantic(
                CubismOperation.SET_ART_PATH_DIV_NUM,
                delegate.id().value(),
                delegate::divNum,
                () -> delegate.setDivNum(divNum));
    }

    static void setClippingMaskIds(
            final PermissionCheckedFacadeSupport facade, final ArtPath delegate, final List<ArtMeshId> maskIds) {
        facade.requireModelWrite("artPath.setClippingMaskIds");
        final List<ArtMeshId> copy = List.copyOf(Objects.requireNonNull(maskIds, "maskIds"));
        facade.runSemantic(
                CubismOperation.SET_ART_PATH_CLIPPING_MASKS,
                delegate.id().value(),
                delegate::clippingMaskIds,
                () -> delegate.setClippingMaskIds(copy));
    }

    static void setColorComposition(
            final PermissionCheckedFacadeSupport facade, final ArtPath delegate, final ColorComposition composition) {
        facade.requireModelWrite("artPath.setColorComposition");
        final ColorComposition target = Objects.requireNonNull(composition, "composition");
        if (target == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        facade.runSemantic(
                CubismOperation.SET_ART_PATH_COLOR_COMPOSITION,
                delegate.id().value(),
                delegate::blendMode,
                () -> delegate.setColorComposition(target));
    }

    static void setParent(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final ArtPath delegate,
            final Deformer parent,
            final int index) {
        facade.requireModelWrite("artPath.setParentDeformer");
        final Deformer unwrapped = PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    static void setParent(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final Deformer delegate,
            final Deformer parent,
            final int index) {
        facade.requireModelWrite("deformer.setParentDeformer");
        final Deformer unwrapped = PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    static void setParent(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final Drawable delegate,
            final Deformer parent,
            final int index) {
        facade.requireModelWrite("artMesh.setParentDeformer");
        final Deformer unwrapped = PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    static void setColorComposition(
            final PermissionCheckedFacadeSupport facade, final Drawable delegate, final ColorComposition composition) {
        facade.requireModelWrite("artMesh.setColorComposition");
        final ColorComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        final String targetId = delegate.id().value();
        facade.runEntityRenderingPropertyWrite(
                EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                EntityRenderingPropertyLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                targetId,
                () -> facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                        targetId,
                        () -> delegate.setColorComposition(checked)));
    }

    static void setAlphaComposition(
            final PermissionCheckedFacadeSupport facade, final Drawable delegate, final AlphaComposition composition) {
        facade.requireModelWrite("artMesh.setAlphaComposition");
        final AlphaComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == AlphaComposition.UNKNOWN) {
            throw new IllegalArgumentException("alpha composition must be a concrete mode");
        }
        final String targetId = delegate.id().value();
        facade.runEntityRenderingPropertyWrite(
                EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                EntityRenderingPropertyLifecycleEvent.Operation.SET_ALPHA_COMPOSITION,
                targetId,
                () -> facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                        targetId,
                        () -> delegate.setAlphaComposition(checked)));
    }

    static void updateDefinition(
            final PermissionCheckedFacadeSupport facade,
            final Parameter delegate,
            final ParameterDefinition definition) {
        facade.requireModelWrite("parameter.updateDefinition");
        final ParameterDefinition requested = Objects.requireNonNull(definition, "definition");
        facade.runSemanticComparingTo(
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                delegate.id().value(),
                () -> definitionState(delegate),
                definitionState(requested),
                () -> delegate.updateDefinition(requested));
    }

    static void updateDefinition(
            final PermissionCheckedFacadeSupport facade,
            final Parameter delegate,
            final ParameterDefinition definition,
            final ParameterMetadata metadata) {
        facade.requireModelWrite("parameter.updateDefinition");
        final ParameterDefinition requested = Objects.requireNonNull(definition, "definition");
        final ParameterMetadata requestedMetadata = Objects.requireNonNull(metadata, "metadata");
        facade.runSemanticComparingTo(
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                delegate.id().value(),
                () -> definitionStateWithMetadata(delegate, requestedMetadata),
                definitionStateWithMetadata(requested, requestedMetadata),
                () -> delegate.updateDefinition(requested, requestedMetadata));
    }

    static String upsertPoint(
            final PermissionCheckedFacadeSupport facade,
            final String subject,
            final ParameterControllers delegate,
            final ParameterControllers.PointSpec spec) {
        facade.requireModelWrite("model.parameterControllers.upsertPoint");
        final ParameterControllers.PointSpec checked = Objects.requireNonNull(spec, "spec");
        final String eventSubject = checked.pointGuid() != null
                ? checked.pointGuid()
                : checked.kind().name();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                eventSubject,
                () -> delegate.upsertPoint(checked));
    }

    static void upsertController(
            final PermissionCheckedFacadeSupport facade,
            final String subject,
            final ParameterControllers delegate,
            final ParameterControllers.ControllerSpec spec) {
        facade.requireModelWrite("model.parameterControllers.upsertController");
        final ParameterControllers.ControllerSpec checked = Objects.requireNonNull(spec, "spec");
        final String eventSubject = checked.controllerGuid() != null ? checked.controllerGuid() : checked.name();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                eventSubject,
                () -> delegate.upsertController(checked));
    }

    static void setShortName(
            final PermissionCheckedFacadeSupport facade, final Part delegate, final Optional<String> value) {
        facade.requireModelWrite("part.setShortName");
        final Optional<String> checked = Objects.requireNonNull(value, "value");
        if (checked.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("short name must not be blank");
        }
        final String targetId = delegate.id().value();
        facade.runEntityRenderingPropertyWrite(
                EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                EntityRenderingPropertyLifecycleEvent.Operation.SET_SHORT_NAME,
                targetId,
                () -> facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_PART_PROPERTIES, targetId, () -> delegate.setShortName(checked)));
    }

    static void setColorComposition(
            final PermissionCheckedFacadeSupport facade, final Part delegate, final ColorComposition composition) {
        facade.requireModelWrite("part.setColorComposition");
        final ColorComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        final String targetId = delegate.id().value();
        facade.runEntityRenderingPropertyWrite(
                EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                EntityRenderingPropertyLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                targetId,
                () -> facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_PART_COMPOSITING,
                        targetId,
                        () -> delegate.setColorComposition(checked)));
    }

    static String attributeSubjectId(final AnimationAttribute delegate) {
        final String guid = delegate.guid();
        return guid != null && !guid.isBlank() ? guid : delegate.id();
    }

    private static MotionSyncSettings.TrackBakeRequest resolveUserFileTrackBakeRequest(
            final PermissionCheckedFacadeSupport facade, final MotionSyncSettings.UserFileTrackBakeRequest request) {
        final MotionSyncSettings.UserFileTrackBakeRequest checked = Objects.requireNonNull(request, "request");
        final Path resolvedAudio = EditorTrackAssetGrantBridge.withCallerPlugin(
                facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(checked.audioFile()));
        if (resolvedAudio == null) {
            throw new IllegalArgumentException(
                    "Audio file grant is invalid, revoked, wrong mode, or not a readable regular file.");
        }
        return new MotionSyncSettings.TrackBakeRequest(
                resolvedAudio,
                checked.framesPerSecond(),
                checked.startFrame(),
                checked.options(),
                checked.commitToTrack());
    }

    private static List<?> definitionStateWithMetadata(final Parameter delegate, final ParameterMetadata metadata) {
        return List.of(
                delegate.id(),
                delegate.name(),
                delegate.type(),
                delegate.repeat(),
                delegate.getMinimumValue(),
                delegate.getDefaultValue(),
                delegate.getMaximumValue(),
                metadata.decimalPlaces().isPresent() ? delegate.decimalPlaces() : OptionalInt.empty(),
                metadata.description().isPresent() ? delegate.description() : Optional.empty());
    }

    private static List<?> definitionStateWithMetadata(
            final ParameterDefinition definition, final ParameterMetadata metadata) {
        return List.of(
                definition.id(),
                Optional.of(definition.name()),
                definition.type(),
                Optional.of(definition.repeat()),
                definition.minimumValue(),
                definition.defaultValue(),
                definition.maximumValue(),
                metadata.decimalPlaces(),
                metadata.description());
    }

    private static List<?> definitionState(final Parameter delegate) {
        return List.of(
                delegate.id(),
                delegate.name(),
                delegate.type(),
                delegate.repeat(),
                delegate.getMinimumValue(),
                delegate.getDefaultValue(),
                delegate.getMaximumValue());
    }

    private static List<?> definitionState(final ParameterDefinition definition) {
        return List.of(
                definition.id(),
                Optional.of(definition.name()),
                definition.type(),
                Optional.of(definition.repeat()),
                definition.minimumValue(),
                definition.defaultValue(),
                definition.maximumValue());
    }

    private static AnimationAttribute unwrapAttribute(
            final PermissionCheckedFacadeSupport facade, final AnimationAttribute attribute) {
        if (attribute instanceof PermissionCheckedAnimationAttribute checked) {
            if (checked.owner != facade.animationGraphOwner()) {
                throw new IllegalArgumentException(
                        "Animation attribute belongs to a different CubismModel permission facade.");
            }
            return checked.delegate;
        }
        return attribute;
    }
}
