package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.reflect.HostHandles;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private collaborator handling ID/GUID deduplication and cross-object reference remapping
 * during modal-free part-package import.
 */
final class VerifiedPartPackageReferenceRemapper {

    private static final System.Logger LOG = System.getLogger(VerifiedPartPackageReferenceRemapper.class.getName());

    private VerifiedPartPackageReferenceRemapper() {}

    static void remapReferences(
            final GeneratedPartPackageImportCallSites sites,
            final Object model,
            final Object modelSource,
            final Object exportData,
            final Object idRemapper,
            final Object clipboardContext,
            final boolean hasAliasSelectors,
            final boolean failOnUnresolvedClipMask) {
        final Object modelHandler = sites.fileModelHandler().invoke(modelSource);
        // Cubism ModelHandler.c() allocates a fresh ID table snapshot per call across 5.0.00..5.3.05;
        // guard against a host returning the same live instance before mutating combinedIdTable.
        final Object existingIdTable = sites.fileModelHandlerIdTable().invoke(modelHandler);
        final Object combinedIdTable = sites.fileModelHandlerIdTable().invoke(modelHandler);
        if (existingIdTable == null || combinedIdTable == null) {
            throw new IllegalStateException("Host ModelHandler returned a null ID table during part package import");
        }
        if (combinedIdTable == existingIdTable) {
            throw new IllegalStateException("Host ModelHandler returned the same ID table instance on repeated calls; "
                    + "refusing to mutate shared ID table");
        }

        final List<?> copyObjects =
                asList(sites.filePartPackageDataCopyObjects().invoke(exportData));
        final List<?> targetDeformers =
                asList(sites.filePartPackageDataTargetDeformers().invoke(exportData));

        for (Object obj : copyObjects) {
            final Object id = sites.fileObjectGetId().invoke(obj);
            if (id != null) {
                sites.filePartPackageIdTableAdd().invoke(combinedIdTable, id);
            }
        }
        for (Object deformer : targetDeformers) {
            final Object id = sites.fileObjectGetId().invoke(deformer);
            if (id != null) {
                sites.filePartPackageIdTableAdd().invoke(combinedIdTable, id);
            }
        }

        final Set<Object> existingGuids = new HashSet<>();
        final Set<String> existingLocalNames = new HashSet<>();
        for (Object obj : asList(sites.fileModelAllObjects().invoke(modelSource))) {
            final Object guid = sites.fileObjectGetGuid().invoke(obj);
            if (guid != null) existingGuids.add(guid);
            final Object localName = sites.filePartPackageObjectGetLocalName().invoke(obj);
            if (localName instanceof String name) existingLocalNames.add(name);
        }
        for (Object param : asList(sites.fileModelAllParameters().invoke(modelSource))) {
            final Object guid = sites.filePartPackageParamGetGuid().invoke(param);
            if (guid != null) existingGuids.add(guid);
        }
        for (Object artPath :
                asList(sites.filePartPackageModelSourceAllArtPaths().invoke(modelSource))) {
            final Object defaultForm =
                    sites.filePartPackageArtPathDefaultKeyform().invoke(artPath);
            if (defaultForm == null) continue;
            for (Object pt : asList(sites.filePartPackageArtPathFormPositions().invoke(defaultForm))) {
                final Object ptGuid = sites.filePartPackageArtPathPointGetId().invoke(pt);
                if (ptGuid != null) existingGuids.add(ptGuid);
            }
        }

        int targetSeq = 0;
        for (Object deformer : targetDeformers) {
            sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, deformer);
            final Object oldId = sites.fileObjectGetId().invoke(deformer);
            final Object tempId = sites.newFilePartPackageDeformerIdCreate()
                    .construct("TargetDeformer_" + (targetSeq++) + "_" + System.nanoTime());
            sites.filePartPackageDeformerSetId().invoke(deformer, tempId);
            sites.filePartPackageRemapperRecordId()
                    .invoke(idRemapper, oldId, sites.fileObjectGetId().invoke(deformer));
            sites.filePartPackageClipboardCtxEnd().invoke(clipboardContext, deformer, "target deformer id conversion");
        }
        for (Object deformer : targetDeformers) {
            final Object oldGuid = sites.fileObjectGetGuid().invoke(deformer);
            if (existingGuids.contains(oldGuid)) {
                sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, deformer);
                final Object newGuid =
                        sites.newFilePartPackageDeformerGuidCreate().construct();
                sites.filePartPackageDeformerSetGuid().invoke(deformer, newGuid);
                sites.filePartPackageRemapperRecordGuid()
                        .invoke(idRemapper, oldGuid, sites.fileObjectGetGuid().invoke(deformer));
                sites.filePartPackageClipboardCtxEnd()
                        .invoke(clipboardContext, deformer, "target deformer guid conversion");
            }
        }

        for (Object obj : copyObjects) {
            final Object oldId = sites.fileObjectGetId().invoke(obj);
            if (Boolean.TRUE.equals(sites.filePartPackageIdTableContains().invoke(existingIdTable, oldId))) {
                sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, obj);
                final Object uniqueId = sites.filePartPackageIdTableCreateUniqueStatic()
                        .invokeStatic(combinedIdTable, oldId, Boolean.FALSE, null, 6, null);
                sites.filePartPackageRemapperApplyId().invoke(idRemapper, obj, uniqueId);
                sites.filePartPackageClipboardCtxEnd().invoke(clipboardContext, obj, "copy object id conversion");
            }
        }
        for (Object obj : copyObjects) {
            final Object oldGuid = sites.fileObjectGetGuid().invoke(obj);
            if (existingGuids.contains(oldGuid)) {
                sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, obj);
                sites.filePartPackageRemapperRegenerateGuid().invoke(idRemapper, obj);
                sites.filePartPackageClipboardCtxEnd().invoke(clipboardContext, obj, "copy object guid conversion");
            }
        }

        for (Object obj : copyObjects) {
            final Object rawName = sites.filePartPackageObjectGetLocalName().invoke(obj);
            if (rawName instanceof String localName && existingLocalNames.contains(localName)) {
                final String uniqueName = deduplicateLocalName(localName, existingLocalNames);
                sites.filePartPackageObjectSetLocalName().invoke(obj, uniqueName);
                existingLocalNames.add(uniqueName);
            }
        }

        final Map<?, ?> guidMap = asMap(sites.filePartPackageRemapperGuidMap().invoke(idRemapper));
        remapArtPaths(sites, model, copyObjects, existingGuids, guidMap, idRemapper);

        final Set<Object> packageGuids = new HashSet<>();
        for (Object obj : copyObjects) {
            final Object guid = sites.fileObjectGetGuid().invoke(obj);
            if (guid != null) packageGuids.add(guid);
        }

        remapClippingMasks(sites, model, copyObjects, guidMap, packageGuids, failOnUnresolvedClipMask);
        remapGlues(sites, model, exportData, copyObjects, idRemapper);
        remapControllerExtensions(sites, copyObjects, guidMap, packageGuids);
        if (hasAliasSelectors) {
            remapAliases(sites, model, copyObjects, guidMap, packageGuids);
        }
    }

    private static void remapArtPaths(
            final GeneratedPartPackageImportCallSites sites,
            final Object model,
            final List<?> copyObjects,
            final Set<Object> existingGuids,
            final Map<?, ?> guidMap,
            final Object idRemapper) {
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageArtPathSourceClass().isInstance(obj)) continue;
            final HashMap<Object, Object> pointGuidMap = new HashMap<>();
            for (Object form : asList(sites.filePartPackageArtPathKeyforms().invoke(obj))) {
                for (Object pt :
                        asList(sites.filePartPackageArtPathFormPositions().invoke(form))) {
                    final Object ptGuid =
                            sites.filePartPackageArtPathPointGetId().invoke(pt);
                    if (existingGuids.contains(ptGuid)) {
                        Object mappedPtGuid = pointGuidMap.get(ptGuid);
                        if (mappedPtGuid == null) {
                            final Object ownerGuid =
                                    sites.filePartPackageArtPathPointGetOwner().invoke(pt);
                            final Object mappedOwner = guidMap.get(ownerGuid);
                            if (!sites.filePartPackageDrawableGuidClass().isInstance(mappedOwner)) {
                                throw new IllegalStateException("Unmapped ArtPath point owner GUID");
                            }
                            sites.filePartPackageArtPathPointSetOwner().invoke(pt, mappedOwner);
                            mappedPtGuid = sites.newFilePartPackageArtPathPointGuidCreate()
                                    .construct();
                            pointGuidMap.put(ptGuid, mappedPtGuid);
                        }
                        sites.filePartPackageArtPathPointSetId().invoke(pt, mappedPtGuid);
                    }
                }
            }
            for (Object ext : asList(sites.filePartPackageObjectGetExtensions().invoke(obj))) {
                if (sites.filePartPackageArtPathBindingExtensionClass().isInstance(ext)) {
                    final Map<?, ?> bindingMap =
                            asMap(sites.filePartPackageArtPathBindingMap().invoke(ext));
                    final Map<Object, Object> snapshot = new LinkedHashMap<>(bindingMap);
                    bindingMap.clear();
                    final Object remapperFn = sites.newFilePartPackageArtPathBindingRemapperCreate()
                            .construct(pointGuidMap, idRemapper, model, ext);
                    for (Map.Entry<Object, Object> entry : snapshot.entrySet()) {
                        sites.filePartPackageArtPathBindingRemapperApply()
                                .invoke(remapperFn, entry.getKey(), entry.getValue());
                    }
                    break;
                }
            }
        }
    }

    private static void remapClippingMasks(
            final GeneratedPartPackageImportCallSites sites,
            final Object model,
            final List<?> copyObjects,
            final Map<?, ?> guidMap,
            final Set<Object> packageGuids,
            final boolean failOnUnresolvedClipMask) {
        // Clipping mask GUID remapping (fail-fast under FAIL_ON_ID_CONFLICT, logged under MERGE_COMPATIBLE).
        Map<Object, Object> hostArtMeshGuids = null;
        Map<Object, Object> hostArtPathGuids = null;
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageDrawableSourceClass().isInstance(obj)) continue;
            final Object rawClipList = sites.filePartPackageDrawableClipGuids().invoke(obj);
            if (!(rawClipList instanceof List<?> clipList)) continue;
            final List<Object> remapped = new ArrayList<>(clipList.size());
            for (Object clipGuid : clipList) {
                final Object mapped = guidMap.get(clipGuid);
                if (mapped != null) {
                    if (sites.filePartPackageDrawableGuidClass().isInstance(mapped)) {
                        remapped.add(mapped);
                    } else {
                        handleUnresolvedClipMaskGuid(sites, obj, clipGuid, failOnUnresolvedClipMask);
                    }
                } else if (packageGuids.contains(clipGuid)) {
                    remapped.add(clipGuid);
                } else if (sites.filePartPackageArtMeshSourceClass().isInstance(obj)) {
                    Object matched = null;
                    if (clipGuid != null) {
                        if (hostArtMeshGuids == null) {
                            hostArtMeshGuids = indexControllableGuids(
                                    sites,
                                    asList(sites.filePartPackageModelAllArtMeshes()
                                            .invoke(model)));
                        }
                        matched = hostArtMeshGuids.get(clipGuid);
                    }
                    if (matched != null) {
                        remapped.add(matched);
                    } else {
                        handleUnresolvedClipMaskGuid(sites, obj, clipGuid, failOnUnresolvedClipMask);
                    }
                } else if (sites.filePartPackageArtPathSourceClass().isInstance(obj)) {
                    Object matched = null;
                    if (clipGuid != null) {
                        if (hostArtPathGuids == null) {
                            hostArtPathGuids = indexControllableGuids(
                                    sites,
                                    asList(sites.filePartPackageModelAllArtPaths()
                                            .invoke(model)));
                        }
                        matched = hostArtPathGuids.get(clipGuid);
                    }
                    if (matched != null) {
                        remapped.add(matched);
                    } else {
                        handleUnresolvedClipMaskGuid(sites, obj, clipGuid, failOnUnresolvedClipMask);
                    }
                } else {
                    throw new IllegalStateException("Unsupported drawable type for clipping GUID remapping");
                }
            }
            replaceListElements(clipList, remapped);
        }
    }

    private static void remapGlues(
            final GeneratedPartPackageImportCallSites sites,
            final Object model,
            final Object exportData,
            final List<?> copyObjects,
            final Object idRemapper) {
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageGlueSourceClass().isInstance(obj)) continue;
            final Object targetA = sites.filePartPackageGlueGetTargetA().invoke(obj);
            final Object targetB = sites.filePartPackageGlueGetTargetB().invoke(obj);
            final Object resolvedA = sites.filePartPackageCompanionResolveDrawableGuidStatic()
                    .invokeStatic(idRemapper, exportData, model, targetA);
            final Object resolvedB = sites.filePartPackageCompanionResolveDrawableGuidStatic()
                    .invokeStatic(idRemapper, exportData, model, targetB);
            sites.filePartPackageGlueSetTargetA().invoke(obj, resolvedA);
            sites.filePartPackageGlueSetTargetB().invoke(obj, resolvedB);
        }
    }

    private static void remapControllerExtensions(
            final GeneratedPartPackageImportCallSites sites,
            final List<?> copyObjects,
            final Map<?, ?> guidMap,
            final Set<Object> packageGuids) {
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageArtMeshSourceClass().isInstance(obj)) continue;
            for (Object ext : asList(sites.filePartPackageObjectGetExtensions().invoke(obj))) {
                if (!sites.filePartPackageControllerExtensionClass().isInstance(ext)) continue;
                final Object rawSubGuids =
                        sites.filePartPackageControllerSubGuids().invoke(ext);
                if (rawSubGuids instanceof List<?> subGuids) {
                    final List<Object> remapped = new ArrayList<>(subGuids.size());
                    for (Object subGuid : subGuids) {
                        final Object mapped = guidMap.get(subGuid);
                        if (mapped != null) {
                            if (sites.filePartPackageDrawableGuidClass().isInstance(mapped)) {
                                remapped.add(mapped);
                            }
                        } else if (packageGuids.contains(subGuid)) {
                            remapped.add(subGuid);
                        }
                    }
                    replaceListElements(subGuids, remapped);
                }
                sites.filePartPackageControllerSetNeedBind().invoke(ext, Boolean.TRUE);
                break;
            }
        }
    }

    private static void remapAliases(
            final GeneratedPartPackageImportCallSites sites,
            final Object model,
            final List<?> copyObjects,
            final Map<?, ?> guidMap,
            final Set<Object> packageGuids) {
        Map<Object, Object> hostObjectGuids = null;
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageAliasSourceClass().isInstance(obj)) continue;
            final Object refGuid = sites.filePartPackageAliasGetRefGuid().invoke(obj);
            Object resolvedRef = null;
            if (refGuid != null) {
                final Object mapped = guidMap.get(refGuid);
                if (mapped != null) {
                    resolvedRef = mapped;
                } else if (packageGuids.contains(refGuid)) {
                    resolvedRef = refGuid;
                } else {
                    if (hostObjectGuids == null) {
                        hostObjectGuids = indexControllableGuids(
                                sites,
                                asList(sites.filePartPackageModelAllObjects().invoke(model)));
                    }
                    resolvedRef = hostObjectGuids.get(refGuid);
                }
            }
            sites.filePartPackageAliasSetRefGuid().invoke(obj, resolvedRef);
        }
    }

    private static Map<Object, Object> indexControllableGuids(
            final GeneratedPartPackageImportCallSites sites, final List<?> items) {
        final Map<Object, Object> index = new HashMap<>(items.size());
        for (Object item : items) {
            final Object guid = sites.filePartPackageControllableGetGuid().invoke(item);
            if (guid != null) {
                index.putIfAbsent(guid, guid);
            }
        }
        return index;
    }

    private static void handleUnresolvedClipMaskGuid(
            final GeneratedPartPackageImportCallSites sites,
            final Object drawable,
            final Object clipGuid,
            final boolean failOnUnresolvedClipMask) {
        final Object drawableId = sites.fileObjectGetId().invoke(drawable);
        final String message = "Unresolved clipping mask GUID during part package import: drawable="
                + drawableId
                + ", clipGuid="
                + clipGuid;
        if (failOnUnresolvedClipMask) {
            throw new IllegalStateException(message);
        }
        LOG.log(System.Logger.Level.WARNING, "Dropping " + message);
    }

    private static String deduplicateLocalName(final String baseName, final Set<String> existingNames) {
        int suffix = 1;
        String candidate = baseName + "_" + suffix;
        while (existingNames.contains(candidate)) {
            suffix++;
            candidate = baseName + "_" + suffix;
        }
        return candidate;
    }

    static void addElement(final Object target, final Object item) {
        HostHandles.asMutableCollection(target, "Host object is not a mutable Collection")
                .add(item);
    }

    private static void replaceListElements(final List<?> target, final List<Object> replacement) {
        final Collection<Object> mutable =
                HostHandles.asMutableCollection(target, "Host list is not a mutable Collection");
        mutable.clear();
        mutable.addAll(replacement);
    }

    private static List<?> asList(final Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static Map<?, ?> asMap(final Object value) {
        return value instanceof Map<?, ?> map ? map : Map.of();
    }
}
