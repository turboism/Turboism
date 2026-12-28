package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.List;

/**
 * MethodHandle-backed fallback implementation of {@link EditSubtreeCompiledAccessors.HostOps}.
 */
final class EditSubtreeFallbackHostOps implements EditSubtreeCompiledAccessors.HostOps {
    private static final float UNIT = 1.0f;
    private final EditSubtreeHandles h;

    EditSubtreeFallbackHostOps(final EditSubtreeHandles handles) {
        this.h = handles;
    }

    @Override
    public List<?> modelGetAllDeformers(final Object model) {
        try {
            return (List<?>) (Object) h.modelGetAllDeformers.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> modelGetAllArtMeshes(final Object model) {
        try {
            return (List<?>) (Object) h.modelGetAllArtMeshes.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> modelGetAllParts(final Object model) {
        try {
            return (List<?>) (Object) h.modelGetAllParts.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> modelGetAllArtPaths(final Object model) {
        try {
            return (List<?>) (Object) h.modelGetAllArtPaths.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> modelGetAllAffecters(final Object model) {
        try {
            return (List<?>) (Object) h.modelGetAllAffecters.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object modelGetParameterSet(final Object model) {
        try {
            return (Object) h.modelGetParameterSet.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object modelGetDeformer(final Object model, final Object guid) {
        try {
            return (Object) h.modelGetDeformer.invokeExact(model, guid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public long modelGetLastUpdatedTime(final Object model) {
        if (h.modelGetLastUpdatedTime == null) {
            return 0L;
        }
        try {
            return (long) h.modelGetLastUpdatedTime.invokeExact(model);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void modelSetLastUpdatedTime(final Object model, final long timeMs) {
        try {
            h.modelSetLastUpdatedTime.invokeExact(model, timeMs);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int paramSetGetUpdateVersion(final Object paramSet) {
        try {
            return (int) h.paramSetGetUpdateVersion.invokeExact(paramSet);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> paramSetGetParameters(final Object paramSet) {
        try {
            return (List<?>) (Object) h.paramSetGetParameters.invokeExact(paramSet);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetSource(final Object deformer) {
        try {
            return (Object) h.deformerGetSource.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int sourceGetUpdateVersion(final Object source) {
        try {
            return (int) h.sourceGetUpdateVersion.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int deformerGetCopiedUpdateVersion(final Object deformer) {
        try {
            return (int) h.deformerGetCopiedUpdateVersion.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean deformerGetDirtyDeformedForm(final Object deformer) {
        try {
            return (boolean) h.deformerGetDirtyDeformedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void deformerSetDirtyDeformedForm(final Object deformer, final boolean dirty) {
        try {
            h.deformerSetDirtyDeformedForm.invokeExact(deformer, dirty);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean deformerIsParamOutsideHierarchy(final Object deformer) {
        try {
            return (boolean) h.deformerIsParamOutsideHierarchy.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetInterpolatedForm(final Object deformer) {
        try {
            return (Object) h.deformerGetInterpolatedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetDeformedForm(final Object deformer) {
        try {
            return (Object) h.deformerGetDeformedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetAffectedForm(final Object deformer) {
        if (h.deformerGetAffectedForm == null) {
            return null;
        }
        try {
            return (Object) h.deformerGetAffectedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetCalculatedForm(final Object deformer) {
        try {
            return (Object) h.deformerGetCalculatedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetLocalAnimatedForm(final Object deformer) {
        try {
            return (Object) h.deformerGetLocalAnimatedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetAnimatedForm(final Object deformer) {
        try {
            return (Object) h.deformerGetAnimatedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetPreDeformForm(final Object deformer) {
        if (h.controllableGetPreDeformForm == null) {
            final Object anim = deformerGetLocalAnimatedForm(deformer);
            return anim != null ? anim : deformerGetInterpolatedForm(deformer);
        }
        try {
            return (Object) h.controllableGetPreDeformForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetPreClampMorphedForm(final Object deformer) {
        if (h.controllableGetPreClampMorphedForm == null) {
            return null;
        }
        try {
            return (Object) h.controllableGetPreClampMorphedForm.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void deformerSetPreClampMorphedForm(final Object deformer, final Object form) {
        if (h.controllableSetPreClampMorphedForm == null) {
            return;
        }
        try {
            h.controllableSetPreClampMorphedForm.invokeExact(deformer, form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetGuid(final Object deformer) {
        try {
            return (Object) h.deformerGetGuid.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerGetTargetGuid(final Object deformer) {
        try {
            return (Object) h.deformerGetTargetGuid.invokeExact(deformer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void deformerSetDeformedForm(final Object deformer, final Object form) {
        try {
            if (h.warpDeformerSetDeformedForm != null && h.warpDeformerClass.isInstance(deformer)) {
                h.warpDeformerSetDeformedForm.invokeExact(deformer, form);
            } else if (h.rotDeformerSetDeformedForm != null && h.rotDeformerClass.isInstance(deformer)) {
                h.rotDeformerSetDeformedForm.invokeExact(deformer, form);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float[] warpFormGetPositions(final Object form) {
        try {
            return (float[]) h.warpFormGetPositions.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void warpFormSetPositions(final Object form, final float[] positions) {
        if (h.warpFormSetPositions == null) {
            return;
        }
        try {
            h.warpFormSetPositions.invokeExact(form, positions);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float rotFormGetOriginX(final Object form) {
        try {
            return (float) h.rotFormGetOriginX.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float rotFormGetOriginY(final Object form) {
        try {
            return (float) h.rotFormGetOriginY.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float rotFormGetScale(final Object form) {
        try {
            return (float) h.rotFormGetScale.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float rotFormGetAngle(final Object form) {
        try {
            return (float) h.rotFormGetAngle.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean rotFormIsReflectX(final Object form) {
        try {
            return (boolean) h.rotFormIsReflectX.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean rotFormIsReflectY(final Object form) {
        try {
            return (boolean) h.rotFormIsReflectY.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void rotFormSetOriginX(final Object form, final float originX) {
        if (h.rotFormSetOriginX == null) {
            return;
        }
        try {
            h.rotFormSetOriginX.invokeExact(form, originX);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void rotFormSetOriginY(final Object form, final float originY) {
        if (h.rotFormSetOriginY == null) {
            return;
        }
        try {
            h.rotFormSetOriginY.invokeExact(form, originY);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void rotFormSetScale(final Object form, final float scale) {
        if (h.rotFormSetScale == null) {
            return;
        }
        try {
            h.rotFormSetScale.invokeExact(form, scale);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void rotFormSetAngle(final Object form, final float angle) {
        if (h.rotFormSetAngle == null) {
            return;
        }
        try {
            h.rotFormSetAngle.invokeExact(form, angle);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void rotFormSetReflectX(final Object form, final boolean reflectX) {
        if (h.rotFormSetReflectX == null) {
            return;
        }
        try {
            h.rotFormSetReflectX.invokeExact(form, reflectX);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void rotFormSetReflectY(final Object form, final boolean reflectY) {
        if (h.rotFormSetReflectY == null) {
            return;
        }
        try {
            h.rotFormSetReflectY.invokeExact(form, reflectY);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> sourceGetKeyforms(final Object source) {
        try {
            return (List<?>) (Object) h.sourceGetKeyforms.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object sourceGetDefaultKeyForm(final Object source) {
        if (h.sourceGetDefaultKeyForm == null) {
            return null;
        }
        try {
            return (Object) h.sourceGetDefaultKeyForm.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object sourceGetExtKeyformGrid(final Object source) {
        try {
            return (Object) h.sourceGetExtKeyformGrid.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object sourceGetKeyformGrid(final Object source) {
        try {
            return (Object) h.sourceGetKeyformGrid.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object sourceGetCoordType(final Object source) {
        try {
            return (Object) h.sourceGetCoordType.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public List<?> sourceGetMorphTargets(final Object source) {
        try {
            return (List<?>) (Object) h.sourceGetMorphTargets.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object sourceGetMorphSet(final Object source) {
        if (h.sourceGetMorphSet == null) {
            return null;
        }
        try {
            return (Object) h.sourceGetMorphSet.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object sourceGetExtMorphSet(final Object source) {
        if (h.sourceGetExtMorphSet == null) {
            return null;
        }
        try {
            return (Object) h.sourceGetExtMorphSet.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean controllableSourceIsVisible(final Object source) {
        try {
            return (boolean) h.meshSourceIsVisible.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean controllableSourceIsVisibleHierarchy(final Object source) {
        try {
            return (boolean) h.sourceIsVisibleHierarchy.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object controllableSourceGetParent(final Object source) {
        if (h.controllableSourceGetParent == null) {
            return null;
        }
        try {
            return (Object) h.controllableSourceGetParent.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object controllableSourceGetParentGuid(final Object source) {
        if (h.controllableSourceGetParentGuid == null) {
            return null;
        }
        try {
            return (Object) h.controllableSourceGetParentGuid.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean meshIsInvisible(final Object mesh) {
        if (h.meshIsInvisible == null) {
            return false;
        }
        try {
            return (boolean) h.meshIsInvisible.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetSource(final Object mesh) {
        try {
            return (Object) h.meshGetSource.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int meshSourceGetMeshVersion(final Object source) {
        try {
            return (int) h.meshSourceGetMeshVersion.invokeExact(source);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int meshGetCopiedMeshVersion(final Object mesh) {
        try {
            return (int) h.meshGetCopiedMeshVersion.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int meshGetDrawOrder(final Object mesh) {
        try {
            return (int) h.meshGetDrawOrder.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetInterpolatedForm(final Object mesh) {
        try {
            return (Object) h.meshGetInterpolatedForm.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetDeformedForm(final Object mesh) {
        try {
            return (Object) h.meshGetDeformedForm.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetAffectedForm(final Object mesh) {
        try {
            return (Object) h.meshGetAffectedForm.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetCalculatedForm(final Object mesh) {
        try {
            return (Object) h.meshGetCalculatedForm.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetLocalAnimatedForm(final Object mesh) {
        try {
            return (Object) h.meshGetLocalAnimatedForm.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetAnimatedForm(final Object mesh) {
        try {
            return (Object) h.meshGetAnimatedForm.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float[] meshFormGetPositions(final Object form) {
        try {
            return (float[]) h.meshFormGetPositions.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetContainer(final Object mesh) {
        try {
            return (Object) h.meshGetContainer.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshContainerGetMesh(final Object container) {
        try {
            return (Object) h.meshContainerGetMesh.invokeExact(container);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float[] meshBaseGetPositions(final Object meshBase) {
        try {
            return (float[]) h.meshBaseGetPositions.invokeExact(meshBase);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetGuid(final Object mesh) {
        try {
            return (Object) h.meshGetGuid.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetTargetGuid(final Object mesh) {
        try {
            return (Object) h.meshGetTargetGuid.invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float meshFormGetOpacity(final Object form) {
        try {
            return (float) h.meshFormGetOpacity.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshFormGetMultiplyColor(final Object form) {
        try {
            return (Object) h.meshFormGetMultiplyColor.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshFormGetScreenColor(final Object form) {
        try {
            return (Object) h.meshFormGetScreenColor.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object partGetSource(final Object part) {
        try {
            return (Object) h.partGetSource.invokeExact(part);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean partSourceIsVisible(final Object partSource) {
        try {
            return (boolean) h.partSourceIsVisible.invokeExact(partSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean partSourceIsVisibleHierarchy(final Object partSource) {
        try {
            return (boolean) h.partSourceIsVisibleHierarchy.invokeExact(partSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int partGetDrawOrder(final Object part) {
        try {
            return (int) h.partGetDrawOrder.invokeExact(part);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object partGetInterpolatedForm(final Object part) {
        try {
            return (Object) h.partGetInterpolatedForm.invokeExact(part);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object glueGetSource(final Object glue) {
        try {
            return (Object) h.glueGetSource.invokeExact(glue);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object glueGetInterpolatedForm(final Object glue) {
        try {
            return (Object) h.glueGetInterpolatedForm.invokeExact(glue);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int glueGetCachedEditVersion(final Object glue) {
        try {
            return (int) h.glueGetCachedEditVersion.invokeExact(glue);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int glueSourceGetEditVersion(final Object glueSource) {
        try {
            return (int) h.glueSourceGetEditVersion.invokeExact(glueSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float glueFormGetIntensity(final Object form) {
        try {
            return (float) h.glueFormGetIntensity.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float[] glueSourceGetWeights(final Object glueSource) {
        try {
            return (float[]) h.glueSourceGetWeights.invokeExact(glueSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public long[] glueSourceGetBindVertexUids(final Object glueSource) {
        try {
            return (long[]) h.glueSourceGetBindVertexUids.invokeExact(glueSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object glueSourceGetMeshAGuid(final Object glueSource) {
        try {
            return (Object) h.glueSourceGetMeshAGuid.invokeExact(glueSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object glueSourceGetMeshBGuid(final Object glueSource) {
        try {
            return (Object) h.glueSourceGetMeshBGuid.invokeExact(glueSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float paramGetValue(final Object param) {
        try {
            return (float) h.paramGetValue.invokeExact(param);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object paramGetGuid(final Object param) {
        if (h.paramGetGuid == null) {
            return null;
        }
        try {
            return (Object) h.paramGetGuid.invokeExact(param);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object paramGetSource(final Object param) {
        if (h.paramGetSource == null) {
            return null;
        }
        try {
            return (Object) h.paramGetSource.invokeExact(param);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object paramSourceGetGuid(final Object paramSource) {
        if (h.paramSourceGetGuid == null) {
            return null;
        }
        try {
            return (Object) h.paramSourceGetGuid.invokeExact(paramSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float paramSourceGetMaxValue(final Object paramSource) {
        if (h.paramSourceGetMaxValue == null) {
            return 0.0f;
        }
        try {
            return (float) h.paramSourceGetMaxValue.invokeExact(paramSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float colorGetR(final Object floatColor) {
        try {
            return (float) h.floatColorGetR.invokeExact(floatColor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float colorGetG(final Object floatColor) {
        try {
            return (float) h.floatColorGetG.invokeExact(floatColor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float colorGetB(final Object floatColor) {
        try {
            return (float) h.floatColorGetB.invokeExact(floatColor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float colorGetA(final Object floatColor) {
        try {
            return (float) h.floatColorGetA.invokeExact(floatColor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void colorSetR(final Object floatColor, final float value) {
        try {
            h.floatColorSetR.invokeExact(floatColor, value);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void colorSetG(final Object floatColor, final float value) {
        try {
            h.floatColorSetG.invokeExact(floatColor, value);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void colorSetB(final Object floatColor, final float value) {
        try {
            h.floatColorSetB.invokeExact(floatColor, value);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void colorSetA(final Object floatColor, final float value) {
        try {
            h.floatColorSetA.invokeExact(floatColor, value);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object floatColorClamp(final Object floatColor) {
        if (h.floatColorClamp == null) {
            return floatColor;
        }
        try {
            return (Object) h.floatColorClamp.invokeExact(floatColor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object formGetSource(final Object form) {
        if (h.formGetSource == null) {
            return null;
        }
        try {
            return (Object) h.formGetSource.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int formGetEditVersion(final Object form) {
        try {
            return (int) h.formGetEditVersion.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean formIsParameterOutside(final Object form) {
        if (h.formIsParameterOutside == null) {
            return false;
        }
        try {
            return (boolean) h.formIsParameterOutside.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float deformerFormGetOpacity(final Object form) {
        try {
            return (float) h.deformerFormGetOpacity.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerFormGetMultiplyColor(final Object form) {
        try {
            return (Object) h.deformerFormGetMultiplyColor.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerFormGetScreenColor(final Object form) {
        try {
            return (Object) h.deformerFormGetScreenColor.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void deformerFormSetOpacity(final Object form, final float opacity) {
        if (h.deformerFormSetOpacity == null) {
            return;
        }
        try {
            h.deformerFormSetOpacity.invokeExact(form, opacity);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object deformerFormGetCoordType(final Object form) {
        if (h.deformerFormGetCoordType == null) {
            return null;
        }
        try {
            return (Object) h.deformerFormGetCoordType.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void deformerFormSetCoordType(final Object form, final Object coordType) {
        try {
            h.deformerFormSetCoordType.invokeExact(form, coordType);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void formZero(final Object form) {
        if (h.formZero == null) {
            return;
        }
        try {
            h.formZero.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void formBlend(final Object dst, final Object src, final float weight) {
        if (h.formBlend == null) {
            return;
        }
        try {
            h.formBlend.invokeExact(dst, src, weight);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void formPostBlend(final Object form) {
        if (h.formPostBlend == null) {
            return;
        }
        try {
            h.formPostBlend.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public boolean formIsCompatible(final Object a, final Object b) {
        try {
            return (boolean) h.meshFormIsCompatible.invokeExact(a, b);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object formDeepCopy(final Object form, final Object copyInfo) {
        if (h.formDeepCopy == null) {
            return null;
        }
        try {
            return (Object) h.formDeepCopy.invokeExact(form, copyInfo);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void formReinit(final Object dst, final Object src, final Object copyInfo) {
        if (h.formReinit == null) {
            return;
        }
        try {
            h.formReinit.invokeExact(dst, src, copyInfo);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void updateDeformerTotals(final Object d, final Object parent, final boolean isRotation) {
        try {
            final Object localForm = (Object) h.deformerGetInterpolatedForm.invokeExact(d);
            final float localScale = isRotation ? (float) h.rotFormGetScale.invokeExact(localForm) : UNIT;
            final float localOp = (float) h.deformerFormGetOpacity.invokeExact(localForm);
            final Object localMul = (Object) h.deformerFormGetMultiplyColor.invokeExact(localForm);
            final Object localScr = (Object) h.deformerFormGetScreenColor.invokeExact(localForm);
            final Object totalMul = (Object) h.deformerGetCalcTotalMultiplyColor.invokeExact(d);
            final Object totalScr = (Object) h.deformerGetCalcTotalScreenColor.invokeExact(d);
            if (parent == null) {
                h.deformerSetParamOutsideAnyParents.invokeExact(d, false);
                h.deformerSetCalcTotalScale.invokeExact(d, localScale);
                h.deformerSetCalcTotalOpacity.invokeExact(d, localOp);
                copyColor(totalMul, localMul);
                copyColor(totalScr, localScr);
            } else {
                h.deformerSetParamOutsideAnyParents.invokeExact(
                        d, (boolean) h.deformerIsParamOutsideHierarchy.invokeExact(parent));
                h.deformerSetCalcTotalScale.invokeExact(
                        d, localScale * (float) h.deformerGetCalcTotalScale.invokeExact(parent));
                h.deformerSetCalcTotalOpacity.invokeExact(
                        d, localOp * (float) h.deformerGetCalcTotalOpacity.invokeExact(parent));
                final Object pMul = (Object) h.deformerGetCalcTotalMultiplyColor.invokeExact(parent);
                final Object pScr = (Object) h.deformerGetCalcTotalScreenColor.invokeExact(parent);
                multiplyColor(totalMul, localMul, pMul);
                screenColor(totalScr, localScr, pScr);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void transformDeformerIfChild(final Object deformer, final Object parent) {
        try {
            if (parent != null) {
                h.deformerTransformTestImpl.invokeExact(deformer, parent);
            }
            h.deformerSetDirtyDeformedForm.invokeExact(deformer, false);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void prepareAndTransformArtMesh(final Object mesh, final Object parent, final Object canvasCoordType) {
        try {
            if (parent == null) {
                h.meshSetDeformedForm.invokeExact(mesh, (Object) null);
                return;
            }
            final Object preForm = (Object) h.meshGetInterpolatedForm.invokeExact(mesh);
            Object out = (Object) h.meshGetDeformedForm.invokeExact(mesh);
            if (out != null && !(boolean) h.meshFormIsCompatible.invokeExact(out, preForm)) {
                out = null;
            }
            final Object tr = (Object) h.deformerGetCreateTransform.invokeExact(parent);
            final Object transformed = (Object) h.meshFormTransform.invokeExact(preForm, tr, out);
            h.meshFormSetCoordType.invokeExact(transformed, canvasCoordType);
            if (transformed != out) {
                h.meshSetDeformedForm.invokeExact(mesh, transformed);
            }
            h.meshSetParamOutsideAnyParents.invokeExact(
                    mesh, (boolean) h.deformerIsParamOutsideHierarchy.invokeExact(parent));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    private void copyColor(final Object dst, final Object src) throws Throwable {
        h.floatColorSetA.invokeExact(dst, (float) h.floatColorGetA.invokeExact(src));
        h.floatColorSetR.invokeExact(dst, (float) h.floatColorGetR.invokeExact(src));
        h.floatColorSetG.invokeExact(dst, (float) h.floatColorGetG.invokeExact(src));
        h.floatColorSetB.invokeExact(dst, (float) h.floatColorGetB.invokeExact(src));
    }

    private void multiplyColor(final Object dst, final Object local, final Object pTotal) throws Throwable {
        h.floatColorSetA.invokeExact(dst, (float) h.floatColorGetA.invokeExact(local));
        h.floatColorSetR.invokeExact(
                dst, (float) h.floatColorGetR.invokeExact(local) * (float) h.floatColorGetR.invokeExact(pTotal));
        h.floatColorSetG.invokeExact(
                dst, (float) h.floatColorGetG.invokeExact(local) * (float) h.floatColorGetG.invokeExact(pTotal));
        h.floatColorSetB.invokeExact(
                dst, (float) h.floatColorGetB.invokeExact(local) * (float) h.floatColorGetB.invokeExact(pTotal));
    }

    private void screenColor(final Object dst, final Object local, final Object pTotal) throws Throwable {
        h.floatColorSetA.invokeExact(dst, (float) h.floatColorGetA.invokeExact(local));
        final float lr = (float) h.floatColorGetR.invokeExact(local);
        final float lg = (float) h.floatColorGetG.invokeExact(local);
        final float lb = (float) h.floatColorGetB.invokeExact(local);
        final float pr = (float) h.floatColorGetR.invokeExact(pTotal);
        final float pg = (float) h.floatColorGetG.invokeExact(pTotal);
        final float pb = (float) h.floatColorGetB.invokeExact(pTotal);
        h.floatColorSetR.invokeExact(dst, (lr + pr) - (lr * pr));
        h.floatColorSetG.invokeExact(dst, (lg + pg) - (lg * pg));
        h.floatColorSetB.invokeExact(dst, (lb + pb) - (lb * pb));
    }

    private static RuntimeException propagate(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException("host fallback invocation failed", failure);
    }
}
