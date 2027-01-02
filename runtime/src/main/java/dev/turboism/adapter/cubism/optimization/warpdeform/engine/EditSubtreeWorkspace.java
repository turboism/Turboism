package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Reusable per-thread workspace and morph scratch buffers for {@link EditSubtreeCoordinator}.
 */
public final class EditSubtreeWorkspace {

    private static final int INITIAL_MORPH_ENTRIES_CAP = 16;

    private EditSubtreeWorkspace() {}

    /** Per-thread lazily grown generational stamp and compact dirty-index workspace for zero-allocation steady frames. */
    public static final class FrameWorkspace {
        /** Field {@code frameStamp}. */
        public int frameStamp;

        int[] rootDirtyStamp = new int[0];
        int[] needsReinterpStamp = new int[0];
        /** Field {@code dirtyDefStamp}. */
        public int[] dirtyDefStamp = new int[0];
        /** Field {@code dirtyMeshStamp}. */
        public int[] dirtyMeshStamp = new int[0];
        /** Field {@code dirtyGlueStamp}. */
        public int[] dirtyGlueStamp = new int[0];

        int[] glueMeshAddedStamp = new int[0];
        int[] glueMeshQueuedStamp = new int[0];

        /** Field {@code rootDirtyList}. */
        public int[] rootDirtyList = new int[0];
        /** Field {@code rootDirtyCount}. */
        public int rootDirtyCount;

        int[] needsReinterpList = new int[0];
        int needsReinterpCount;
        int[] dirtyDefList = new int[0];
        /** Field {@code dirtyDefCount}. */
        public int dirtyDefCount;
        /** Field {@code dirtyDefDagOrder}. */
        public int[] dirtyDefDagOrder = new int[0];

        int dirtyDefDagCount;
        int[] dirtyMeshList = new int[0];
        int dirtyMeshCount;
        /** Field {@code dirtyGlueList}. */
        public int[] dirtyGlueList = new int[0];
        /** Field {@code dirtyGlueCount}. */
        public int dirtyGlueCount;

        int[] glueMeshQueue = new int[0];

        /** Field {@code resolvedDeformers}. */
        public Object[] resolvedDeformers = new Object[0];

        int[] touchedResolvedDefSlots = new int[0];
        /** Field {@code touchedResolvedDefCount}. */
        public int touchedResolvedDefCount;
        /** Field {@code resolvedDirtyMeshes}. */
        public Object[] resolvedDirtyMeshes = new Object[0];
        /** Field {@code resolvedDirtyMeshParents}. */
        public Object[] resolvedDirtyMeshParents = new Object[0];
        /** Field {@code resolvedDirtyMeshCount}. */
        public int resolvedDirtyMeshCount;

        /** Field {@code glueMeshesScratch}. */
        public final ArrayList<Object> glueMeshesScratch = new ArrayList<>();
        /** Field {@code dirtyGluesScratch}. */
        public final ArrayList<Object> dirtyGluesScratch = new ArrayList<>();

        /**
         * Executes {@code beginFrame}.
         * @param nDef nDef
         * @param nMesh nMesh
         * @param nAff nAff
         * @return result
         */
        public int beginFrame(final int nDef, final int nMesh, final int nAff) {
            ensureDeformerCapacity(nDef);
            ensureMeshCapacity(nMesh);
            ensureAffecterCapacity(nAff);
            if (frameStamp == Integer.MAX_VALUE) {
                Arrays.fill(rootDirtyStamp, 0);
                Arrays.fill(needsReinterpStamp, 0);
                Arrays.fill(dirtyDefStamp, 0);
                Arrays.fill(dirtyMeshStamp, 0);
                Arrays.fill(dirtyGlueStamp, 0);
                Arrays.fill(glueMeshAddedStamp, 0);
                Arrays.fill(glueMeshQueuedStamp, 0);
                frameStamp = 0;
            }
            frameStamp++;
            rootDirtyCount = 0;
            needsReinterpCount = 0;
            dirtyDefCount = 0;
            dirtyDefDagCount = 0;
            dirtyMeshCount = 0;
            dirtyGlueCount = 0;
            touchedResolvedDefCount = 0;
            resolvedDirtyMeshCount = 0;
            glueMeshesScratch.clear();
            dirtyGluesScratch.clear();
            return frameStamp;
        }

        void ensureDeformerCapacity(final int nDef) {
            if (rootDirtyStamp.length < nDef) {
                rootDirtyStamp = new int[nDef];
                needsReinterpStamp = new int[nDef];
                dirtyDefStamp = new int[nDef];
                rootDirtyList = new int[nDef];
                needsReinterpList = new int[nDef];
                dirtyDefList = new int[nDef];
                dirtyDefDagOrder = new int[nDef];
                resolvedDeformers = new Object[nDef];
                touchedResolvedDefSlots = new int[nDef];
            }
        }

