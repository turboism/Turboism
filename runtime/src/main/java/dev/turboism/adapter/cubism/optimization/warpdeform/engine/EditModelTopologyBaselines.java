package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.TopologyAndElisionSupport;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * Selected-object deep baselines and keyform/glue/part signature helpers for the topology cache.
 */
public final class EditModelTopologyBaselines {

    private static final int ROTATION_SCALAR_STRIDE = 4;
    private static final int HASH_PRIME = 31;

    private EditModelTopologyBaselines() {}

    private static <T> WeakReference<T> toWeakRef(final T target) {
        return TopologyAndElisionSupport.toWeakRef(target);
    }

    private static boolean matchesWeakRef(final WeakReference<?> ref, final Object current) {
        return TopologyAndElisionSupport.matchesWeakRef(ref, current);
    }

    static int[] captureGlueKeyformIntensities(final List<?> keyforms, final int[] target, final HostOps acc) {
        if (keyforms == null) {
            return null;
        }
        final int size = keyforms.size();
        final int[] out = target != null && target.length == size ? target : new int[size];
        for (int i = 0; i < size; i++) {
            final Object kf = keyforms.get(i);
            out[i] = kf == null ? 0 : Float.floatToRawIntBits(acc.glueFormGetIntensity(kf));
        }
        return out;
    }

