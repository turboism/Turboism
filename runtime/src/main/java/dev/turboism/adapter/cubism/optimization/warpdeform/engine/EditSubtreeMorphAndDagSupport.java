package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Package-private zero-allocation deformer morph math, DAG topological ordering, and mutated-source
 * ring buffer collaborator for the subtree coordinator.
 */
final class EditSubtreeMorphAndDagSupport {

    private static final float ZERO_F = 0.0f;
    private static final float UNIT_SCALE = 1.0f;
    private static final float ROT_ANGLE_MIN = -3600.0f;
    private static final float ROT_ANGLE_MAX = 3600.0f;
    private static final float ROT_SCALE_MIN = 1.0e-4f;
    private static final float ROT_SCALE_MAX = 100.0f;

    private EditSubtreeMorphAndDagSupport() {}

    static <V> void pruneUnselected(
            final WeakIdentityMap<Object, V> baselines, final IdentityHashMap<Object, Boolean> activeEditSources) {
        if (baselines.isEmpty()) {
            return;
        }
        if (activeEditSources.isEmpty()) {
            baselines.clear();
        } else {
            baselines.removeIfKey(key -> !activeEditSources.containsKey(key));
        }
    }

    static void propagateDeformerDirt(
            final EditModelTopologyCache c, final EditSubtreeWorkspace.FrameWorkspace ws, final int stamp) {
        int head = 0;
        while (head < ws.dirtyDefCount) {
            final int parent = ws.dirtyDefList[head++];
            for (final int child : c.deformerChildren[parent]) {
                ws.markDirtyDef(child, stamp);
            }
        }
    }

    static boolean canReuseDeformerFormInPlace(
            final Object existing,
            final Object interpForm,
            final Object lower,
            final boolean isWarp,
            final HostOps acc) {
        if (existing == null
                || existing == interpForm
                || existing == lower
                || existing.getClass() != interpForm.getClass()) {
            return false;
        }
        if (!isWarp) {
            return true;
        }
        final float[] srcPos = acc.warpFormGetPositions(interpForm);
        final float[] dstPos = acc.warpFormGetPositions(existing);
        return srcPos != null && dstPos != null && srcPos.length == dstPos.length;
    }

    static void copyDeformerFormInPlace(
            final Object dst, final Object src, final boolean isWarp, final boolean isRotation, final HostOps acc) {
        if (isWarp) {
            final float[] srcPos = acc.warpFormGetPositions(src);
            final float[] dstPos = acc.warpFormGetPositions(dst);
            System.arraycopy(srcPos, 0, dstPos, 0, srcPos.length);
        } else if (isRotation) {
            acc.rotFormSetOriginX(dst, acc.rotFormGetOriginX(src));
            acc.rotFormSetOriginY(dst, acc.rotFormGetOriginY(src));
            acc.rotFormSetScale(dst, acc.rotFormGetScale(src));
            acc.rotFormSetAngle(dst, acc.rotFormGetAngle(src));
            acc.rotFormSetReflectX(dst, acc.rotFormIsReflectX(src));
            acc.rotFormSetReflectY(dst, acc.rotFormIsReflectY(src));
        }
        acc.deformerFormSetOpacity(dst, acc.deformerFormGetOpacity(src));
        copyColor(acc.deformerFormGetMultiplyColor(dst), acc.deformerFormGetMultiplyColor(src), acc);
        copyColor(acc.deformerFormGetScreenColor(dst), acc.deformerFormGetScreenColor(src), acc);
        final Object coordType = acc.deformerFormGetCoordType(src);
        if (coordType != null) {
            acc.deformerFormSetCoordType(dst, coordType);
        }
    }

    static void copyColor(final Object dst, final Object src, final HostOps acc) {
        acc.colorSetA(dst, acc.colorGetA(src));
        acc.colorSetR(dst, acc.colorGetR(src));
        acc.colorSetG(dst, acc.colorGetG(src));
        acc.colorSetB(dst, acc.colorGetB(src));
    }

