package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import java.util.List;

/** Package-private delegate for permission-checked auto-rigging, preset, and canvas views. */
final class PermissionCheckedModelExtensionsDelegate {

    private final PermissionCheckedFacadeSupport facade;
    private final CubismModel delegate;

    PermissionCheckedModelExtensionsDelegate(final PermissionCheckedFacadeSupport facade, final CubismModel delegate) {
        this.facade = facade;
        this.delegate = delegate;
    }

    dev.turboism.sdk.cubism.model.AutoYure autoYure() {
        facade.requireModelRead("model.autoYure");
        final dev.turboism.sdk.cubism.model.AutoYure autoYure = delegate.autoYure();
        return new dev.turboism.sdk.cubism.model.AutoYure() {
            @Override
            public List<dev.turboism.sdk.cubism.model.AutoYureBinding> bindings() {
                facade.requireModelRead("model.autoYure.bindings");
                return autoYure.bindings();
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                facade.requireModelWrite("model.autoYure.applyBinding");
                final BindingSpec checked = java.util.Objects.requireNonNull(binding, "binding");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_AUTO_YURE_BINDING,
                        checked.deformerId().value() + ":"
                                + checked.parameterId().value(),
                        () -> autoYure.applyBinding(checked));
            }

            @Override
            public void removeBinding(
                    final dev.turboism.sdk.cubism.id.DeformerId deformerId,
                    final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
                facade.requireModelWrite("model.autoYure.removeBinding");
                final dev.turboism.sdk.cubism.id.DeformerId checkedDeformer =
                        java.util.Objects.requireNonNull(deformerId, "deformerId");
                final dev.turboism.sdk.cubism.id.ParameterId checkedParameter =
                        java.util.Objects.requireNonNull(parameterId, "parameterId");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_AUTO_YURE_BINDING,
                        checkedDeformer.value() + ":" + checkedParameter.value(),
                        () -> autoYure.removeBinding(checkedDeformer, checkedParameter));
            }
        };
    }

    dev.turboism.sdk.cubism.model.Rotate3D rotate3d() {
        facade.requireModelRead("model.rotate3d");
        final dev.turboism.sdk.cubism.model.Rotate3D rotate3d = delegate.rotate3d();
        return new dev.turboism.sdk.cubism.model.Rotate3D() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Rotate3DBinding> bindings() {
                facade.requireModelRead("model.rotate3d.bindings");
                return rotate3d.bindings();
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                facade.requireModelWrite("model.rotate3d.applyBinding");
                final BindingSpec checked = java.util.Objects.requireNonNull(binding, "binding");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_SETTINGS,
                        checked.targetId(),
                        () -> rotate3d.applyBinding(checked));
            }

            @Override
            public void removeBinding(final String targetId) {
                facade.requireModelWrite("model.rotate3d.removeBinding");
                final String checkedTarget = java.util.Objects.requireNonNull(targetId, "targetId");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_SETTINGS,
                        checkedTarget,
                        () -> rotate3d.removeBinding(checkedTarget));
            }
        };
    }

    dev.turboism.sdk.cubism.model.AutoFace autoFace() {
        facade.requireModelRead("model.autoFace");
        final dev.turboism.sdk.cubism.model.AutoFace autoFace = delegate.autoFace();
        return new dev.turboism.sdk.cubism.model.AutoFace() {
            @Override
            public dev.turboism.sdk.cubism.model.AutoFaceModelStatus modelStatus() {
                facade.requireModelRead("model.autoFace.modelStatus");
                return autoFace.modelStatus();
            }

            @Override
            public void generateDeformers(final dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest request) {
                facade.requireModelWrite("model.autoFace.generateDeformers");
                final dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_DEFORMERS, delegate.name(), () -> autoFace.generateDeformers(checked));
            }

            @Override
            public void generateMotion(final dev.turboism.sdk.cubism.model.AutoFaceMotionRequest request) {
                facade.requireModelWrite("model.autoFace.generateMotion");
                final dev.turboism.sdk.cubism.model.AutoFaceMotionRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_ANIMATION_SCENE,
                        delegate.name(),
                        () -> autoFace.generateMotion(checked));
            }

            @Override
            public dev.turboism.sdk.cubism.model.AutoFace.MotionSliderState motionSliders() {
                facade.requireModelRead("model.autoFace.motionSliders");
                return autoFace.motionSliders();
            }

            @Override
            public dev.turboism.sdk.cubism.model.AutoFace.MotionSliderState adjustMotionSliders(
                    final dev.turboism.sdk.cubism.model.AutoFace.MotionSliderAdjustmentRequest request) {
                facade.requireModelWrite("model.autoFace.adjustMotionSliders");
                final dev.turboism.sdk.cubism.model.AutoFace.MotionSliderAdjustmentRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                final java.util.concurrent.atomic.AtomicReference<
                                dev.turboism.sdk.cubism.model.AutoFace.MotionSliderState>
                        updated = new java.util.concurrent.atomic.AtomicReference<>();
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_ANIMATION_SCENE,
                        delegate.name(),
                        () -> updated.set(autoFace.adjustMotionSliders(checked)));
                return updated.get();
            }
        };
    }

    dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog autoMeshPresets() {
        facade.requireModelRead("model.autoMeshPresets");
        final dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog catalog = delegate.autoMeshPresets();
        return new dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog() {
            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> presets() {
                facade.requireModelRead("model.autoMeshPresets.presets");
                return catalog.presets();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaultPresets() {
                facade.requireModelRead("model.autoMeshPresets.defaultPresets");
                return catalog.defaultPresets();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> userPresets() {
                facade.requireModelRead("model.autoMeshPresets.userPresets");
                return catalog.userPresets();
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.AutoMeshPreset> find(final String name) {
                facade.requireModelRead("model.autoMeshPresets.find");
                return catalog.find(name);
            }

            @Override
            public void applyTo(final dev.turboism.sdk.cubism.model.Drawable drawable, final String presetName) {
                facade.requireModelWrite("model.autoMeshPresets.applyTo");
                final dev.turboism.sdk.cubism.model.Drawable unwrapped = PermissionCheckedUnwrappers.unwrapDrawable(
                        java.util.Objects.requireNonNull(drawable, "drawable"));
                final String name = java.util.Objects.requireNonNull(presetName, "presetName");
                final String targetId = unwrapped.id().value();
                facade.runEntityRenderingPropertyWrite(
                        EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                        EntityRenderingPropertyLifecycleEvent.Operation.APPLY_AUTO_MESH_PRESET,
                        targetId,
                        () -> facade.runSemantic(
                                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                                targetId,
                                unwrapped::storedAutoMeshOptions,
                                () -> catalog.applyTo(unwrapped, name)));
            }
        };
    }

    dev.turboism.sdk.cubism.model.Canvas canvas() {
        facade.requireModelRead("model.canvas");
        final dev.turboism.sdk.cubism.model.Canvas canvas = delegate.canvas();
        return new dev.turboism.sdk.cubism.model.Canvas() {
            @Override
            public float widthPixels() {
                facade.requireModelRead("model.canvas.widthPixels");
                return canvas.widthPixels();
            }

            @Override
            public float heightPixels() {
                facade.requireModelRead("model.canvas.heightPixels");
                return canvas.heightPixels();
            }

            @Override
            public float originXPixels() {
                facade.requireModelRead("model.canvas.originXPixels");
                return canvas.originXPixels();
            }

            @Override
            public float originYPixels() {
                facade.requireModelRead("model.canvas.originYPixels");
                return canvas.originYPixels();
            }

            @Override
            public float pixelsPerUnit() {
                facade.requireModelRead("model.canvas.pixelsPerUnit");
                return canvas.pixelsPerUnit();
            }
        };
    }
}
