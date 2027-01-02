package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cross-frame deformer topology and affecter-safety cache entry bound to
 * {@code (model, source, documentModified, externalMutationVersion)}.
 */
record DeformerTopology(
        Object model,
        Object source,
        long documentModified,
        long externalMutationVersion,
        Map<Object, List<Object>> childrenByParent,
        Map<Object, Object> parentByDeformer,
        boolean structuralUnsafe,
        boolean hasGlueAffecters) {

    boolean matches(
            final Object model, final Object source, final long documentModified, final long externalMutationVersion) {
        return this.model == model
                && this.source == source
                && this.documentModified == documentModified
                && this.externalMutationVersion == externalMutationVersion;
    }

    boolean isUnsafe(final boolean affecterReuseEnabled) {
        return structuralUnsafe || (hasGlueAffecters && !affecterReuseEnabled);
    }

    static DeformerTopology build(
            final Object model,
            final BaselineSlot current,
            final Object noParentSentinel,
            final Class<?> glueType,
            final MethodHandle getAllDeformers,
            final MethodHandle getDeformerGuid,
            final MethodHandle getTargetDeformerGuid,
            final MethodHandle getDeformer,
            final MethodHandle getAllArtPaths,
            final MethodHandle getAllAffecters)
            throws Throwable {
        final Map<Object, Object> byGuid = new HashMap<>();
        final List<Object> deformers = new ArrayList<>();
        final Object all = (Object) getAllDeformers.invokeExact(model);
        if (all instanceof List<?> list) {
            for (final Object candidate : list) {
                if (candidate == null) continue;
                deformers.add(candidate);
                final Object guid = (Object) getDeformerGuid.invokeExact(candidate);
                if (guid != null) {
                    byGuid.put(guid, candidate);
                }
            }
        }
        final Map<Object, List<Object>> childrenByParent = new IdentityHashMap<>(deformers.size());
        final Map<Object, Object> parentByDeformer = new IdentityHashMap<>(deformers.size());
        for (final Object candidate : deformers) {
            final Object targetGuid = (Object) getTargetDeformerGuid.invokeExact(candidate);
            if (targetGuid == null) {
                parentByDeformer.put(candidate, noParentSentinel);
                continue;
            }
            Object parent = byGuid.get(targetGuid);
            if (parent == null) {
                parent = (Object) getDeformer.invokeExact(model, targetGuid);
            }
            if (parent == null || parent == candidate) {
                parentByDeformer.put(candidate, noParentSentinel);
                continue;
            }
            parentByDeformer.put(candidate, parent);
            childrenByParent.computeIfAbsent(parent, key -> new ArrayList<>(2)).add(candidate);
        }
        final boolean structuralUnsafe;
        final boolean hasGlueAffecters;
        final Object paths = (Object) getAllArtPaths.invokeExact(model);
        final Object affecters = (Object) getAllAffecters.invokeExact(model);
        if (!(paths instanceof List) || !(affecters instanceof List<?> affecterList)) {
            structuralUnsafe = true;
            hasGlueAffecters = false;
        } else if (affecterList.isEmpty()) {
            structuralUnsafe = false;
            hasGlueAffecters = false;
        } else {
            boolean unknown = glueType == null;
            if (!unknown) {
                for (final Object affecter : affecterList) {
                    if (affecter == null || !glueType.isInstance(affecter)) {
                        unknown = true;
                        break;
                    }
                }
            }
            structuralUnsafe = unknown;
            hasGlueAffecters = !unknown;
        }
        return new DeformerTopology(
                model,
                current.valid ? current.source : null,
                current.valid ? current.modified : Long.MIN_VALUE,
                current.valid ? current.externalMutationVersion : Long.MIN_VALUE,
                childrenByParent,
                parentByDeformer,
                structuralUnsafe,
                hasGlueAffecters);
    }
}