    static Object evaluateMorphInterval(
            final EditSubtreeWorkspace.MorphScratch scratch,
            final EditSubtreeWorkspace.MorphKeyEntry[] entries,
            final int count,
            final float paramVal,
            final Object lower,
            final boolean isWarp,
            final HostOps acc,
            final Object defaultCopyInfo) {
        EditSubtreeWorkspace.MorphKeyEntry lowEntry = null;
        for (int i = count - 1; i >= 0; i--) {
            if (entries[i].keyValue <= paramVal) {
                lowEntry = entries[i];
                break;
            }
        }
        EditSubtreeWorkspace.MorphKeyEntry highEntry = null;
        for (int i = 0; i < count; i++) {
            if (paramVal < entries[i].keyValue) {
                highEntry = entries[i];
                break;
            }
        }
        if (lowEntry == null && highEntry == null) {
            return lower;
        }
        if (lowEntry == null) {
            return highEntry.form;
        }
        if (highEntry == null) {
            return lowEntry.form;
        }
        final float t = (paramVal - lowEntry.keyValue) / (highEntry.keyValue - lowEntry.keyValue);
        final float oneMinusT = UNIT_SCALE - t;
        final Object blended = scratch.obtainBlendedForm(lowEntry.form, isWarp, acc, defaultCopyInfo);
        acc.formZero(blended);
        acc.formBlend(blended, lowEntry.form, oneMinusT);
        acc.formBlend(blended, highEntry.form, t);
        acc.formPostBlend(blended);
        return blended;
    }

    static void clampDeformerForm(final Object form, final boolean isRotation, final HostOps acc) {
        acc.deformerFormSetOpacity(form, clampFloat(acc.deformerFormGetOpacity(form), ZERO_F, UNIT_SCALE));
        acc.floatColorClamp(acc.deformerFormGetMultiplyColor(form));
        acc.floatColorClamp(acc.deformerFormGetScreenColor(form));
        if (isRotation) {
            acc.rotFormSetAngle(form, clampFloat(acc.rotFormGetAngle(form), ROT_ANGLE_MIN, ROT_ANGLE_MAX));
            acc.rotFormSetScale(form, clampFloat(acc.rotFormGetScale(form), ROT_SCALE_MIN, ROT_SCALE_MAX));
        }
    }

    static float clampFloat(final float v, final float min, final float max) {
        if (v < min) {
            return min;
        }
        return v > max ? max : v;
    }

    static Object parentOrNull(final Object[] resolvedDeformers, final int pIdx) {
        return pIdx < 0 ? null : resolvedDeformers[pIdx];
    }

    static void evaluateDirtyDeformerUnchecked(
            final EditModelTopologyCache c, final Object[] resolvedDeformers, final int defIdx, final HostOps acc) {
        final Object parent = parentOrNull(resolvedDeformers, c.deformerParentIdx[defIdx]);
        final Object deformer = resolvedDeformers[defIdx];
        acc.updateDeformerTotals(deformer, parent, c.isRotation[defIdx]);
        acc.transformDeformerIfChild(deformer, parent);
    }

    static int[] collectDirtyIndicesInDagOrder(
            final int[][] deformerChildren,
            final int[] deformerParentIdx,
            final boolean[] rootDirty,
            final boolean[] dirtyDef) {
        int count = 0;
        for (final boolean flag : dirtyDef) {
            if (flag) {
                count++;
            }
        }
        final int[] out = new int[count];
        int head = 0;
        int tail = 0;
        for (int i = 0; i < rootDirty.length && i < dirtyDef.length; i++) {
            if (!rootDirty[i] || !dirtyDef[i]) {
                continue;
            }
            final int parent = i < deformerParentIdx.length ? deformerParentIdx[i] : -1;
            if (parent >= 0 && parent < dirtyDef.length && dirtyDef[parent]) {
                continue;
            }
            if (tail >= out.length) {
                return null;
            }
            out[tail++] = i;
        }
        while (head < tail) {
            final int parent = out[head++];
            if (parent >= deformerChildren.length) {
                continue;
            }
            final int[] children = deformerChildren[parent];
            if (children == null) {
                continue;
            }
            for (final int child : children) {
                if (child < 0 || child >= dirtyDef.length || !dirtyDef[child]) {
                    continue;
                }
                if (tail >= out.length) {
                    return null;
                }
                out[tail++] = child;
            }
        }
        return tail == count ? out : null;
    }