        void ensureMeshCapacity(final int nMesh) {
            if (dirtyMeshStamp.length < nMesh) {
                dirtyMeshStamp = new int[nMesh];
                glueMeshAddedStamp = new int[nMesh];
                glueMeshQueuedStamp = new int[nMesh];
                dirtyMeshList = new int[nMesh];
                glueMeshQueue = new int[nMesh];
                resolvedDirtyMeshes = new Object[nMesh];
                resolvedDirtyMeshParents = new Object[nMesh];
            }
        }

        void ensureAffecterCapacity(final int nAff) {
            if (dirtyGlueStamp.length < nAff) {
                dirtyGlueStamp = new int[nAff];
                dirtyGlueList = new int[nAff];
            }
        }

        /**
         * Executes {@code markRootDirty}.
         * @param idx idx
         * @param stamp stamp
         * @param reinterp reinterp
         */
        public void markRootDirty(final int idx, final int stamp, final boolean reinterp) {
            if (rootDirtyStamp[idx] != stamp) {
                rootDirtyStamp[idx] = stamp;
                rootDirtyList[rootDirtyCount++] = idx;
            }
            if (dirtyDefStamp[idx] != stamp) {
                dirtyDefStamp[idx] = stamp;
                dirtyDefList[dirtyDefCount++] = idx;
            }
            if (reinterp && needsReinterpStamp[idx] != stamp) {
                needsReinterpStamp[idx] = stamp;
                needsReinterpList[needsReinterpCount++] = idx;
            }
        }

        /**
         * Executes {@code markDirtyDef}.
         * @param idx idx
         * @param stamp stamp
         * @return result
         */
        public boolean markDirtyDef(final int idx, final int stamp) {
            if (dirtyDefStamp[idx] != stamp) {
                dirtyDefStamp[idx] = stamp;
                dirtyDefList[dirtyDefCount++] = idx;
                return true;
            }
            return false;
        }

        /**
         * Executes {@code markDirtyMesh}.
         * @param idx idx
         * @param stamp stamp
         * @return result
         */
        public boolean markDirtyMesh(final int idx, final int stamp) {
            if (dirtyMeshStamp[idx] != stamp) {
                dirtyMeshStamp[idx] = stamp;
                dirtyMeshList[dirtyMeshCount++] = idx;
                return true;
            }
            return false;
        }

        /**
         * Executes {@code markDirtyGlue}.
         * @param idx idx
         * @param stamp stamp
         * @return result
         */
        public boolean markDirtyGlue(final int idx, final int stamp) {
            if (dirtyGlueStamp[idx] != stamp) {
                dirtyGlueStamp[idx] = stamp;
                dirtyGlueList[dirtyGlueCount++] = idx;
                return true;
            }
            return false;
        }

        /**
         * Executes {@code setResolvedDeformer}.
         * @param idx idx
         * @param deformer deformer
         */
        public void setResolvedDeformer(final int idx, final Object deformer) {
            if (resolvedDeformers[idx] == null) {
                touchedResolvedDefSlots[touchedResolvedDefCount++] = idx;
            }
            resolvedDeformers[idx] = deformer;
        }

        /** Executes {@code clearResolvedRefs}. */
        public void clearResolvedRefs() {
            for (int k = 0; k < touchedResolvedDefCount; k++) {
                resolvedDeformers[touchedResolvedDefSlots[k]] = null;
            }
            touchedResolvedDefCount = 0;
            for (int k = 0; k < resolvedDirtyMeshCount; k++) {
                resolvedDirtyMeshes[k] = null;
                resolvedDirtyMeshParents[k] = null;
            }
            resolvedDirtyMeshCount = 0;
            glueMeshesScratch.clear();
            dirtyGluesScratch.clear();
        }
    }

    /** Internal type {@code MorphKeyEntry}. */
    public static final class MorphKeyEntry {
        /** Field {@code form}. */
        public Object form;

        float keyValue;

        /**
         * Executes {@code set}.
         * @param form form
         * @param keyValue keyValue
         */
        public void set(final Object form, final float keyValue) {
            this.form = form;
            this.keyValue = keyValue;
        }

        static int compareValue(final MorphKeyEntry a, final MorphKeyEntry b) {
            return Float.compare(a.keyValue, b.keyValue);
        }
    }

    /** Internal type {@code MorphScratch}. */
    public static final class MorphScratch {
        private static final int WARP_SCRATCH_CAP = 16;

        /** Field {@code entries}. */
        public MorphKeyEntry[] entries;

        final Object[] blendedWarpForms = new Object[WARP_SCRATCH_CAP];
        final int[] blendedWarpLens = new int[WARP_SCRATCH_CAP];
        int blendedWarpCount;
        int blendedWarpCursor;
        final Object[] deltaWarpForms = new Object[WARP_SCRATCH_CAP];
        final int[] deltaWarpLens = new int[WARP_SCRATCH_CAP];
        int deltaWarpCount;
        int deltaWarpCursor;
        Object blendedRotForm;
        Object deltaRotForm;

