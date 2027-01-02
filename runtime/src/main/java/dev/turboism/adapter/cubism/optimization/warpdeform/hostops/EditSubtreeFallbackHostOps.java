package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.List;

/**
 * Reflection-backed {@link HostOps} fallback delegating every operation to {@link EditSubtreeHandles}.
 */
final class EditSubtreeFallbackHostOps extends EditSubtreeFallbackBaseOps implements HostOps {

    EditSubtreeFallbackHostOps(final EditSubtreeHandles handles) {
        super(handles);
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
}
