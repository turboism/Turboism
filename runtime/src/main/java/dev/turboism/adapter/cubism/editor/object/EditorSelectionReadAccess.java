package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.list;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.text;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.unavailable;

import dev.turboism.adapter.cubism.HostSnapshotSource.HostSelection;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorSelectionReadSelectorContract;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Live Editor selection read: projects the update manager's selection GUID list onto
 * SDK object ids of the active modeling document, then includes the parameter palette's
 * independently selected rows captured by its verified selection hook.
 *
 * <p>The host list stores {@code Guid} values, not SDK ids, so every element is resolved
 * through a GUID→id map containing only requested GUIDs from the document's object sources
 * ({@code model-source.all-objects}) and, lazily and only when needed, parameter sources
 * ({@code model-source.all-parameters}). Host order is preserved verbatim; mixed and
 * multi selection are therefore unchanged. A GUID with no live source — a deleted object
 * or a kind this projection does not enumerate — has no SDK id and is dropped rather than
 * guessed onto another object.
 * Palette rows must still be attached and their source objects must belong to the active
 * model by reference identity; IDs or GUIDs shared by copied documents are insufficient.
 * Unselected sources still participate in GUID uniqueness checks, but their IDs are not read.
 * Cached model, object and parameter source snapshots are held weakly and cleared on document
 * close or model switch so closed documents are never pinned in heap memory and renames,
 * deletions and document switches cannot leave stale IDs.
 *
 * <p>{@code HostSelection.active*Id} stays empty: no reviewed selector proves which
 * palette entry is active, and the first selected entry is not a substitute.
 *
 * <p>Reads must run on the Editor host thread; callers dispatch through
 * {@link EditorHostThread}. An absent app controller or document yields an honest empty
 * selection, while a live-document read failure propagates instead of being masked.
 */
