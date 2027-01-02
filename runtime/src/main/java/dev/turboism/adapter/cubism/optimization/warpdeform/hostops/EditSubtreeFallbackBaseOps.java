package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.List;

/**
 * Reflection-backed base implementation of {@link HostModelAndParamOps} and {@link HostMeshAndGlueOps}.
 */
abstract class EditSubtreeFallbackBaseOps implements HostModelAndParamOps, HostMeshAndGlueOps {

    protected static final float UNIT = 1.0f;
    protected final EditSubtreeHandles h;

    EditSubtreeFallbackBaseOps(final EditSubtreeHandles handles) {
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

    protected static RuntimeException propagate(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException("host fallback invocation failed", failure);
    }
}