    static int collectDirtyIndicesInDagOrder(
            final int[][] deformerChildren,
            final int[] deformerParentIdx,
            final int[] rootDirtyList,
            final int rootDirtyCount,
            final int[] dirtyDefStamp,
            final int stamp,
            final int expectedDirtyCount,
            final int[] out) {
        int head = 0;
        int tail = 0;
        for (int k = 0; k < rootDirtyCount; k++) {
            final int i = rootDirtyList[k];
            if (i < 0 || i >= dirtyDefStamp.length || dirtyDefStamp[i] != stamp) {
                continue;
            }
            final int parent = i < deformerParentIdx.length ? deformerParentIdx[i] : -1;
            if (parent >= 0 && parent < dirtyDefStamp.length && dirtyDefStamp[parent] == stamp) {
                continue;
            }
            if (tail >= expectedDirtyCount || tail >= out.length) {
                return -1;
            }
            out[tail++] = i;
        }
        while (head < tail) {
            final int parent = out[head++];
            if (parent >= deformerChildren.length) {
                continue;
            }
            final int[] children = deformerChildren[parent];
            if (children == null) {
                continue;
            }
            for (final int child : children) {
                if (child < 0 || child >= dirtyDefStamp.length || dirtyDefStamp[child] != stamp) {
                    continue;
                }
                if (tail >= expectedDirtyCount || tail >= out.length) {
                    return -1;
                }
                out[tail++] = child;
            }
        }
        return tail == expectedDirtyCount ? tail : -1;
    }

    static boolean recomputeDirtyGlues(
            final EditModelTopologyCache c,
            final EditSubtreeHandles h,
            final Object updater,
            final Object model,
            final Object paramSet,
            final Object updCtx,
            final EditSubtreeWorkspace.FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        final java.util.ArrayList<Object> glueMeshes = ws.glueMeshesScratch;
        final java.util.ArrayList<Object> dirtyGlues = ws.dirtyGluesScratch;
        for (int k = 0; k < ws.dirtyGlueCount; k++) {
            final int g = ws.dirtyGlueList[k];
            final Object aff = EditModelTopologyCache.deref(c.affecters[g]);
            if (aff == null) {
                return false;
            }
            dirtyGlues.add(aff);
            final int a = c.glueMeshAVisibleIdx[g];
            final int b = c.glueMeshBVisibleIdx[g];
            if (a >= 0 && ws.glueMeshAddedStamp[a] != stamp) {
                ws.glueMeshAddedStamp[a] = stamp;
                final Object meshA = EditModelTopologyCache.deref(c.visibleMeshes[a]);
                if (meshA == null) {
                    return false;
                }
                h.meshSetAffectedForm.invokeExact(meshA, (Object) null);
                glueMeshes.add(meshA);
                ws.markDirtyMesh(a, stamp);
            }
            if (b >= 0 && ws.glueMeshAddedStamp[b] != stamp) {
                ws.glueMeshAddedStamp[b] = stamp;
                final Object meshB = EditModelTopologyCache.deref(c.visibleMeshes[b]);
                if (meshB == null) {
                    return false;
                }
                h.meshSetAffectedForm.invokeExact(meshB, (Object) null);
                glueMeshes.add(meshB);
                ws.markDirtyMesh(b, stamp);
            }
        }
        if (!dirtyGlues.isEmpty()) {
            final float glueIntensity = (float) h.updCtxGetGlueIntensity.invokeExact(updCtx);
            h.updaterUpdateAffectersSubset.invokeExact(
                    updater, model, paramSet, (Object) glueMeshes, (Object) dirtyGlues, updCtx, glueIntensity);
        }
        return true;
    }

    static boolean isCurrentlyEditing(final EditSubtreeHandles h, final Object modelSource, final Object editMode)
            throws Throwable {
        if ((boolean) h.modelSourceIsEditing.invokeExact(modelSource)) {
            return true;
        }
        return editMode != null
                && h.editModeClass.isInstance(editMode)
                && (boolean) h.editModeIsEditing.invokeExact(editMode);
    }

    static void collectActiveEditSources(
            final EditSubtreeHandles h,
            final Object model,
            final Object editMode,
            final IdentityHashMap<Object, Boolean> dst)
            throws Throwable {
        dst.clear();
        if (editMode == null || !h.editModeMainClass.isInstance(editMode)) {
            return;
        }
        final Object selector = (Object) h.editModeMainGetSelector.invokeExact(editMode);
        if (selector == null) {
            return;
        }
        final Object selectedRaw = (Object) h.selectorGetSelectedObjects.invokeExact(selector);
        if (selectedRaw instanceof List<?> selectedList) {
            for (final Object src : selectedList) {
                if (src != null) {
                    dst.put(src, Boolean.TRUE);
                }
            }
        }
        final Object hovering = (Object) h.selectorGetHoveringObject.invokeExact(selector);
        if (hovering == null) {
            return;
        }
        final Object guid = (Object) h.selectionGetGuid.invokeExact(hovering);
        if (guid == null) {
            return;
        }
        if (h.deformerGuidClass.isInstance(guid)) {
            final Object deformer = (Object) h.modelGetDeformer.invokeExact(model, guid);
            if (deformer != null) {
                final Object src = (Object) h.deformerGetSource.invokeExact(deformer);
                if (src != null) {
                    dst.put(src, Boolean.TRUE);
                }
            }
        } else if (h.drawableGuidClass.isInstance(guid)) {
            final Object drawable = (Object) h.modelGetDrawable.invokeExact(model, guid);
            if (drawable != null && h.artMeshClass.isInstance(drawable)) {
                final Object src = (Object) h.meshGetSource.invokeExact(drawable);
                if (src != null) {
                    dst.put(src, Boolean.TRUE);
                }
            }
        }
    }