public final class EditorSelectionReadAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;
    private final boolean ownsCallSites;
    private final java.util.function.Supplier<List<Object>> parameterPaletteSelection;
    private volatile ModelSelectionCache cache;

    /**
     * Creates a new editor selection read access instance.
     *
     * @param resolver resolver
     */
    public EditorSelectionReadAccess(final VerifiedMemberResolver resolver) {
        this(
                resolver,
                dev.turboism.ui.appearance.control.NativeParameterAppearanceBridge::selectedParameterSources,
                null);
    }

    /**
     * Creates a new editor selection read access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorSelectionReadAccess(
            final VerifiedMemberResolver resolver, final EditorObjectCallSites sharedCallSites) {
        this(
                resolver,
                dev.turboism.ui.appearance.control.NativeParameterAppearanceBridge::selectedParameterSources,
                sharedCallSites);
    }

    /**
     * Creates a new editor selection read access instance.
     *
     * @param resolver resolver
     * @param parameterPaletteSelection parameter palette selection
     */
    public EditorSelectionReadAccess(
            final VerifiedMemberResolver resolver,
            final java.util.function.Supplier<List<Object>> parameterPaletteSelection) {
        this(resolver, parameterPaletteSelection, null);
    }

    /**
     * Creates a new editor selection read access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param parameterPaletteSelection parameter palette selection
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorSelectionReadAccess(
            final VerifiedMemberResolver resolver,
            final java.util.function.Supplier<List<Object>> parameterPaletteSelection,
            final EditorObjectCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorObjectCallSites.open(this.resolver);
        this.parameterPaletteSelection = Objects.requireNonNull(parameterPaletteSelection, "parameterPaletteSelection");
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Performs authorized on the active editor adapter.
     *
     * @return authorized result
     */
    public boolean authorized() {
        return resolver.authorizesFeature(
                EditorSelectionReadSelectorContract.ADAPTER_SLICE_ID,
                EditorSelectionReadSelectorContract.CAPABILITY_ID,
                EditorSelectionReadSelectorContract.REQUIRED_ALIASES);
    }

    /**
     * Performs current selection on the active editor adapter.
     *
     * @return current selection result
     */
    public HostSelection currentSelection() {
        final Object app = callSites.invokeStatic("cubism.editor-model.app-controller.instance");
        if (app == null) {
            clearCache();
            return HostSelection.empty();
        }
        final Object updateManager = callSites.invoke("cubism.editor-model.app-controller.update-manager", app);
        if (updateManager == null) {
            throw unavailable("Editor update manager is unavailable.");
        }
        final List<?> guidElements = list(
                callSites.invoke("cubism.editor-model.update-manager.selection-guid-list", updateManager),
                "Editor selection GUID list");
        final List<Object> paletteSources = parameterPaletteSelection.get();
        if (guidElements.isEmpty() && paletteSources.isEmpty()) {
            validateOrClearCacheOnEmptySelection(app);
            traceProjection(0, 0);
            return HostSelection.empty();
        }
        final Object document = callSites.invoke("cubism.editor-model.app-controller.current-document", app);
        if (!callSites.isInstance("cubism.editor-model.modeling-document.class", document)) {
            clearCache();
            if (guidElements.isEmpty()) return HostSelection.empty();
            throw unavailable("Editor selection cannot be projected without an active modeling document.");
        }
        final Object modelSource = callSites.invoke("cubism.editor-model.modeling-document.model-source", document);
        if (modelSource == null) {
            clearCache();
            throw unavailable("Editor model source is unavailable.");
        }
        ModelSelectionCache activeCache = cache;
        if (activeCache == null || activeCache.modelSource.get() != modelSource) {
            activeCache = new ModelSelectionCache(new WeakReference<>(modelSource), null, null);
            cache = activeCache;
        }
        final ArrayList<String> selectedGuids = new ArrayList<>(guidElements.size());
        for (Object element : guidElements) selectedGuids.add(guidText(element));
        final Set<String> requestedGuids = new HashSet<>(selectedGuids);
        final SourceGuidCache objectCache =
                requestedGuids.isEmpty() ? null : controllableSourcesByGuid(modelSource, activeCache);
        if (objectCache != null && objectCache != activeCache.objectSources) {
            activeCache = activeCache.withObjectSources(objectCache);
            cache = activeCache;
        }
        final ArrayList<String> selectedObjectIds = new ArrayList<>(guidElements.size());
        SourceGuidCache parameterCache = null;
        List<?> parameterSources = null;
        for (String guid : selectedGuids) {
            final Object matchedObjectSource = objectCache == null ? null : objectCache.lookup(guid);
            String id = matchedObjectSource == null ? null : controllableId(matchedObjectSource);
            if (id == null) {
                if (parameterCache == null) {
                    parameterSources = parameterSources(modelSource);
                    parameterCache = parameterSourcesByGuid(parameterSources, activeCache);
                    if (parameterCache != activeCache.parameterSources) {
                        activeCache = activeCache.withParameterSources(parameterCache);
                        cache = activeCache;
                    }
                }
                final Object matchedParameterSource = parameterCache.lookup(guid);
                id = matchedParameterSource == null ? null : parameterId(matchedParameterSource);
            }
            if (id != null) {
                selectedObjectIds.add(id);
            }
        }
        if (!paletteSources.isEmpty()) {
            // Native parameter palettes have an independent selection list. Match source
            // object identity, not ID/GUID text: copied models can retain both identifiers.
            final java.util.Set<Object> selectedSources =
                    java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            selectedSources.addAll(paletteSources);
            final Set<String> includedIds = new HashSet<>(selectedObjectIds);
            if (parameterSources == null) parameterSources = parameterSources(modelSource);
            for (Object source : parameterSources) {
                if (!selectedSources.contains(source)) continue;
                final String value = parameterId(source);
                if (includedIds.add(value)) selectedObjectIds.add(value);
            }
        }
        traceProjection(guidElements.size(), selectedObjectIds.size());
        return new HostSelection(List.copyOf(selectedObjectIds), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static void traceProjection(final int nativeGuidCount, final int matchedIdCount) {
        if ("selection-brush".equals(System.getProperty("turboism.meshEditValidation.mode"))) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "SelectionRead",
                    "nativeGuidCount=" + nativeGuidCount + " matchedIdCount=" + matchedIdCount + " unmatchedGuidCount="
                            + (nativeGuidCount - matchedIdCount));
        }
    }

    /** Performs clear cache on the active editor adapter. */
    public void clearCache() {
        cache = null;
    }

    private void validateOrClearCacheOnEmptySelection(final Object app) {
        final ModelSelectionCache existing = cache;
        if (existing == null) {
            return;
        }
        final Object cachedSource = existing.modelSource.get();
        if (cachedSource == null) {
            clearCache();
            return;
        }
        final Object document = callSites.invoke("cubism.editor-model.app-controller.current-document", app);
        if (!callSites.isInstance("cubism.editor-model.modeling-document.class", document)) {
            clearCache();
            return;
        }
        final Object modelSource = callSites.invoke("cubism.editor-model.modeling-document.model-source", document);
        if (modelSource == null || modelSource != cachedSource) {
            clearCache();
        }
    }

    private SourceGuidCache controllableSourcesByGuid(final Object modelSource, final ModelSelectionCache activeCache) {
        final List<?> sources = list(
                callSites.invoke("cubism.editor-model.model-source.all-objects", modelSource),
                "Editor object source collection");
        if (matchesSourceIdentity(sources, activeCache.objectSources)) {
            return activeCache.objectSources;
        }
        final int size = sources.size();
        final WeakReference<?>[] snapshot = new WeakReference<?>[size];
        final HashMap<String, WeakReference<Object>> sourcesByGuid =
                new HashMap<>(Math.max(16, (int) (size / 0.75f) + 1));
        for (int index = 0; index < size; index++) {
            final Object source = sources.get(index);
            final WeakReference<Object> sourceRef = new WeakReference<>(source);
            snapshot[index] = sourceRef;
            final Object guid = callSites.invoke("cubism.editor-model.parameter-controllable-source.guid", source);
            final String guidValue =
                    text(callSites.invoke("cubism.editor-model.guid.value", guid), "Editor object GUID");
            if (sourcesByGuid.put(guidValue, sourceRef) != null) {
                throw unavailable("Editor object GUIDs are not unique.");
            }
        }
        return new SourceGuidCache(snapshot, sourcesByGuid);
    }

    private String controllableId(final Object source) {
        final Object id = callSites.invoke("cubism.editor-model.parameter-controllable-source.id", source);
        return text(callSites.invoke("cubism.editor-model.id.value", id), "Editor object ID");
    }

    private List<?> parameterSources(final Object modelSource) {
        return list(
                callSites.invoke("cubism.editor-model.model-source.all-parameters", modelSource),
                "Editor parameter source collection");
    }

    private SourceGuidCache parameterSourcesByGuid(final List<?> sources, final ModelSelectionCache activeCache) {
        if (matchesSourceIdentity(sources, activeCache.parameterSources)) {
            return activeCache.parameterSources;
        }
        final int size = sources.size();
        final WeakReference<?>[] snapshot = new WeakReference<?>[size];
        final HashMap<String, WeakReference<Object>> sourcesByGuid =
                new HashMap<>(Math.max(16, (int) (size / 0.75f) + 1));
        for (int index = 0; index < size; index++) {
            final Object source = sources.get(index);
            final WeakReference<Object> sourceRef = new WeakReference<>(source);
            snapshot[index] = sourceRef;
            final Object guid = callSites.invoke("cubism.editor-model.parameter-source.guid", source);
            final String guidValue =
                    text(callSites.invoke("cubism.editor-model.guid.value", guid), "Editor parameter GUID");
            if (sourcesByGuid.put(guidValue, sourceRef) != null) {
                throw unavailable("Editor parameter GUIDs are not unique.");
            }
        }
        return new SourceGuidCache(snapshot, sourcesByGuid);
    }

    private String parameterId(final Object source) {
        final Object id = callSites.invoke("cubism.editor-model.parameter-source.id", source);
        return text(callSites.invoke("cubism.editor-model.id.value", id), "Editor parameter ID");
    }

    private static boolean matchesSourceIdentity(final List<?> sources, final SourceGuidCache cached) {
        if (cached == null) {
            return false;
        }
        final WeakReference<?>[] cachedSnapshot = cached.snapshot;
        if (cachedSnapshot == null || cachedSnapshot.length != sources.size()) {
            return false;
        }
        for (int index = 0; index < cachedSnapshot.length; index++) {
            final Object expected = cachedSnapshot[index].get();
            if (expected == null || expected != sources.get(index)) {
                return false;
            }
        }
        return true;
    }

    private String guidText(final Object element) {
        if (element instanceof String value) {
            return value;
        }
        return text(callSites.invoke("cubism.editor-model.guid.value", element), "Editor selection GUID");
    }

    private static final class SourceGuidCache {
        final WeakReference<?>[] snapshot;
        final Map<String, WeakReference<Object>> byGuid;

        SourceGuidCache(final WeakReference<?>[] snapshot, final Map<String, WeakReference<Object>> byGuid) {
            this.snapshot = snapshot;
            this.byGuid = byGuid;
        }

        Object lookup(final String guid) {
            final WeakReference<Object> reference = byGuid.get(guid);
            return reference == null ? null : reference.get();
        }
    }

    private static final class ModelSelectionCache {
        final WeakReference<Object> modelSource;
        final SourceGuidCache objectSources;
        final SourceGuidCache parameterSources;

        ModelSelectionCache(
                final WeakReference<Object> modelSource,
                final SourceGuidCache objectSources,
                final SourceGuidCache parameterSources) {
            this.modelSource = modelSource;
            this.objectSources = objectSources;
            this.parameterSources = parameterSources;
        }

        ModelSelectionCache withObjectSources(final SourceGuidCache nextObjectSources) {
            return new ModelSelectionCache(modelSource, nextObjectSources, parameterSources);
        }

        ModelSelectionCache withParameterSources(final SourceGuidCache nextParameterSources) {
            return new ModelSelectionCache(modelSource, objectSources, nextParameterSources);
        }
    }
}
