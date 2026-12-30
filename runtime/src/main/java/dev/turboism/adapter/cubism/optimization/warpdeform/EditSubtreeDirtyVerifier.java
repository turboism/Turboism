package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCoordinator.FrameWorkspace;
import dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCoordinator.MorphKeyEntry;
import dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCoordinator.MorphScratch;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Package-private dirty-deformer detection, local-mesh verification, glue closure, and morph
 * re-interpolation collaborator for {@link EditSubtreeCoordinator}.
 */
final class EditSubtreeDirtyVerifier {

    private static final float ZERO_F = 0.0f;
    private static final float UNIT_SCALE = 1.0f;
    private static final float NEG_ONE = -1.0f;

    private final EditSubtreeCoordinator coord;

    EditSubtreeDirtyVerifier(final EditSubtreeCoordinator coord) {
        this.coord = coord;
    }

    boolean detectSingleDeformerDirty(
            final EditModelTopologyCache c,
            final int i,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        final Object d = EditModelTopologyCache.deref(c.deformers[i]);
        final Object src = EditModelTopologyCache.deref(c.deformerSources[i]);
        if (d == null || src == null) {
            return false;
        }
        if (acc.deformerGetAnimatedForm(d) != null || acc.deformerGetLocalAnimatedForm(d) != null) {
            return false;
        }
        if (!c.isWarp[i] && !c.isRotation[i]) {
            return false;
        }
        if (c.deformerParentIdx[i] >= 0 && acc.deformerGetDeformedForm(d) == null) {
            return false;
        }
        final int srcVer = acc.sourceGetUpdateVersion(src);
        final int copiedVer = acc.deformerGetCopiedUpdateVersion(d);
        final boolean mutatedHook = mutatedDefSources != null && mutatedDefSources.containsKey(src);
        final boolean checkKf = checkAllDefKeyforms || activeEditSources.containsKey(src) || mutatedHook;
        final int kfStamp =
                checkKf ? EditModelTopologyCache.computeKeyformVersionStamp(src, acc) : c.lastDefKeyformVersionStamp[i];
        boolean versionOrKeyformChanged = mutatedHook
                || srcVer != c.lastDefSourceUpdateVer[i]
                || copiedVer != srcVer
                || kfStamp != c.lastDefKeyformVersionStamp[i];

        boolean formMutated = versionOrKeyformChanged || acc.deformerGetDirtyDeformedForm(d);
        final Object form = acc.deformerGetInterpolatedForm(d);
        if (!formMutated
                && (!EditModelTopologyCache.matchesWeakRef(c.lastDefInterpForm[i], form)
                        || (form != null && acc.formGetEditVersion(form) != c.lastDefInterpEditVer[i]))) {
            formMutated = true;
        }
        if (!versionOrKeyformChanged && activeEditSources.containsKey(src)) {
            final EditModelTopologyCache.SelectedDeformerBaseline sb = c.selectedDeformerBaselines.get(src);
            if (sb == null) {
                // First frame seeing this selected deformer evaluates its subtree once and records baseline.
                versionOrKeyformChanged = true;
                formMutated = true;
            } else {
                final int diff = sb.diff(src, form, c.isWarp[i], c.isRotation[i], coord.h, coord.fullArrayHashes);
                if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_KEYFORM) {
                    versionOrKeyformChanged = true;
                    formMutated = true;
                } else if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_LOCAL) {
                    formMutated = true;
                }
            }
        }
        // Canvas edits can change descendant geometry without changing local forms or keyform versions.
        final boolean refreshCanvas = c.lastEditing && c.isWarp[i] && activeEditSources.containsKey(src);
        if (formMutated || refreshCanvas) {
            final boolean reinterp = versionOrKeyformChanged
                    || (coord.h != null
                            && !(boolean)
                                    coord.h.updaterOptimizeUpdateParam.invokeExact(coord.h.updaterInstance.get()));
            ws.markRootDirty(i, stamp, reinterp);
        }
        return true;
    }

    boolean detectDirtyRootDeformers(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final long startLocalDeformerEpoch,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final boolean[] rootDirty,
            final boolean[] needsReinterp,
            final boolean[] dirtyDef)
            throws Throwable {
        EditSubtreeMorphAndDagSupport.pruneUnselected(c.selectedDeformerBaselines, activeEditSources);
        final boolean canPrune = coord.isDeformerEpochGatingReady()
                && c.unsupportedDeformerCount == 0
                && c.missingChildDeformedFormCount == 0
                && c.animatedDeformerCount == 0
                && !checkAllDefKeyforms
                && startLocalDeformerEpoch == c.lastLocalDeformerEpoch;
        if (canPrune) {
            coord.deformerEpochFastPathHits.increment();
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.deformerIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int i : indices) {
                        if (!detectSingleDeformerDirty(
                                c,
                                i,
                                activeEditSources,
                                false,
                                mutatedDefSources,
                                acc,
                                rootDirty,
                                needsReinterp,
                                dirtyDef)) {
                            return false;
                        }
                    }
                }
            }
            if (mutatedDefSources != null && !mutatedDefSources.isEmpty()) {
                for (final Object mutatedSrc : mutatedDefSources.keySet()) {
                    if (activeEditSources.containsKey(mutatedSrc)) {
                        continue;
                    }
                    final int[] indices = c.deformerIndicesBySource.get(mutatedSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int i : indices) {
                        if (!detectSingleDeformerDirty(
                                c,
                                i,
                                activeEditSources,
                                false,
                                mutatedDefSources,
                                acc,
                                rootDirty,
                                needsReinterp,
                                dirtyDef)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }
        coord.deformerFullScanFallbacks.increment();
        for (int i = 0; i < c.deformers.length; i++) {
            if (!detectSingleDeformerDirty(
                    c,
                    i,
                    activeEditSources,
                    checkAllDefKeyforms,
                    mutatedDefSources,
                    acc,
                    rootDirty,
                    needsReinterp,
                    dirtyDef)) {
                return false;
            }
        }
        return true;
    }

    boolean detectSingleDeformerDirty(
            final EditModelTopologyCache c,
            final int i,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final boolean[] rootDirty,
            final boolean[] needsReinterp,
            final boolean[] dirtyDef)
            throws Throwable {
        final Object d = EditModelTopologyCache.deref(c.deformers[i]);
        final Object src = EditModelTopologyCache.deref(c.deformerSources[i]);
        if (d == null || src == null) {
            return false;
        }
        if (acc.deformerGetAnimatedForm(d) != null || acc.deformerGetLocalAnimatedForm(d) != null) {
            return false;
        }
        if (!c.isWarp[i] && !c.isRotation[i]) {
            return false;
        }
        if (c.deformerParentIdx[i] >= 0 && acc.deformerGetDeformedForm(d) == null) {
            return false;
        }
        final int srcVer = acc.sourceGetUpdateVersion(src);
        final int copiedVer = acc.deformerGetCopiedUpdateVersion(d);
        final boolean mutatedHook = mutatedDefSources != null && mutatedDefSources.containsKey(src);
        final boolean checkKf = checkAllDefKeyforms || activeEditSources.containsKey(src) || mutatedHook;
        final int kfStamp =
                checkKf ? EditModelTopologyCache.computeKeyformVersionStamp(src, acc) : c.lastDefKeyformVersionStamp[i];
        boolean versionOrKeyformChanged = mutatedHook
                || srcVer != c.lastDefSourceUpdateVer[i]
                || copiedVer != srcVer
                || kfStamp != c.lastDefKeyformVersionStamp[i];

        boolean formMutated = versionOrKeyformChanged || acc.deformerGetDirtyDeformedForm(d);
        final Object form = acc.deformerGetInterpolatedForm(d);
        if (!formMutated
                && (!EditModelTopologyCache.matchesWeakRef(c.lastDefInterpForm[i], form)
                        || (form != null && acc.formGetEditVersion(form) != c.lastDefInterpEditVer[i]))) {
            formMutated = true;
        }
        if (!versionOrKeyformChanged && activeEditSources.containsKey(src)) {
            final EditModelTopologyCache.SelectedDeformerBaseline sb = c.selectedDeformerBaselines.get(src);
            if (sb == null) {
                // First frame seeing this selected deformer evaluates its subtree once and records baseline.
                versionOrKeyformChanged = true;
                formMutated = true;
            } else {
                final int diff = sb.diff(src, form, c.isWarp[i], c.isRotation[i], coord.h, coord.fullArrayHashes);
                if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_KEYFORM) {
                    versionOrKeyformChanged = true;
                    formMutated = true;
                } else if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_LOCAL) {
                    formMutated = true;
                }
            }
        }
        // Canvas edits can change descendant geometry without changing local forms or keyform versions.
        final boolean refreshCanvas = c.lastEditing && c.isWarp[i] && activeEditSources.containsKey(src);
        if (formMutated || refreshCanvas) {
            rootDirty[i] = true;
            dirtyDef[i] = true;
            needsReinterp[i] = versionOrKeyformChanged
                    || (coord.h != null
                            && !(boolean)
                                    coord.h.updaterOptimizeUpdateParam.invokeExact(coord.h.updaterInstance.get()));
        }
        return true;
    }

    boolean verifyLocalMeshesUnchanged(
            final EditModelTopologyCache c,
            final int nMesh,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startMeshKfEpoch,
            final long startGridEpoch,
            final long startLocalMeshEpoch,
            final long startDirectMeshEpoch)
            throws Throwable {
        if (startDirectMeshEpoch != c.lastDirectLocalMeshEpoch) {
            return false;
        }
        final EditSubtreeCompiledAccessors.HostOps acc = coord.h.acc;
        EditSubtreeMorphAndDagSupport.pruneUnselected(c.selectedMeshBaselines, activeEditSources);
        final boolean hasParentGuidHandle = coord.h.controllableSourceGetParentGuid != null;
        final boolean noMeshEpochsChanged = c.emptyOrNullGMeshCount == 0
                && startLocalMeshEpoch == c.lastLocalMeshEpoch
                && startMeshKfEpoch == c.lastMeshKeyformEpoch
                && startGridEpoch == c.lastGridMutationEpoch;
        if (noMeshEpochsChanged) {
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.visibleMeshIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int m : indices) {
                        if (!verifySingleLocalMeshUnchanged(c, m, false, hasParentGuidHandle, activeEditSources, acc)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }
        final WeakReference<Object>[] partSources = c.partSources;
        final boolean[] partVisHierarchy = c.partVisHierarchy;
        for (int p = 0; p < partSources.length; p++) {
            final WeakReference<Object> pSrcRef = partSources[p];
            if (pSrcRef != null) {
                final Object pSrc = pSrcRef.get();
                if (pSrc == null) {
                    return false;
                }
                partVisHierarchy[p] = acc.controllableSourceIsVisibleHierarchy(pSrc);
            } else {
                partVisHierarchy[p] = false;
            }
        }
        final boolean checkAllKeyforms =
                startMeshKfEpoch != c.lastMeshKeyformEpoch || startGridEpoch != c.lastGridMutationEpoch;
        for (int m = 0; m < nMesh; m++) {
            if (!verifySingleLocalMeshUnchanged(c, m, checkAllKeyforms, hasParentGuidHandle, activeEditSources, acc)) {
                return false;
            }
        }
        return true;
    }

    private boolean verifySingleLocalMeshUnchanged(
            final EditModelTopologyCache c,
            final int m,
            final boolean checkAllKeyforms,
            final boolean hasParentGuidHandle,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final EditSubtreeCompiledAccessors.HostOps acc)
            throws Throwable {
        final Object mesh = EditModelTopologyCache.deref(c.visibleMeshes[m]);
        final Object src = EditModelTopologyCache.deref(c.visibleMeshSources[m]);
        if (mesh == null || src == null) {
            return false;
        }
        if (acc.meshGetAnimatedForm(mesh) != null || acc.meshGetLocalAnimatedForm(mesh) != null) {
            return false;
        }
        if (acc.meshGetDeformedForm(mesh) == null && c.meshParentDeformerIdx[m] >= 0) {
            return false;
        }
        final int kfCount;
        final boolean isSelected = activeEditSources.containsKey(src);
        if (checkAllKeyforms || isSelected) {
            final List<?> keyforms = acc.sourceGetKeyforms(src);
            kfCount = keyforms == null ? 0 : keyforms.size();
            if (kfCount != c.lastMeshKeyformCount[m]
                    || EditModelTopologyCache.computeKeyformVersionStamp(src, coord.h)
                            != c.lastMeshKeyformVersionStamp[m]) {
                return false;
            }
        }
        if (acc.meshSourceGetMeshVersion(src) != c.lastMeshVer[m]
                || acc.meshGetCopiedMeshVersion(mesh) != c.lastMeshCopiedVer[m]
                || acc.meshGetDrawOrder(mesh) != c.lastMeshDrawOrder[m]) {
            return false;
        }
        final boolean srcVisible = acc.controllableSourceIsVisible(src);
        final int parentPartIdx = c.meshParentPartIdx[m];
        final boolean visHierarchy;
        if (hasParentGuidHandle) {
            final Object parentGuid = acc.controllableSourceGetParentGuid(src);
            if (parentPartIdx >= 0 && EditModelTopologyCache.matchesWeakRef(c.lastMeshParentGuid[m], parentGuid)) {
                visHierarchy = srcVisible && c.partVisHierarchy[parentPartIdx];
            } else if (parentPartIdx < 0 && parentGuid == null) {
                visHierarchy = acc.controllableSourceIsVisibleHierarchy(src);
            } else {
                return false;
            }
        } else {
            visHierarchy = acc.controllableSourceIsVisibleHierarchy(src);
        }
        if (srcVisible != c.lastMeshVisible[m] || visHierarchy != c.lastMeshVisHierarchy[m]) {
            return false;
        }
        final Object form = acc.meshGetInterpolatedForm(mesh);
        if (!EditModelTopologyCache.matchesWeakRef(c.lastMeshInterpForm[m], form)
                || (form != null && acc.formGetEditVersion(form) != c.lastMeshInterpEditVer[m])) {
            return false;
        }
        if (isSelected) {
            final EditModelTopologyCache.SelectedMeshBaseline mb = c.selectedMeshBaselines.get(src);
            if (mb == null || !mb.matches(src, form, coord.h, coord.fullArrayHashes)) {
                return false;
            }
        }
        final Object container = acc.meshGetContainer(mesh);
        final Object gmesh = container == null ? null : acc.meshContainerGetMesh(container);
        final float[] gPos = gmesh == null ? null : acc.meshBaseGetPositions(gmesh);
        if (gPos != c.lastMeshGMeshPosRefs[m]) {
            if (c.lastMeshGMeshPosRefs[m] != null
                    && c.lastMeshGMeshPosRefs[m].length == 0
                    && gPos != null
                    && gPos.length > 0) {
                // Adopt initial GMesh2 allocation made after first post-baseline updateModel loop.
                c.lastMeshGMeshPosRefs[m] = gPos;
                c.emptyOrNullGMeshCount--;
            } else {
                return false;
            }
        }
        return true;
    }

    boolean computeDirtyGlueClosure(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startGlueMutationEpoch,
            final long startGridEpoch,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        return computeDirtyGlueClosure(
                c, activeEditSources, startGlueMutationEpoch, startGridEpoch, coord.h.acc, ws, stamp);
    }

    boolean computeDirtyGlueClosure(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startGlueMutationEpoch,
            final long startGridEpoch,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        final int[] meshQueue = ws.glueMeshQueue;
        int qHead = 0;
        int qTail = 0;
        final boolean canPrune = coord.isGlueEpochGatingReady()
                && startGlueMutationEpoch == c.lastGlueMutationEpoch
                && startGridEpoch == c.lastGridMutationEpoch;
        if (canPrune) {
            coord.glueEpochFastPathHits.increment();
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.glueIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int g : indices) {
                        if (c.isGlueDirty(g, acc)) {
                            ws.markDirtyGlue(g, stamp);
                            final int a = c.glueMeshAVisibleIdx[g];
                            final int b = c.glueMeshBVisibleIdx[g];
                            if (a >= 0 && ws.glueMeshQueuedStamp[a] != stamp) {
                                ws.glueMeshQueuedStamp[a] = stamp;
                                meshQueue[qTail++] = a;
                            }
                            if (b >= 0 && ws.glueMeshQueuedStamp[b] != stamp) {
                                ws.glueMeshQueuedStamp[b] = stamp;
                                meshQueue[qTail++] = b;
                            }
                        }
                    }
                }
            }
            for (int k = 0; k < ws.dirtyMeshCount; k++) {
                final int m = ws.dirtyMeshList[k];
                if (ws.glueMeshQueuedStamp[m] != stamp) {
                    ws.glueMeshQueuedStamp[m] = stamp;
                    meshQueue[qTail++] = m;
                }
            }
        } else {
            coord.glueFullScanFallbacks.increment();
            for (int g = 0; g < c.affecters.length; g++) {
                final boolean ownDirty = c.isGlueDirty(g, acc);
                final int a = c.glueMeshAVisibleIdx[g];
                final int b = c.glueMeshBVisibleIdx[g];
                if (ownDirty
                        || (a >= 0 && ws.dirtyMeshStamp[a] == stamp)
                        || (b >= 0 && ws.dirtyMeshStamp[b] == stamp)) {
                    ws.markDirtyGlue(g, stamp);
                    if (a >= 0 && ws.glueMeshQueuedStamp[a] != stamp) {
                        ws.glueMeshQueuedStamp[a] = stamp;
                        meshQueue[qTail++] = a;
                    }
                    if (b >= 0 && ws.glueMeshQueuedStamp[b] != stamp) {
                        ws.glueMeshQueuedStamp[b] = stamp;
                        meshQueue[qTail++] = b;
                    }
                }
            }
        }
        while (qHead < qTail) {
            final int m = meshQueue[qHead++];
            final int[] glues = c.meshGlueAdjacency[m];
            if (glues == null) {
                continue;
            }
            for (final int g : glues) {
                if (ws.markDirtyGlue(g, stamp)) {
                    final int a = c.glueMeshAVisibleIdx[g];
                    final int b = c.glueMeshBVisibleIdx[g];
                    if (a >= 0 && ws.glueMeshQueuedStamp[a] != stamp) {
                        ws.glueMeshQueuedStamp[a] = stamp;
                        meshQueue[qTail++] = a;
                    }
                    if (b >= 0 && ws.glueMeshQueuedStamp[b] != stamp) {
                        ws.glueMeshQueuedStamp[b] = stamp;
                        meshQueue[qTail++] = b;
                    }
                }
            }
        }
        return ws.dirtyGlueCount > 0;
    }

    void reinterpolateDeformer(
            final Object deformer,
            final boolean hasParent,
            final boolean isWarp,
            final boolean isRotation,
            final Object paramSet,
            final Object updCtx)
            throws Throwable {
        final EditSubtreeCompiledAccessors.HostOps acc = coord.h.acc;
        final Object src = acc.deformerGetSource(deformer);
        final int srcVer = acc.sourceGetUpdateVersion(src);
        final int copiedVer = acc.deformerGetCopiedUpdateVersion(deformer);
        if (copiedVer != srcVer) {
            // Respect native deformedForm clearing so external Bezier drag baselines never alias mutated buffers.
            coord.h.sourceReinitInstance.invokeExact(src, deformer);
        }
        final Object interpForm = acc.deformerGetInterpolatedForm(deformer);
        if (interpForm != null) {
            Object gridSrc = acc.sourceGetExtKeyformGrid(src);
            if (gridSrc == null) {
                gridSrc = acc.sourceGetKeyformGrid(src);
            }
            if (gridSrc != null) {
                coord.h.deformerFormInterpolate.invokeExact(interpForm, gridSrc, paramSet, updCtx);
                acc.deformerFormSetCoordType(interpForm, acc.sourceGetCoordType(src));
            }
        }
        if (coord.h.morphTargetApply != null) {
            final List<?> targets = acc.sourceGetMorphTargets(src);
            if (targets != null && !targets.isEmpty()) {
                final List<?> params = acc.paramSetGetParameters(paramSet);
                applyMorphTargetsFast(deformer, src, interpForm, targets, params, isWarp, isRotation, acc);
            }
        }
        acc.deformerSetDirtyDeformedForm(deformer, true);
    }

    private void applyMorphTargetsFast(
            final Object deformer,
            final Object src,
            final Object interpForm,
            final List<?> targets,
            final List<?> params,
            final boolean isWarp,
            final boolean isRotation,
            final EditSubtreeCompiledAccessors.HostOps acc)
            throws Throwable {
        final Object morphTargetInstance = coord.h.morphTargetInstance.get();
        if (interpForm == null || params == null) {
            coord.h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
            return;
        }
        final Object morphTargetUtilsInstance = coord.h.morphTargetUtilsInstance.get();
        final Object copyInfoDefault = coord.h.copyInfoDefault.get();
        if (morphTargetUtilsInstance == null
                || coord.h.morphTargetUseExtended == null
                || coord.h.morphTargetResolveBaseForm == null
                || coord.h.morphTargetSetGetList == null
                || coord.h.morphTargetSetGetConstraintSet == null
                || coord.h.morphTargetConstraintGetByParam == null
                || coord.h.morphItemGetParameterGuid == null
                || coord.h.morphItemGetKeyValue == null
                || coord.h.morphItemGetKeyform == null
                || copyInfoDefault == null) {
            coord.h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
            return;
        }
        final boolean useExtended = (boolean) coord.h.morphTargetUseExtended.invokeExact(morphTargetUtilsInstance, src);
        Object morphSet = useExtended ? acc.sourceGetExtMorphSet(src) : null;
        if (morphSet == null) {
            morphSet = acc.sourceGetMorphSet(src);
        }
        if (morphSet == null) {
            coord.h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
            return;
        }
        final Object constraintSet = coord.h.morphTargetSetGetConstraintSet.invokeExact(morphSet);
        final Object keyFormMorphCompanion = coord.h.keyFormMorphCompanion.get();
        final Object lower = coord.h.morphTargetResolveBaseForm.invokeExact(keyFormMorphCompanion, src);
        final MorphScratch scratch = coord.morphScratch.get();
        final int targetCount = targets.size();
        final int paramCount = params.size();

        for (int pIdx = 0; pIdx < paramCount; pIdx++) {
            final Object param = params.get(pIdx);
            final Object paramGuid = acc.paramGetGuid(param);
            if (!targetsContainGuid(targets, targetCount, paramGuid)) {
                continue;
            }
            // Verified host handle returns List<Object> of keyform morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> kfMorphs =
                    (List<Object>) (Object) coord.h.morphTargetSetGetList.invokeExact(morphSet, paramGuid);
            if (kfMorphs == null || kfMorphs.isEmpty() || lower == null) {
                continue;
            }
            final Object paramSrc = acc.paramGetSource(param);
            final Object paramSrcGuid = acc.paramSourceGetGuid(paramSrc);
            final float paramMaxVal = acc.paramSourceGetMaxValue(paramSrc);
            final float paramVal = acc.paramGetValue(param);
            final int entryCount = buildSortedMorphEntries(scratch, kfMorphs, paramSrcGuid, paramMaxVal, lower);
            final Object blendedMorph;
            try {
                if (entryCount < 2) {
                    blendedMorph = lower;
                } else {
                    blendedMorph = EditSubtreeMorphAndDagSupport.evaluateMorphInterval(
                            scratch, scratch.entries, entryCount, paramVal, lower, isWarp, acc, copyInfoDefault);
                }
            } finally {
                scratch.clearEntries(entryCount);
            }

            float weight = UNIT_SCALE;
            if (constraintSet != null) {
                // Verified host handle returns List<Object> of morph target constraints.
                @SuppressWarnings("unchecked")
                final List<Object> constraints = (List<Object>)
                        (Object) coord.h.morphTargetConstraintGetByParam.invokeExact(constraintSet, paramGuid);
                if (constraints != null && !constraints.isEmpty()) {
                    final Object morphConstraintEvalInstance = coord.h.morphConstraintEvalInstance.get();
                    if (coord.h.morphConstraintEval == null || morphConstraintEvalInstance == null) {
                        // Fall back cleanly when constraint evaluator helper is unavailable.
                        coord.h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
                        return;
                    }
                    final Float evaluated = (Float) (Object) coord.h.morphConstraintEval.invokeExact(
                            morphConstraintEvalInstance, (Object) constraints, (Object) params);
                    if (evaluated != null) {
                        weight = evaluated;
                    }
                }
            }

            final Object delta = scratch.obtainDeltaForm(blendedMorph, isWarp, acc, copyInfoDefault);
            acc.formBlend(delta, lower, NEG_ONE);
            acc.formPostBlend(delta);
            acc.formBlend(interpForm, delta, weight);
            acc.formPostBlend(interpForm);
        }

        final Object existingPreClamp = acc.deformerGetPreClampMorphedForm(deformer);
        if (EditSubtreeMorphAndDagSupport.canReuseDeformerFormInPlace(
                existingPreClamp, interpForm, lower, isWarp, acc)) {
            EditSubtreeMorphAndDagSupport.copyDeformerFormInPlace(
                    existingPreClamp, interpForm, isWarp, isRotation, acc);
        } else {
            acc.deformerSetPreClampMorphedForm(deformer, acc.formDeepCopy(interpForm, copyInfoDefault));
        }
        EditSubtreeMorphAndDagSupport.clampDeformerForm(interpForm, isRotation, acc);
    }

    private boolean targetsContainGuid(final List<?> targets, final int size, final Object paramGuid) throws Throwable {
        for (int i = 0; i < size; i++) {
            final Object itemGuid = coord.h.morphItemGetParameterGuid.invokeExact(targets.get(i));
            if (paramGuid.equals(itemGuid)) {
                return true;
            }
        }
        return false;
    }

    private int buildSortedMorphEntries(
            final MorphScratch scratch,
            final List<Object> kfMorphs,
            final Object paramSrcGuid,
            final float paramMaxVal,
            final Object lower)
            throws Throwable {
        final int kfSize = kfMorphs.size();
        scratch.ensureCapacity(kfSize + 1);
        int count = 0;
        for (int i = 0; i < kfSize; i++) {
            final Object item = kfMorphs.get(i);
            final Object itemGuid = coord.h.morphItemGetParameterGuid.invokeExact(item);
            if (!paramSrcGuid.equals(itemGuid)) {
                continue;
            }
            final Object kf = coord.h.morphItemGetKeyform.invokeExact(item);
            if (kf == null) {
                continue;
            }
            final Float keyVal = (Float) (Object) coord.h.morphItemGetKeyValue.invokeExact(item);
            final float v = keyVal != null ? keyVal : paramMaxVal;
            scratch.entries[count++].set(kf, v);
        }
        scratch.entries[count++].set(lower, ZERO_F);
        if (count > 1) {
            Arrays.sort(scratch.entries, 0, count, MorphKeyEntry::compareValue);
        }
        return count;
    }
}
