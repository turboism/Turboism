package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Package-private zero-allocation deformer morph math, DAG topological ordering, and mutated-source
 * ring buffer collaborator for {@link EditSubtreeCoordinator}.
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
            final EditModelTopologyCache c, final EditSubtreeCoordinator.FrameWorkspace ws, final int stamp) {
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
            final EditSubtreeCompiledAccessors.HostOps acc) {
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
            final Object dst,
            final Object src,
            final boolean isWarp,
            final boolean isRotation,
            final EditSubtreeCompiledAccessors.HostOps acc) {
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

    static void copyColor(final Object dst, final Object src, final EditSubtreeCompiledAccessors.HostOps acc) {
        acc.colorSetA(dst, acc.colorGetA(src));
        acc.colorSetR(dst, acc.colorGetR(src));
        acc.colorSetG(dst, acc.colorGetG(src));
        acc.colorSetB(dst, acc.colorGetB(src));
    }

    static Object evaluateMorphInterval(
            final EditSubtreeCoordinator.MorphScratch scratch,
            final EditSubtreeCoordinator.MorphKeyEntry[] entries,
            final int count,
            final float paramVal,
            final Object lower,
            final boolean isWarp,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final Object defaultCopyInfo) {
        EditSubtreeCoordinator.MorphKeyEntry lowEntry = null;
        for (int i = count - 1; i >= 0; i--) {
            if (entries[i].keyValue <= paramVal) {
                lowEntry = entries[i];
                break;
            }
        }
        EditSubtreeCoordinator.MorphKeyEntry highEntry = null;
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

    static void clampDeformerForm(
            final Object form, final boolean isRotation, final EditSubtreeCompiledAccessors.HostOps acc) {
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
            final EditModelTopologyCache c,
            final Object[] resolvedDeformers,
            final int defIdx,
            final EditSubtreeCompiledAccessors.HostOps acc) {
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

    /** Bounded ring buffer capturing recently mutated deformer keyform sources for O(1) stamp checks. */
    static final class MutatedDeformerRegistry {

        private static final int RING_CAPACITY = 16;
        private static final int RING_MASK = RING_CAPACITY - 1;

        final AtomicLong epoch = new AtomicLong();
        private final WeakReference<Object>[] sources = EditModelTopologyCache.newWeakArray(RING_CAPACITY);
        private final long[] slotEpochs = new long[RING_CAPACITY];

        synchronized void record(final Object source) {
            final long next = epoch.incrementAndGet();
            final int slot = (int) (next & RING_MASK);
            sources[slot] = EditModelTopologyCache.toWeakRef(source);
            slotEpochs[slot] = next;
        }

        synchronized void recordAllDirty() {
            Arrays.fill(sources, null);
            record(null);
        }

        synchronized void clear() {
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