    static boolean hasDirtyArtPath(
            final EditModelTopologyCache c, final EditSubtreeWorkspace.FrameWorkspace ws, final int stamp) {
        if (!c.hasArtPaths) {
            return false;
        }
        for (final int depDefIdx : c.artPathDeformerIdx) {
            if (depDefIdx >= 0 && ws.dirtyDefStamp[depDefIdx] == stamp) {
                return true;
            }
        }
        return false;
    }

    static void collectDirtyMeshesFromDeformers(
            final EditModelTopologyCache c, final EditSubtreeWorkspace.FrameWorkspace ws, final int stamp) {
        for (int k = 0; k < ws.dirtyDefCount; k++) {
            final int defIdx = ws.dirtyDefList[k];
            for (final int m : c.deformerChildMeshes[defIdx]) {
                ws.markDirtyMesh(m, stamp);
            }
        }
    }

    static boolean validateMorphTargetsForReinterp(
            final EditModelTopologyCache c,
            final EditSubtreeHandles h,
            final HostOps acc,
            final EditSubtreeWorkspace.FrameWorkspace ws) {
        for (int k = 0; k < ws.needsReinterpCount; k++) {
            final int i = ws.needsReinterpList[k];
            final Object deformer = EditModelTopologyCache.deref(c.deformers[i]);
            if (deformer == null) {
                return false;
            }
            final Object src = acc.deformerGetSource(deformer);
            final List<?> targets = acc.sourceGetMorphTargets(src);
            if (targets != null && !targets.isEmpty() && h.morphTargetApply == null) {
                return false;
            }
        }
        return true;
    }

    static boolean materializeDirtyNodes(
            final EditModelTopologyCache c,
            final EditSubtreeWorkspace.FrameWorkspace ws,
            final int dagCount,
            final int initialDirtyMeshCount) {
        for (int k = 0; k < dagCount; k++) {
            final int defIdx = ws.dirtyDefDagOrder[k];
            final Object d = EditModelTopologyCache.deref(c.deformers[defIdx]);
            if (d == null) {
                return false;
            }
            ws.setResolvedDeformer(defIdx, d);
            final int pIdx = c.deformerParentIdx[defIdx];
            if (pIdx >= 0 && ws.resolvedDeformers[pIdx] == null) {
                final Object p = EditModelTopologyCache.deref(c.deformers[pIdx]);
                if (p == null) {
                    return false;
                }
                ws.setResolvedDeformer(pIdx, p);
            }
        }
        for (int pos = 0; pos < initialDirtyMeshCount; pos++) {
            final int mIdx = ws.dirtyMeshList[pos];
            final Object mesh = EditModelTopologyCache.deref(c.visibleMeshes[mIdx]);
            if (mesh == null) {
                return false;
            }
            ws.resolvedDirtyMeshes[pos] = mesh;
            ws.resolvedDirtyMeshParents[pos] = null;
            ws.resolvedDirtyMeshCount = pos + 1;
            final int pIdx = c.meshParentDeformerIdx[mIdx];
            if (pIdx >= 0) {
                Object p = ws.resolvedDeformers[pIdx];
                if (p == null) {
                    p = EditModelTopologyCache.deref(c.deformers[pIdx]);
                    if (p == null) {
                        return false;
                    }
                    ws.setResolvedDeformer(pIdx, p);
                }
                ws.resolvedDirtyMeshParents[pos] = p;
            }
        }
        return true;
    }