    static boolean glueKeyformIntensitiesEqual(final List<?> keyforms, final int[] baseline, final HostOps acc) {
        if (keyforms == null) {
            return baseline == null;
        }
        final int size = keyforms.size();
        if (baseline == null || baseline.length != size) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            final Object kf = keyforms.get(i);
            final int bits = kf == null ? 0 : Float.floatToRawIntBits(acc.glueFormGetIntensity(kf));
            if (bits != baseline[i]) {
                return false;
            }
        }
        return true;
    }

    /** Computes an O(keyforms) integer version stamp without hashing position arrays or unpacking colors. */
    static int computeKeyformVersionStamp(final Object source, final EditSubtreeHandles h) {
        return computeKeyformVersionStamp(source, h.acc);
    }

    static int computeKeyformVersionStamp(final Object source, final HostOps acc) {
        final List<?> kfs = acc.sourceGetKeyforms(source);
        if (kfs == null) {
            return 0;
        }
        int stamp = kfs.size();
        for (int i = 0; i < kfs.size(); i++) {
            final Object kf = kfs.get(i);
            stamp *= HASH_PRIME;
            if (kf != null) {
                stamp += System.identityHashCode(kf) * HASH_PRIME + acc.formGetEditVersion(kf);
            }
        }
        return stamp;
    }

    static int computeDeformerKeyformSignature(
            final Object source,
            final boolean isWarp,
            final boolean isRotation,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        final Object kfsObj = (Object) h.sourceGetKeyforms.invokeExact(source);
        if (!(kfsObj instanceof List<?> kfs)) {
            return 0;
        }
        int sum = kfs.size();
        for (final Object kf : kfs) {
            if (kf == null) {
                sum *= HASH_PRIME;
                continue;
            }
            sum = mixFormHeader(
                    sum,
                    kf,
                    (float) h.deformerFormGetOpacity.invokeExact(kf),
                    (Object) h.deformerFormGetMultiplyColor.invokeExact(kf),
                    (Object) h.deformerFormGetScreenColor.invokeExact(kf),
                    h);
            if (isWarp) {
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(kf);
                if (fullArrayHashes != null) {
                    fullArrayHashes.increment();
                }
                sum = sum * HASH_PRIME + Arrays.hashCode(pos);
            } else if (isRotation) {
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetOriginX.invokeExact(kf));
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetOriginY.invokeExact(kf));
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetAngle.invokeExact(kf));
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetScale.invokeExact(kf));
                sum = sum * HASH_PRIME + ((boolean) h.rotFormIsReflectX.invokeExact(kf) ? 1 : 0);
                sum = sum * HASH_PRIME + ((boolean) h.rotFormIsReflectY.invokeExact(kf) ? 1 : 0);
            }
        }
        return sum;
    }

    static int computeMeshKeyformSignature(
            final Object source, final EditSubtreeHandles h, final LongAdder fullArrayHashes) throws Throwable {
        final Object kfsObj = (Object) h.sourceGetKeyforms.invokeExact(source);
        if (!(kfsObj instanceof List<?> kfs)) {
            return 0;
        }
        int sum = kfs.size();
        for (final Object kf : kfs) {
            if (kf == null) {
                sum *= HASH_PRIME;
                continue;
            }
            sum = mixFormHeader(
                    sum,
                    kf,
                    (float) h.meshFormGetOpacity.invokeExact(kf),
                    (Object) h.meshFormGetMultiplyColor.invokeExact(kf),
                    (Object) h.meshFormGetScreenColor.invokeExact(kf),
                    h);
            final float[] pos = (float[]) h.meshFormGetPositions.invokeExact(kf);
            if (fullArrayHashes != null) {
                fullArrayHashes.increment();
            }
            sum = sum * HASH_PRIME + Arrays.hashCode(pos);
        }
        return sum;
    }

    private static void captureRgba(final Object color, final float[] dst, final EditSubtreeHandles h)
            throws Throwable {
        dst[0] = (float) h.floatColorGetR.invokeExact(color);
        dst[1] = (float) h.floatColorGetG.invokeExact(color);
        dst[2] = (float) h.floatColorGetB.invokeExact(color);
        dst[3] = (float) h.floatColorGetA.invokeExact(color);
    }

    /** Deep baseline scoped to a single selected or hovered deformer to detect unversioned handle drags. */
    public static final class SelectedDeformerBaseline {
        static final int DIFF_NONE = 0;
        static final int DIFF_LOCAL = 1;
        static final int DIFF_KEYFORM = 2;

        final int keyformSig;
        final WeakReference<Object> interpFormRef;
        final int opacityBits;
        final float[] multiplyRgba = new float[ROTATION_SCALAR_STRIDE];
        final float[] screenRgba = new float[ROTATION_SCALAR_STRIDE];
        final float[] warpPositions;
        final float[] rotScalars;
        final boolean rotReflectX;
        final boolean rotReflectY;

        private SelectedDeformerBaseline(
                final int keyformSig,
                final Object interpForm,
                final int opacityBits,
                final float[] warpPositions,
                final float[] rotScalars,
                final boolean rotReflectX,
                final boolean rotReflectY) {
            this.keyformSig = keyformSig;
            this.interpFormRef = toWeakRef(interpForm);
            this.opacityBits = opacityBits;
            this.warpPositions = warpPositions;
            this.rotScalars = rotScalars;
            this.rotReflectX = rotReflectX;
            this.rotReflectY = rotReflectY;
        }

        static SelectedDeformerBaseline capture(
                final Object src,
                final Object interpForm,
                final boolean isWarp,
                final boolean isRotation,
                final EditSubtreeHandles h,
                final LongAdder fullArrayHashes)
                throws Throwable {
            final int kfSig = computeDeformerKeyformSignature(src, isWarp, isRotation, h, fullArrayHashes);
            if (interpForm == null) {
                return new SelectedDeformerBaseline(kfSig, null, 0, null, null, false, false);
            }
            final int opacity = Float.floatToRawIntBits((float) h.deformerFormGetOpacity.invokeExact(interpForm));
            float[] wPos = null;
            float[] rSc = null;
            boolean rX = false;
            boolean rY = false;
            if (isWarp) {
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(interpForm);
                wPos = pos == null ? null : pos.clone();
            } else if (isRotation) {
                rSc = new float[] {
                    (float) h.rotFormGetOriginX.invokeExact(interpForm),
                    (float) h.rotFormGetOriginY.invokeExact(interpForm),
                    (float) h.rotFormGetAngle.invokeExact(interpForm),
                    (float) h.rotFormGetScale.invokeExact(interpForm)
                };
                rX = (boolean) h.rotFormIsReflectX.invokeExact(interpForm);
                rY = (boolean) h.rotFormIsReflectY.invokeExact(interpForm);
            }
            final SelectedDeformerBaseline b =
                    new SelectedDeformerBaseline(kfSig, interpForm, opacity, wPos, rSc, rX, rY);
            captureRgba((Object) h.deformerFormGetMultiplyColor.invokeExact(interpForm), b.multiplyRgba, h);
            captureRgba((Object) h.deformerFormGetScreenColor.invokeExact(interpForm), b.screenRgba, h);
            return b;
        }

        int diff(
                final Object src,
                final Object curForm,
                final boolean isWarp,
                final boolean isRotation,
                final EditSubtreeHandles h,
                final LongAdder fullArrayHashes)
                throws Throwable {
            if (!matchesWeakRef(interpFormRef, curForm)) {
                return DIFF_LOCAL;
            }
            final int curKfSig = computeDeformerKeyformSignature(src, isWarp, isRotation, h, fullArrayHashes);
            if (curKfSig != keyformSig) {
                return DIFF_KEYFORM;
            }
            if (curForm == null) {
                return DIFF_NONE;
            }
            if (Float.floatToRawIntBits((float) h.deformerFormGetOpacity.invokeExact(curForm)) != opacityBits) {
                return DIFF_LOCAL;
            }
            final Object mul = (Object) h.deformerFormGetMultiplyColor.invokeExact(curForm);
            final Object scr = (Object) h.deformerFormGetScreenColor.invokeExact(curForm);
            if (!EditSubtreeHandles.sameFloatColor(
                            multiplyRgba[0], multiplyRgba[1], multiplyRgba[2], multiplyRgba[3], mul, h)
                    || !EditSubtreeHandles.sameFloatColor(
                            screenRgba[0], screenRgba[1], screenRgba[2], screenRgba[3], scr, h)) {
                return DIFF_LOCAL;
            }
            if (isWarp) {
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(curForm);
                if (fullArrayHashes != null) {
                    fullArrayHashes.increment();
                }
                return Arrays.equals(pos, warpPositions) ? DIFF_NONE : DIFF_LOCAL;
            }
            if (isRotation) {
                final boolean sameScalars = Float.floatToRawIntBits((float) h.rotFormGetOriginX.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[0])
                        && Float.floatToRawIntBits((float) h.rotFormGetOriginY.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[1])
                        && Float.floatToRawIntBits((float) h.rotFormGetAngle.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[2])
                        && Float.floatToRawIntBits((float) h.rotFormGetScale.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[3])
                        && (boolean) h.rotFormIsReflectX.invokeExact(curForm) == rotReflectX
                        && (boolean) h.rotFormIsReflectY.invokeExact(curForm) == rotReflectY;
                return sameScalars ? DIFF_NONE : DIFF_LOCAL;
            }
            return DIFF_NONE;
        }
    }

    /** Deep baseline scoped to a single selected or hovered ArtMesh. */
    public static final class SelectedMeshBaseline {
        final int keyformSig;
        final WeakReference<Object> interpFormRef;
        final int opacityBits;
        final long colorHash;

        private SelectedMeshBaseline(
                final int keyformSig, final Object interpForm, final int opacityBits, final long colorHash) {
            this.keyformSig = keyformSig;
            this.interpFormRef = toWeakRef(interpForm);
            this.opacityBits = opacityBits;
            this.colorHash = colorHash;
        }

        static SelectedMeshBaseline capture(
                final Object src, final Object interpForm, final EditSubtreeHandles h, final LongAdder fullArrayHashes)
                throws Throwable {
            final int kfSig = computeMeshKeyformSignature(src, h, fullArrayHashes);
            if (interpForm == null) {
                return new SelectedMeshBaseline(kfSig, null, 0, 0L);
            }
            final int opacity = Float.floatToRawIntBits((float) h.meshFormGetOpacity.invokeExact(interpForm));
            final long mh =
                    EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetMultiplyColor.invokeExact(interpForm));
            final long sh =
                    EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetScreenColor.invokeExact(interpForm));
            return new SelectedMeshBaseline(kfSig, interpForm, opacity, mh * HASH_PRIME + sh);
        }

        boolean matches(
                final Object src, final Object curForm, final EditSubtreeHandles h, final LongAdder fullArrayHashes)
                throws Throwable {
            if (!matchesWeakRef(interpFormRef, curForm)) {
                return false;
            }
            if (computeMeshKeyformSignature(src, h, fullArrayHashes) != keyformSig) {
                return false;
            }
            if (curForm == null) {
                return true;
            }
            if (Float.floatToRawIntBits((float) h.meshFormGetOpacity.invokeExact(curForm)) != opacityBits) {
                return false;
            }
            final long mh =
                    EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetMultiplyColor.invokeExact(curForm));
            final long sh = EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetScreenColor.invokeExact(curForm));
            return (mh * HASH_PRIME + sh) == colorHash;
        }
    }

    private static int mixFormHeader(
            final int seed,
            final Object kf,
            final float opacity,
            final Object mul,
            final Object scr,
            final EditSubtreeHandles h)
            throws Throwable {
        int sum = seed * HASH_PRIME + System.identityHashCode(kf);
        sum = sum * HASH_PRIME + (int) h.formGetEditVersion.invokeExact(kf);
        sum = sum * HASH_PRIME + Float.floatToRawIntBits(opacity);
        final long mulHash = mul == null ? 0L : EditSubtreeHandles.packColorRgba(h, mul);
        final long scrHash = scr == null ? 0L : EditSubtreeHandles.packColorRgba(h, scr);
        sum = sum * HASH_PRIME + Long.hashCode(mulHash);
        return sum * HASH_PRIME + Long.hashCode(scrHash);
    }

    static int partSignature(final Object part, final HostOps acc) {
        final Object src = acc.partGetSource(part);
        int sig = System.identityHashCode(part);
        sig = sig * HASH_PRIME + (acc.partSourceIsVisible(src) ? 1 : 0);
        sig = sig * HASH_PRIME + (acc.partSourceIsVisibleHierarchy(src) ? 1 : 0);
        sig = sig * HASH_PRIME + acc.partGetDrawOrder(part);
        final Object form = acc.partGetInterpolatedForm(part);
        sig = sig * HASH_PRIME + System.identityHashCode(form);
        if (form != null) {
            sig = sig * HASH_PRIME + acc.formGetEditVersion(form);
        }
        return sig;
    }

    static boolean isGlueDirtyAt(
            final Object aff,
            final int lastCachedVer,
            final int lastSourceVer,
            final int lastIntensityBits,
            final float[] lastWeights,
            final long[] lastBindUids,
            final int[] lastKeyformIntensityBits,
            final HostOps acc) {
        if (aff == null) {
            return true;
        }
        final Object src = acc.glueGetSource(aff);
        final Object form = acc.glueGetInterpolatedForm(aff);
        if (acc.glueGetCachedEditVersion(aff) != lastCachedVer || acc.glueSourceGetEditVersion(src) != lastSourceVer) {
            return true;
        }
        if (form != null && Float.floatToRawIntBits(acc.glueFormGetIntensity(form)) != lastIntensityBits) {
            return true;
        }
        if (!TopologyAndElisionSupport.floatArraysRawEqual(acc.glueSourceGetWeights(src), lastWeights)) {
            return true;
        }
        if (!Arrays.equals(acc.glueSourceGetBindVertexUids(src), lastBindUids)) {
            return true;
        }
        return !glueKeyformIntensitiesEqual(acc.sourceGetKeyforms(src), lastKeyformIntensityBits, acc);
    }

    static float[] captureParameterValues(final Object paramSet, final float[] existing, final HostOps acc) {
        final List<?> params = acc.paramSetGetParameters(paramSet);
        if (params == null) {
            return null;
        }
        final float[] out = existing != null && existing.length == params.size() ? existing : new float[params.size()];
        for (int i = 0; i < params.size(); i++) {
            out[i] = acc.paramGetValue(params.get(i));
        }
        return out;
    }

    static boolean parameterValuesUnchanged(final Object paramSet, final float[] lastValues, final HostOps acc) {
        final List<?> params = acc.paramSetGetParameters(paramSet);
        if (params == null || lastValues == null || params.size() != lastValues.length) {
            return false;
        }
        for (int i = 0; i < params.size(); i++) {
            final float cur = acc.paramGetValue(params.get(i));
            if (Float.floatToRawIntBits(cur) != Float.floatToRawIntBits(lastValues[i])) {
                return false;
            }
        }
        return true;
    }
}