        /** Creates a {@code MorphScratch} instance. */
        public MorphScratch() {
            entries = new MorphKeyEntry[INITIAL_MORPH_ENTRIES_CAP];
            for (int i = 0; i < entries.length; i++) {
                entries[i] = new MorphKeyEntry();
            }
        }

        void ensureCapacity(final int needed) {
            if (entries.length >= needed) {
                return;
            }
            final int oldLen = entries.length;
            entries = Arrays.copyOf(entries, Math.max(needed, oldLen * 2));
            for (int i = oldLen; i < entries.length; i++) {
                entries[i] = new MorphKeyEntry();
            }
        }

        /**
         * Executes {@code clearEntries}.
         * @param count count
         */
        public void clearEntries(final int count) {
            for (int i = 0; i < count; i++) {
                entries[i].form = null;
            }
        }

        Object obtainBlendedForm(
                final Object template, final boolean isWarp, final HostOps acc, final Object defaultCopyInfo) {
            if (defaultCopyInfo == null) {
                throw new IllegalStateException("Missing default CopyInfo for morph blend copy.");
            }
            if (isWarp) {
                final float[] pos = acc.warpFormGetPositions(template);
                final int len = pos == null ? -1 : pos.length;
                for (int i = 0; i < blendedWarpCount; i++) {
                    if (blendedWarpLens[i] == len
                            && blendedWarpForms[i] != null
                            && blendedWarpForms[i].getClass() == template.getClass()) {
                        return blendedWarpForms[i];
                    }
                }
                final Object copy = acc.formDeepCopy(template, defaultCopyInfo);
                final int slot;
                if (blendedWarpCount < WARP_SCRATCH_CAP) {
                    slot = blendedWarpCount++;
                } else {
                    slot = blendedWarpCursor;
                    blendedWarpCursor = (blendedWarpCursor + 1) % WARP_SCRATCH_CAP;
                }
                blendedWarpForms[slot] = copy;
                blendedWarpLens[slot] = len;
                return copy;
            }
            if (blendedRotForm == null) {
                blendedRotForm = acc.formDeepCopy(template, defaultCopyInfo);
            }
            return blendedRotForm;
        }

        Object obtainDeltaForm(
                final Object src, final boolean isWarp, final HostOps acc, final Object defaultCopyInfo) {
            if (isWarp) {
                final float[] srcPos = acc.warpFormGetPositions(src);
                final int len = srcPos == null ? -1 : srcPos.length;
                for (int i = 0; i < deltaWarpCount; i++) {
                    if (deltaWarpLens[i] == len
                            && deltaWarpForms[i] != null
                            && deltaWarpForms[i].getClass() == src.getClass()) {
                        final Object cached = deltaWarpForms[i];
                        final float[] dstPos = acc.warpFormGetPositions(cached);
                        if (srcPos != null && dstPos != null) {
                            System.arraycopy(srcPos, 0, dstPos, 0, len);
                        }
                        copyDeformerScalarsAndCoordType(cached, src, acc);
                        return cached;
                    }
                }
                final Object copy = acc.formDeepCopy(src, defaultCopyInfo);
                final int slot;
                if (deltaWarpCount < WARP_SCRATCH_CAP) {
                    slot = deltaWarpCount++;
                } else {
                    slot = deltaWarpCursor;
                    deltaWarpCursor = (deltaWarpCursor + 1) % WARP_SCRATCH_CAP;
                }
                deltaWarpForms[slot] = copy;
                deltaWarpLens[slot] = len;
                return copy;
            }
            if (deltaRotForm == null) {
                deltaRotForm = acc.formDeepCopy(src, defaultCopyInfo);
            } else {
                acc.formReinit(deltaRotForm, src, defaultCopyInfo);
            }
            return deltaRotForm;
        }

        private static void copyDeformerScalarsAndCoordType(final Object dst, final Object src, final HostOps acc) {
            acc.deformerFormSetOpacity(dst, acc.deformerFormGetOpacity(src));
            copyColor(acc.deformerFormGetMultiplyColor(dst), acc.deformerFormGetMultiplyColor(src), acc);
            copyColor(acc.deformerFormGetScreenColor(dst), acc.deformerFormGetScreenColor(src), acc);
            final Object coordType = acc.deformerFormGetCoordType(src);
            if (coordType != null) {
                acc.deformerFormSetCoordType(dst, coordType);
            }
        }

        private static void copyColor(final Object dst, final Object src, final HostOps acc) {
            acc.colorSetA(dst, acc.colorGetA(src));
            acc.colorSetR(dst, acc.colorGetR(src));
            acc.colorSetG(dst, acc.colorGetG(src));
            acc.colorSetB(dst, acc.colorGetB(src));
        }
    }
}