    static boolean refreshDirtyBaselines(
            final EditModelTopologyCache c,
            final EditSubtreeHandles h,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final boolean checkAllDefKf,
            final boolean meshKfMutated,
            final boolean anyGlueDirty,
            final int dirtyDefCount,
            final int dagCount,
            final EditSubtreeWorkspace.FrameWorkspace ws,
            final int stamp,
            final java.util.concurrent.atomic.LongAdder fullArrayHashes)
            throws Throwable {
        final int finalDirtyMeshes = ws.dirtyMeshCount;
        for (int k = 0; k < finalDirtyMeshes; k++) {
            final int m = ws.dirtyMeshList[k];
            final Object meshSrc = EditModelTopologyCache.deref(c.visibleMeshSources[m]);
            final boolean isSel = meshSrc != null && activeEditSources.containsKey(meshSrc);
            if (!c.recordMeshSnapshot(m, isSel, meshKfMutated || isSel, h, fullArrayHashes)) {
                return false;
            }
        }
        c.armAppearanceSkip(Thread.currentThread(), ws.dirtyMeshStamp, stamp, c.visibleMeshes.length);

        if (dirtyDefCount > 0 || anyGlueDirty) {
            c.nextEpoch++;
        }
        if (dirtyDefCount > 0) {
            final Long epochBoxed = Long.valueOf(c.nextEpoch);
            for (int k = 0; k < dagCount; k++) {
                final int i = ws.dirtyDefDagOrder[k];
                final Object src = EditModelTopologyCache.deref(c.deformerSources[i]);
                if (src == null) {
                    return false;
                }
                final boolean isSel = activeEditSources.containsKey(src);
                final boolean recomputeDefKf =
                        checkAllDefKf || isSel || (mutatedDefSources != null && mutatedDefSources.containsKey(src));
                if (!c.recordDeformerSnapshot(i, isSel, recomputeDefKf, h, fullArrayHashes)) {
                    return false;
                }
                c.deformerEpochs.put(ws.resolvedDeformers[i], epochBoxed);
                final int pIdx = c.deformerParentIdx[i];
                if (c.isRotation[i] && pIdx >= 0 && c.isRotation[pIdx]) {
                    c.deformerEpochs.put(ws.resolvedDeformers[pIdx], epochBoxed);
                }
            }
        }
        if (anyGlueDirty) {
            for (int k = 0; k < ws.dirtyGlueCount; k++) {
                c.recordGlueSnapshot(ws.dirtyGlueList[k], h);
            }
        }
        return true;
    }

    static boolean shouldSkipCleanArtMeshAppearance(
            final EditModelTopologyCache recent, final Object artMesh, final Object model) {
        if (recent == null
                || model == null
                || recent.skipThread != Thread.currentThread()
                || !recent.matchesModel(model)
                || (recent.activeDirtyMeshStampArray == null && recent.activeDirtyMeshes == null)
                || recent.visibleMeshes == null) {
            return false;
        }
        final Integer idx = recent.visibleMeshIndexByRef.get(artMesh);
        if (idx == null) {
            return false;
        }
        final int i = idx;
        final boolean skip;
        if (recent.activeDirtyMeshStampArray != null) {
            skip = i < recent.activeDirtyMeshStampArray.length
                    && recent.activeDirtyMeshStampArray[i] != recent.activeDirtyMeshStamp;
        } else {
            skip = i < recent.activeDirtyMeshes.length && !recent.activeDirtyMeshes[i];
        }
        if (--recent.remainingAppearanceChecks <= 0) {
            recent.disarmAppearanceSkip();
        }
        return skip;
    }

    /** Bounded ring buffer capturing recently mutated deformer keyform sources for O(1) stamp checks. */
    public static final class MutatedDeformerRegistry {

        private static final int RING_CAPACITY = 16;
        private static final int RING_MASK = RING_CAPACITY - 1;

        final AtomicLong epoch = new AtomicLong();
        private final WeakReference<Object>[] sources = EditModelTopologyCache.newWeakArray(RING_CAPACITY);
        private final long[] slotEpochs = new long[RING_CAPACITY];

        public synchronized void record(final Object source) {
            final long next = epoch.incrementAndGet();
            final int slot = (int) (next & RING_MASK);
            sources[slot] = EditModelTopologyCache.toWeakRef(source);
            slotEpochs[slot] = next;
        }

        public synchronized void recordAllDirty() {
            Arrays.fill(sources, null);
            record(null);
        }

        public synchronized void clear() {
            Arrays.fill(sources, null);
            Arrays.fill(slotEpochs, 0L);
            record(null);
        }

        synchronized int collectSince(final long sinceEpoch, final IdentityHashMap<Object, Boolean> outSources) {
            final long current = epoch.get();
            final long delta = current - sinceEpoch;
            if (delta < 0L || delta > RING_CAPACITY) {
                return -1;
            }
            for (long s = sinceEpoch + 1L; s <= current; s++) {
                final int slot = (int) (s & RING_MASK);
                final Object src = EditModelTopologyCache.deref(sources[slot]);
                if (slotEpochs[slot] != s || src == null) {
                    return -1;
                }
                outSources.put(src, Boolean.TRUE);
            }
            return outSources.size();
        }
    }
}
