package dev.turboism.adapter.cubism.optimization.drag;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.ComboBoxModel;
import javax.swing.JComboBox;

/**
 * Accelerates {@code DeformerSelectorUiFactory.updateWidget()} with {@code O(D)} parent grouping
 * and structural hierarchy fingerprinting to avoid repeated {@code FlatComboBoxUI} layout churn.
 */
final class DeformerSelectorAccelerator implements AutoCloseable {

    enum UpdateOutcome {
        /** Reused the installed combo model and avoided redundant model swaps. */
        SKIPPED,
        /** Rebuilt combo model items in {@code O(D)} because the hierarchy or labels changed. */
        REBUILT,
        /** Deferred execution to the unmodified host bytecode due to assertions or errors. */
        FALLBACK
    }

    private static final String FACTORY_OWNER =
            "com/live2d/cubism/view/palette/inspector/editPalette/ParameterControllable_wrapperForInspector$DeformerSelectorUiFactory";
    private static final String BINDING_TABLE = "deformer-selector-accelerator";
    private static final String ROOT_DISPLAY_INDENT = "";
    private static final String INITIAL_TREE_INDENT = " ";
    private static final String TREE_INDENT_STEP = " ";
    private static final int PRECOMPUTED_INDENT_DEPTHS = 32;
    private static final String[] INDENT_BY_DEPTH = createIndentTable();

    private static final int INITIAL_CHILDREN_BUCKET_CAP = 2;
    private static final int HASH_INITIAL_BUCKET_CAP = 16;
    private static final float HASH_LOAD_FACTOR = 0.75f;
    private static final int INITIAL_FRAME_STACK_CAP = 16;
    private static final long FNV_OFFSET_BASIS = HashMix64.FNV_OFFSET_BASIS;
    private static final long BOOL_TRUE_MIX = 1231L;
    private static final long BOOL_FALSE_MIX = 1237L;

    private static final MethodType STATIC_TO_OBJ = MethodType.methodType(Object.class);
    private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
    private static final MethodType OBJ_TO_LONG = MethodType.methodType(long.class, Object.class);
    private static final MethodType OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType OBJ_BOOL_TO_VOID = MethodType.methodType(void.class, Object.class, boolean.class);
    private static final MethodType OBJ_STR_TO_OBJ = MethodType.methodType(Object.class, Object.class, String.class);

    private final ClassLoader loader;
    private final Object bindLock = new Object();
    private final Object cacheLock = new Object();
    private final List<FactoryCacheEntry> factoryCaches = new ArrayList<>();
    private volatile Handles bound;
    private volatile boolean bindAttempted;
    private volatile boolean closed;

    private DeformerSelectorAccelerator(final ClassLoader loader) {
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    /** Creates a lazily bound accelerator for {@code loader}, or {@code null} when null. */
    static DeformerSelectorAccelerator tryCreate(final ClassLoader loader) {
        return loader == null ? null : new DeformerSelectorAccelerator(loader);
    }

    /** Releases cached host references when the parent drag bridge closes. */
    @Override
    public void close() {
        closed = true;
        bound = null;
        synchronized (cacheLock) {
            factoryCaches.clear();
        }
    }

    boolean isBound() {
        return ensureBound() != null;
    }

    boolean hasEditStateHandles() {
        final Handles handles = ensureBound();
        return handles != null && handles.editState != null;
    }

    /** Verifies that all optional edit-state host handles bind cleanly on {@code loader}. */
    static boolean canBindEditStateHandles(final ClassLoader loader) {
        if (loader == null) {
            return false;
        }
        return EditStateHandles.resolve(HostHandleBinder.forLoader(BINDING_TABLE, loader)) != null;
    }

    /**
     * Executes an accelerated {@code DeformerSelectorUiFactory.updateWidget()} pass on EDT-like callers
     * when {@code selectorFactory} matches Cubism inspector invariants.
     */
    UpdateOutcome tryUpdateWidget(final Object selectorFactory) {
        return tryUpdateWidget(selectorFactory, 0L);
    }

    /**
     * Executes an accelerated {@code DeformerSelectorUiFactory.updateWidget()} pass using the
     * caller's event-driven deformer-palette epoch for {@code O(1)} steady-state cache validation.
     */
    UpdateOutcome tryUpdateWidget(final Object selectorFactory, final long deformerPaletteEpoch) {
        if (closed || selectorFactory == null) {
            return UpdateOutcome.FALLBACK;
        }
        final Handles handles = ensureBound();
        if (handles == null || !handles.factoryClass.isInstance(selectorFactory)) {
            return UpdateOutcome.FALLBACK;
        }
        try {
            final List<?> values = (List<?>) (Object) handles.factoryGetValues.invokeExact(selectorFactory);
            if (values == null) {
                return UpdateOutcome.FALLBACK;
            }
            Object firstWrap = null;
            Object firstDoc = null;
            Object firstModelSource = null;
            boolean sameModel = true;
            for (int i = 0, n = values.size(); i < n; i++) {
                final Object selectable = values.get(i);
                if (selectable == null) {
                    return UpdateOutcome.FALLBACK;
                }
                final Object wrap = (Object) handles.selectableGetWrap.invokeExact(selectable);
                if (wrap == null) {
                    continue;
                }
                final Object doc = (Object) handles.wrapGetDoc.invokeExact(wrap);
                if (doc == null) {
                    return UpdateOutcome.FALLBACK;
                }
                final Object source = (Object) handles.docGetModelSource.invokeExact(doc);
                if (firstWrap == null) {
                    firstWrap = wrap;
                    firstDoc = doc;
                    firstModelSource = source;
                } else if (!Objects.equals(firstModelSource, source)) {
                    sameModel = false;
                }
            }
            if (!sameModel) {
                // Defer assertion handling and mismatched selection behavior to unmodified host code.
                invalidateCache(selectorFactory);
                return UpdateOutcome.FALLBACK;
            }
            if (firstWrap == null) {
                pruneStaleEntries();
                return UpdateOutcome.SKIPPED;
            }

            final Object model = (Object) handles.wrapGetModel.invokeExact(firstWrap);
            final Object combo = (Object) handles.factoryGetCombo.invokeExact(selectorFactory);
            if (model == null || combo == null) {
                return UpdateOutcome.FALLBACK;
            }
            final List<?> allDeformers = (List<?>) (Object) handles.modelGetAllDeformers.invokeExact(model);
            final Object swingComboObj = (Object) handles.comboGetJComboBox.invokeExact(combo);
            if (allDeformers == null || !(swingComboObj instanceof JComboBox<?> jCombo)) {
                return UpdateOutcome.FALLBACK;
            }
            final boolean showPartName = readShowPartName(handles);
            final ComboBoxModel<?> installedModel = jCombo.getModel();
            final long externalMutationVersion = ExternalMutationVersion.read();
            final EditStateProbe probe = readEditState(handles.editState, firstDoc);

            final FactoryCacheEntry entry = getOrCreateEntry(selectorFactory);
            final Object selectedGuid = resolveSelectedGuid(handles, values, firstWrap);
            UpdateOutcome outcome = null;
            Object targetItem = null;
            final boolean fastPathMatched = entry.matchesFastPath(
                    handles,
                    firstModelSource,
                    firstDoc,
                    showPartName,
                    installedModel,
                    allDeformers.size(),
                    externalMutationVersion,
                    deformerPaletteEpoch,
                    probe);
            final boolean cacheMatched = fastPathMatched
                    || entry.matches(handles, firstModelSource, showPartName, installedModel, allDeformers);
            if (cacheMatched) {
                if (selectedGuid == null) {
                    outcome = UpdateOutcome.SKIPPED;
                } else {
                    final WeakReference<Object> itemRef = entry.itemByGuid.get(selectedGuid);
                    if (itemRef == null) {
                        outcome = UpdateOutcome.SKIPPED;
                    } else {
                        final Object cachedItem = itemRef.get();
                        if (cachedItem != null) {
                            targetItem = cachedItem;
                            outcome = UpdateOutcome.SKIPPED;
                        }
                    }
                }
                if (outcome == UpdateOutcome.SKIPPED && !fastPathMatched) {
                    if (probe != null && probe.isClean()) {
                        entry.recordEditBaseline(firstDoc, probe, externalMutationVersion, deformerPaletteEpoch);
                    } else {
                        entry.clearEditBaseline();
                    }
                }
            }
            if (outcome == null) {
                final Object rootGuid = resolveRootGuid(handles);
                final Map<Object, Object> rebuiltItems = rebuildComboModel(
                        handles,
                        entry,
                        selectorFactory,
                        firstModelSource,
                        firstDoc,
                        showPartName,
                        combo,
                        allDeformers,
                        rootGuid,
                        probe,
                        externalMutationVersion,
                        deformerPaletteEpoch);
                targetItem = selectedGuid == null ? null : rebuiltItems.get(selectedGuid);
                outcome = UpdateOutcome.REBUILT;
            }

            if (outcome == UpdateOutcome.REBUILT || jCombo.getSelectedItem() != targetItem) {
                handles.comboSetSelectedItem.invokeExact(combo, targetItem);
            }
            syncEnabledState(handles, selectorFactory, combo, jCombo);
            return outcome;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            invalidateCache(selectorFactory);
            return UpdateOutcome.FALLBACK;
        }
    }

    private Handles ensureBound() {
        if (closed) {
            return null;
        }
        final Handles existing = bound;
        if (bindAttempted) {
            return existing;
        }
        synchronized (bindLock) {
            if (closed) {
                return null;
            }
            if (bindAttempted) {
                return bound;
            }
            bindAttempted = true;
            try {
                // Lazy resolution avoids premature linkage probes in minimal verification loaders.
                bound = Handles.resolve(loader);
            } catch (final ReflectiveOperationException | LinkageError failure) {
                FatalErrors.rethrowIfFatal(failure);
                bound = null;
            }
            return bound;
        }
    }

    private Object resolveSelectedGuid(final Handles handles, final List<?> values, final Object firstWrap)
            throws Throwable {
        final Object firstGuid = readTargetDeformerGuid(handles, firstWrap);
        for (int i = 0, n = values.size(); i < n; i++) {
            final Object wrap = (Object) handles.selectableGetWrap.invokeExact(values.get(i));
            if (wrap == null) {
                continue;
            }
            final Object guid = readTargetDeformerGuid(handles, wrap);
            if (!Objects.equals(firstGuid, guid)) {
                return null;
            }
        }
        return firstGuid;
    }

    private Object readTargetDeformerGuid(final Handles handles, final Object wrap) throws Throwable {
        final Object obj = (Object) handles.wrapGetObj.invokeExact(wrap);
        if (obj == null) {
            return null;
        }
        final Object src = (Object) handles.objGetSource.invokeExact(obj);
        return src == null ? null : (Object) handles.sourceGetTargetDeformerGuid.invokeExact(src);
    }

    private Map<Object, Object> rebuildComboModel(
            final Handles handles,
            final FactoryCacheEntry entry,
            final Object selectorFactory,
            final Object modelSource,
            final Object doc,
            final boolean showPartName,
            final Object combo,
            final List<?> allDeformers,
            final Object rootGuid,
            final EditStateProbe probe,
            final long externalMutationVersion,
            final long deformerPaletteEpoch)
            throws Throwable {
        final int count = allDeformers.size();
        final Object[] guids = new Object[count];
        final Object[] targetGuids = new Object[count];
        final Object[] sources = new Object[count];
        final String[] localNames = new String[count];
        final String[] idStrings = new String[count];
        final Object[] parts = showPartName ? new Object[count] : null;
        final String[] partLocalNames = showPartName ? new String[count] : null;
        final String[] partIdStrings = showPartName ? new String[count] : null;
        final Map<Object, List<Integer>> childrenByParent = new HashMap<>(hashCapacity(count));

        long fingerprint = FNV_OFFSET_BASIS;
        fingerprint = mixLong(fingerprint, showPartName ? BOOL_TRUE_MIX : BOOL_FALSE_MIX);
        fingerprint = mixLong(fingerprint, count);

        // Group deformers by parent GUID in one linear pass to avoid O(D^2) tree scanning.
        for (int i = 0; i < count; i++) {
            final Object deformer = allDeformers.get(i);
            final Object guid = (Object) handles.deformerGetGuid.invokeExact(deformer);
            final Object targetGuid = (Object) handles.deformerGetTargetDeformerGuid.invokeExact(deformer);
            final Object src = (Object) handles.deformerGetSource.invokeExact(deformer);
            final String localName = src == null ? null : (String) (Object) handles.sourceGetLocalName.invokeExact(src);
            final Object idObj = src == null ? null : (Object) handles.sourceGetId.invokeExact(src);
            final String idStr = idObj == null ? null : (String) (Object) handles.idGetIdString.invokeExact(idObj);

            guids[i] = guid;
            targetGuids[i] = targetGuid;
            sources[i] = src;
            localNames[i] = localName;
            idStrings[i] = idStr;

            fingerprint = mixObject(fingerprint, guid);
            fingerprint = mixObject(fingerprint, targetGuid);
            fingerprint = mixObject(fingerprint, localName);
            fingerprint = mixObject(fingerprint, idStr);

            if (showPartName) {
                final Object part = src == null ? null : (Object) handles.sourceGetParent.invokeExact(src);
                final String partName =
                        part == null ? null : (String) (Object) handles.sourceGetLocalName.invokeExact(part);
                final Object partIdObj = part == null ? null : (Object) handles.sourceGetId.invokeExact(part);
                final String partIdStr =
                        partIdObj == null ? null : (String) (Object) handles.idGetIdString.invokeExact(partIdObj);
                parts[i] = part;
                partLocalNames[i] = partName;
                partIdStrings[i] = partIdStr;
                fingerprint = mixObject(fingerprint, partName);
                fingerprint = mixObject(fingerprint, partIdStr);
            }

            List<Integer> siblings = childrenByParent.get(targetGuid);
            if (siblings == null) {
                siblings = new ArrayList<>(INITIAL_CHILDREN_BUCKET_CAP);
                childrenByParent.put(targetGuid, siblings);
            }
            siblings.add(i);
        }

        final ArrayList<Object> items = new ArrayList<>(count + 1);
        final Map<Object, Object> itemByGuid = new HashMap<>(hashCapacity(count + 1));
        final Object rootItem = (Object) handles.comboItemCtor.invokeExact((Object) null, ROOT_DISPLAY_INDENT);
        items.add(rootItem);
        if (rootGuid != null) {
            itemByGuid.put(rootGuid, rootItem);
        }

        final List<Integer> rootChildren = childrenByParent.get(rootGuid);
        if (rootChildren != null && !rootChildren.isEmpty()) {
            // Iterative pre-order walk preserves Cubism's exact DFS ordering without stack overflow risk.
            final List<TraversalFrame> stack = new ArrayList<>(INITIAL_FRAME_STACK_CAP);
            final Set<Object> activePath = new HashSet<>(INITIAL_FRAME_STACK_CAP);
            if (rootGuid != null) {
                activePath.add(rootGuid);
            }
            stack.add(new TraversalFrame(rootChildren, 1, INITIAL_TREE_INDENT, rootGuid));
            while (!stack.isEmpty()) {
                final TraversalFrame top = stack.get(stack.size() - 1);
                if (top.cursor >= top.indices.size()) {
                    stack.remove(stack.size() - 1);
                    if (top.ownedGuid != null) {
                        activePath.remove(top.ownedGuid);
                    }
                    continue;
                }
                final int idx = top.indices.get(top.cursor++);
                final Object src = sources[idx];
                final Object guid = guids[idx];
                final Object item = (Object) handles.comboItemCtor.invokeExact(src, top.indent);
                items.add(item);
                itemByGuid.putIfAbsent(guid, item);

                final List<Integer> children = childrenByParent.get(guid);
                if (children != null && !children.isEmpty() && (guid == null || activePath.add(guid))) {
                    final int nextDepth = top.depth + 1;
                    stack.add(new TraversalFrame(children, nextDepth, indentForDepth(nextDepth), guid));
                }
            }
        }

        final Object comboModel = (Object) handles.comboModelCtor.invokeExact((Object) items);
        handles.comboSetModel.invokeExact(combo, comboModel);

        entry.update(
                selectorFactory,
                modelSource,
                doc,
                showPartName,
                comboModel,
                fingerprint,
                count,
                guids,
                targetGuids,
                sources,
                localNames,
                idStrings,
                parts,
                partLocalNames,
                partIdStrings,
                itemByGuid,
                probe,
                externalMutationVersion,
                deformerPaletteEpoch);
        return itemByGuid;
    }

    private void syncEnabledState(
            final Handles handles, final Object selectorFactory, final Object combo, final JComboBox<?> jCombo)
            throws Throwable {
        if (handles.inspectorGetFormAnimationLock == null
                || handles.inspectorLockInstanceGetter == null
                || handles.inspectorLockActiveAccessor == null) {
            return;
        }
        final Object inspector = (Object) handles.factoryGetInspector.invokeExact(selectorFactory);
        if (inspector == null) {
            return;
        }
        final boolean inspectorEnabled =
                handles.inspectorIsEnabled == null || (boolean) handles.inspectorIsEnabled.invokeExact(inspector);
        final boolean baseEditable = inspectorEnabled && (boolean) handles.inspectorIsEditable.invokeExact(inspector);
        final boolean formAnimLocked;
        if ((boolean) handles.inspectorGetFormAnimationLock.invokeExact(inspector)) {
            final Object lockSingleton = (Object) handles.inspectorLockInstanceGetter.invokeExact();
            formAnimLocked =
                    lockSingleton != null && (boolean) handles.inspectorLockActiveAccessor.invokeExact(lockSingleton);
        } else {
            formAnimLocked = false;
        }
        final boolean nextEnabled = baseEditable && !formAnimLocked;
        if (jCombo.isEnabled() != nextEnabled) {
            handles.comboSetEnabled.invokeExact(combo, nextEnabled);
        }
    }

    private boolean readShowPartName(final Handles handles) throws Throwable {
        if (handles.appSettingInstanceGetter == null
                || handles.appSettingGetDeformer == null
                || handles.deformerSettingShowPartName == null) {
            return false;
        }
        final Object settings = (Object) handles.appSettingInstanceGetter.invokeExact();
        if (settings == null) {
            return false;
        }
        final Object deformerSetting = (Object) handles.appSettingGetDeformer.invokeExact(settings);
        return deformerSetting != null && (boolean) handles.deformerSettingShowPartName.invokeExact(deformerSetting);
    }

    private Object resolveRootGuid(final Handles handles) throws Throwable {
        final Object companion = (Object) handles.guidCompanionField.invokeExact();
        return companion == null ? null : (Object) handles.guidRootAccessor.invokeExact(companion);
    }

    private static EditStateProbe readEditState(final EditStateHandles editState, final Object doc) throws Throwable {
        if (editState == null || doc == null) {
            return null;
        }
        final Object editMode = (Object) editState.docGetCurrentEditMode.invokeExact(doc);
        if (!editState.editModeClass.isInstance(editMode)) {
            return null;
        }
        final boolean editing = (boolean) editState.editModeIsEditing.invokeExact(editMode);
        final Object currentUndo = (Object) editState.editModeGetCurrentUndo.invokeExact(editMode);
        final long lastModifiedTimeMs = (long) editState.editModeGetLastModifiedTimeMs.invokeExact(editMode);
        final Object undoManager = (Object) editState.editModeGetUndoManager.invokeExact(editMode);
        if (undoManager == null) {
            return null;
        }
        final UndoState undo = readUndoState(editState, undoManager);
        if (undo == null) {
            return null;
        }
        final Object linkedUndoManager = (Object) editState.editModeGetLinkedUndoManager.invokeExact(editMode);
        if (linkedUndoManager != null && linkedUndoManager != undoManager) {
            final UndoState linked = readUndoState(editState, linkedUndoManager);
            if (linked == null) {
                return null;
            }
            return new EditStateProbe(
                    editMode,
                    undoManager,
                    undo.topUndo(),
                    linkedUndoManager,
                    linked.topUndo(),
                    editing,
                    currentUndo,
                    lastModifiedTimeMs,
                    undo.position(),
                    undo.size(),
                    linked.position(),
                    linked.size());
        }
        return new EditStateProbe(
                editMode,
                undoManager,
                undo.topUndo(),
                null,
                null,
                editing,
                currentUndo,
                lastModifiedTimeMs,
                undo.position(),
                undo.size(),
                0,
                0);
    }

    private static UndoState readUndoState(final EditStateHandles editState, final Object undoManager)
            throws Throwable {
        final int position = (int) editState.undoManagerGetCurrentPos.invokeExact(undoManager);
        final List<?> undoList = (List<?>) (Object) editState.undoManagerGetUndoList.invokeExact(undoManager);
        if (undoList == null) {
            return null;
        }
        final int size = undoList.size();
        if (position < 0 || position > size) {
            return null;
        }
        final Object topUndo = position > 0 ? undoList.get(position - 1) : null;
        return new UndoState(topUndo, position, size);
    }

    int cachedFactoryCount() {
        synchronized (cacheLock) {
            return factoryCaches.size();
        }
    }

    private void pruneStaleEntries() {
        synchronized (cacheLock) {
            factoryCaches.removeIf(FactoryCacheEntry::isCleared);
        }
    }

    private FactoryCacheEntry getOrCreateEntry(final Object selectorFactory) {
        synchronized (cacheLock) {
            FactoryCacheEntry found = null;
            final Iterator<FactoryCacheEntry> it = factoryCaches.iterator();
            while (it.hasNext()) {
                final FactoryCacheEntry candidate = it.next();
                final Object referent = candidate.factoryRef.get();
                if (referent == null || candidate.isCleared()) {
                    it.remove();
                } else if (referent == selectorFactory) {
                    found = candidate;
                }
            }
            if (found == null) {
                found = new FactoryCacheEntry(selectorFactory);
                factoryCaches.add(found);
            }
            return found;
        }
    }

    private void invalidateCache(final Object selectorFactory) {
        synchronized (cacheLock) {
            final Iterator<FactoryCacheEntry> it = factoryCaches.iterator();
            while (it.hasNext()) {
                final FactoryCacheEntry candidate = it.next();
                final Object referent = candidate.factoryRef.get();
                if (referent == null || referent == selectorFactory || candidate.isCleared()) {
                    it.remove();
                }
            }
        }
    }

    private static int hashCapacity(final int expectedSize) {
        return Math.max(HASH_INITIAL_BUCKET_CAP, (int) (expectedSize / HASH_LOAD_FACTOR) + 1);
    }

    private static String indentForDepth(final int depth) {
        if (depth < INDENT_BY_DEPTH.length) {
            return INDENT_BY_DEPTH[depth];
        }
        return TREE_INDENT_STEP.repeat(depth);
    }

    private static String[] createIndentTable() {
        final String[] table = new String[PRECOMPUTED_INDENT_DEPTHS];
        table[0] = ROOT_DISPLAY_INDENT;
        for (int i = 1; i < table.length; i++) {
            table[i] = table[i - 1] + TREE_INDENT_STEP;
        }
        return table;
    }

    private static long mixLong(final long hash, final long value) {
        return HashMix64.fnv1a(hash, value);
    }

    private static long mixObject(final long hash, final Object value) {
        return mixLong(hash, value == null ? 0L : Integer.toUnsignedLong(value.hashCode()));
    }

    private static final class TraversalFrame {
        private final List<Integer> indices;
        private final int depth;
        private final String indent;
        private final Object ownedGuid;
        private int cursor;

        private TraversalFrame(
                final List<Integer> indices, final int depth, final String indent, final Object ownedGuid) {
            this.indices = indices;
            this.depth = depth;
            this.indent = indent;
            this.ownedGuid = ownedGuid;
        }
    }

    private record UndoState(Object topUndo, int position, int size) {}

    private record EditStateProbe(
            Object editMode,
            Object undoManager,
            Object topUndo,
            Object linkedUndoManager,
            Object linkedTopUndo,
            boolean editing,
            Object currentUndo,
            long lastModifiedTimeMs,
            int undoPos,
            int undoSize,
            int linkedUndoPos,
            int linkedUndoSize) {

        private boolean isClean() {
            return !editing && currentUndo == null;
        }
    }

    private record EditStateHandles(
            Class<?> editModeClass,
            MethodHandle docGetCurrentEditMode,
            MethodHandle editModeIsEditing,
            MethodHandle editModeGetCurrentUndo,
            MethodHandle editModeGetLastModifiedTimeMs,
            MethodHandle editModeGetUndoManager,
            MethodHandle editModeGetLinkedUndoManager,
            MethodHandle undoManagerGetCurrentPos,
            MethodHandle undoManagerGetUndoList) {

        private static EditStateHandles resolve(final HostHandleBinder binder) {
            try {
                final Class<?> editModeCls = binder.loadClass("editMode");
                binder.loadClass("undoManager");
                binder.loadClass("groupUndo");
                final MethodHandle docGetCurrentEditMode = binder.virtual("docGetCurrentEditMode", OBJ_TO_OBJ);
                final MethodHandle editModeIsEditing = binder.virtual("editModeIsEditing", OBJ_TO_BOOL);
                final MethodHandle editModeGetCurrentUndo = binder.virtual("editModeGetCurrentUndo", OBJ_TO_OBJ);
                final MethodHandle editModeGetLastModifiedTimeMs =
                        binder.virtual("editModeGetLastModifiedTimeMs", OBJ_TO_LONG);
                final MethodHandle editModeGetUndoManager = binder.virtual("editModeGetUndoManager", OBJ_TO_OBJ);
                final MethodHandle editModeGetLinkedUndoManager =
                        binder.virtual("editModeGetLinkedUndoManager", OBJ_TO_OBJ);
                final MethodHandle undoManagerGetCurrentPos = binder.virtual("undoManagerGetCurrentPos", OBJ_TO_INT);
                final MethodHandle undoManagerGetUndoList = binder.virtual("undoManagerGetUndoList", OBJ_TO_OBJ);
                return new EditStateHandles(
                        editModeCls,
                        docGetCurrentEditMode,
                        editModeIsEditing,
                        editModeGetCurrentUndo,
                        editModeGetLastModifiedTimeMs,
                        editModeGetUndoManager,
                        editModeGetLinkedUndoManager,
                        undoManagerGetCurrentPos,
                        undoManagerGetUndoList);
            } catch (final ReflectiveOperationException | LinkageError failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }
    }

    private record Handles(
            Class<?> factoryClass,
            Class<?> comboModelClass,
            MethodHandle factoryGetValues,
            MethodHandle factoryGetInspector,
            MethodHandle factoryGetCombo,
            MethodHandle selectableGetWrap,
            MethodHandle wrapGetDoc,
            MethodHandle wrapGetModel,
            MethodHandle wrapGetObj,
            MethodHandle docGetModelSource,
            MethodHandle modelGetAllDeformers,
            MethodHandle objGetSource,
            MethodHandle sourceGetTargetDeformerGuid,
            MethodHandle sourceGetLocalName,
            MethodHandle sourceGetId,
            MethodHandle sourceGetParent,
            MethodHandle idGetIdString,
            MethodHandle deformerGetGuid,
            MethodHandle deformerGetTargetDeformerGuid,
            MethodHandle deformerGetSource,
            MethodHandle comboGetJComboBox,
            MethodHandle comboSetModel,
            MethodHandle comboSetSelectedItem,
            MethodHandle comboSetEnabled,
            MethodHandle comboModelCtor,
            MethodHandle comboItemCtor,
            MethodHandle guidCompanionField,
            MethodHandle guidRootAccessor,
            MethodHandle inspectorIsEnabled,
            MethodHandle inspectorIsEditable,
            MethodHandle appSettingInstanceGetter,
            MethodHandle appSettingGetDeformer,
            MethodHandle deformerSettingShowPartName,
            MethodHandle inspectorGetFormAnimationLock,
            MethodHandle inspectorLockInstanceGetter,
            MethodHandle inspectorLockActiveAccessor,
            EditStateHandles editState) {

        private static Handles resolve(final ClassLoader loader) throws ReflectiveOperationException {
            final HostHandleBinder binder = HostHandleBinder.forLoader(BINDING_TABLE, loader);
            final Class<?> factoryCls = binder.loadClass("factory");
            final Class<?> comboModelCls = binder.loadClass("comboModel");

            final MethodHandle factoryGetValues = binder.virtual("factoryGetValues", OBJ_TO_OBJ);
            final MethodHandle factoryGetInspector = binder.virtual("factoryGetInspector", OBJ_TO_OBJ);
            final MethodHandle factoryGetCombo = binder.virtual("factoryGetCombo", OBJ_TO_OBJ);
            final MethodHandle selectableGetWrap = binder.virtual("selectableGetWrap", OBJ_TO_OBJ);
            final MethodHandle wrapGetDoc = binder.virtual("wrapGetDoc", OBJ_TO_OBJ);
            final MethodHandle wrapGetModel = binder.virtual("wrapGetModel", OBJ_TO_OBJ);
            final MethodHandle wrapGetObj = binder.virtual("wrapGetObj", OBJ_TO_OBJ);
            final MethodHandle docGetModelSource = binder.virtual("docGetModelSource", OBJ_TO_OBJ);
            final MethodHandle modelGetAllDeformers = binder.virtual("modelGetAllDeformers", OBJ_TO_OBJ);
            final MethodHandle objGetSource = binder.virtual("objGetSource", OBJ_TO_OBJ);
            final MethodHandle sourceGetTargetDeformerGuid = binder.virtual("sourceGetTargetDeformerGuid", OBJ_TO_OBJ);
            final MethodHandle sourceGetLocalName = binder.virtual("sourceGetLocalName", OBJ_TO_OBJ);
            final MethodHandle sourceGetId = binder.virtual("sourceGetId", OBJ_TO_OBJ);
            final MethodHandle sourceGetParent = binder.virtual("sourceGetParent", OBJ_TO_OBJ);
            final MethodHandle idGetIdString = binder.virtual("idGetIdString", OBJ_TO_OBJ);
            final MethodHandle deformerGetGuid = binder.virtual("deformerGetGuid", OBJ_TO_OBJ);
            final MethodHandle deformerGetTargetDeformerGuid =
                    binder.virtual("deformerGetTargetDeformerGuid", OBJ_TO_OBJ);
            final MethodHandle deformerGetSource = binder.virtual("deformerGetSource", OBJ_TO_OBJ);
            final MethodHandle comboGetJComboBox = binder.virtual("comboGetJComboBox", OBJ_TO_OBJ);
            final MethodHandle comboSetModel = binder.virtual("comboSetModel", OBJ_OBJ_TO_VOID);
            final MethodHandle comboSetSelectedItem = binder.virtual("comboSetSelectedItem", OBJ_OBJ_TO_VOID);
            final MethodHandle comboSetEnabled = binder.virtual("comboSetEnabled", OBJ_BOOL_TO_VOID);
            final MethodHandle comboModelCtor = binder.construct("comboModelCtor", OBJ_TO_OBJ);
            final MethodHandle comboItemCtor = binder.construct("comboItemCtor", OBJ_STR_TO_OBJ);
            final MethodHandle guidCompanionField = binder.getter("guidCompanionField", STATIC_TO_OBJ);
            final MethodHandle guidRootAccessor = binder.virtual("guidRootAccessor", OBJ_TO_OBJ);
            final MethodHandle inspectorIsEnabled = binder.optionalVirtual("inspectorIsEnabled", OBJ_TO_BOOL);
            final MethodHandle inspectorIsEditable = binder.virtual("inspectorIsEditable", OBJ_TO_BOOL);

            MethodHandle appSettingInstanceGetter = null;
            MethodHandle appSettingGetDeformer = null;
            MethodHandle deformerSettingShowPartName = null;
            try {
                appSettingInstanceGetter = binder.optionalGetter("appSettingInstanceGetter", STATIC_TO_OBJ);
                appSettingGetDeformer = binder.optionalVirtual("appSettingGetDeformer", OBJ_TO_OBJ);
                deformerSettingShowPartName = binder.optionalVirtual("deformerSettingShowPartName", OBJ_TO_BOOL);
            } catch (final ReflectiveOperationException | LinkageError failure) {
                FatalErrors.rethrowIfFatal(failure);
                appSettingInstanceGetter = null;
                appSettingGetDeformer = null;
                deformerSettingShowPartName = null;
            }

            MethodHandle inspectorGetFormAnimationLock = null;
            MethodHandle inspectorLockInstanceGetter = null;
            MethodHandle inspectorLockActiveAccessor = null;
            try {
                inspectorGetFormAnimationLock = binder.optionalVirtual("inspectorGetFormAnimationLock", OBJ_TO_BOOL);
                inspectorLockInstanceGetter = binder.optionalGetter("inspectorLockInstanceGetter", STATIC_TO_OBJ);
                inspectorLockActiveAccessor = binder.optionalVirtual("inspectorLockActiveAccessor", OBJ_TO_BOOL);
            } catch (final ReflectiveOperationException | LinkageError failure) {
                FatalErrors.rethrowIfFatal(failure);
                inspectorGetFormAnimationLock = null;
                inspectorLockInstanceGetter = null;
                inspectorLockActiveAccessor = null;
            }

            final EditStateHandles editState = EditStateHandles.resolve(binder);

            return new Handles(
                    factoryCls,
                    comboModelCls,
                    factoryGetValues,
                    factoryGetInspector,
                    factoryGetCombo,
                    selectableGetWrap,
                    wrapGetDoc,
                    wrapGetModel,
                    wrapGetObj,
                    docGetModelSource,
                    modelGetAllDeformers,
                    objGetSource,
                    sourceGetTargetDeformerGuid,
                    sourceGetLocalName,
                    sourceGetId,
                    sourceGetParent,
                    idGetIdString,
                    deformerGetGuid,
                    deformerGetTargetDeformerGuid,
                    deformerGetSource,
                    comboGetJComboBox,
                    comboSetModel,
                    comboSetSelectedItem,
                    comboSetEnabled,
                    comboModelCtor,
                    comboItemCtor,
                    guidCompanionField,
                    guidRootAccessor,
                    inspectorIsEnabled,
                    inspectorIsEditable,
                    appSettingInstanceGetter,
                    appSettingGetDeformer,
                    deformerSettingShowPartName,
                    inspectorGetFormAnimationLock,
                    inspectorLockInstanceGetter,
                    inspectorLockActiveAccessor,
                    editState);
        }
    }

    private static final class FactoryCacheEntry {
        private final WeakReference<Object> factoryRef;
        private volatile WeakReference<Object> modelSourceRef;
        private volatile WeakReference<Object> comboModelRef;
        private volatile WeakReference<Object> docRef;
        private WeakReference<Object> editModeRef;
        private WeakReference<Object> undoManagerRef;
        private boolean hasTopUndo;
        private WeakReference<Object> topUndoRef;
        private WeakReference<Object> linkedUndoManagerRef;
        private boolean hasLinkedUndo;
        private WeakReference<Object> linkedTopUndoRef;
        private boolean hasLinkedTopUndo;
        private boolean editBaselineValid;
        private long lastModifiedTimeMs;
        private int undoPos;
        private int undoSize;
        private int linkedUndoPos;
        private int linkedUndoSize;
        private long externalMutationVersion;
        private long deformerPaletteEpoch;
        private boolean showPartName;
        private long fingerprint;
        private int deformerCount;
        private Object[] guids;
        private Object[] targetGuids;
        private WeakReference<Object>[] sourceRefs;
        private String[] localNames;
        private String[] idStrings;
        private WeakReference<Object>[] partRefs;
        private String[] partLocalNames;
        private String[] partIdStrings;
        private Map<Object, WeakReference<Object>> itemByGuid;

        private FactoryCacheEntry(final Object selectorFactory) {
            this.factoryRef = new WeakReference<>(selectorFactory);
        }

        private boolean isCleared() {
            final WeakReference<Object> modelRef = modelSourceRef;
            final WeakReference<Object> comboRef = comboModelRef;
            final WeakReference<Object> documentRef = docRef;
            return factoryRef.refersTo(null)
                    || (modelRef != null && modelRef.refersTo(null))
                    || (comboRef != null && comboRef.refersTo(null))
                    || (documentRef != null && documentRef.refersTo(null));
        }

        private boolean matchesFastPath(
                final Handles handles,
                final Object modelSource,
                final Object doc,
                final boolean currentShowPartName,
                final ComboBoxModel<?> installedModel,
                final int allDeformersSize,
                final long currentExternalMutationVersion,
                final long currentDeformerPaletteEpoch,
                final EditStateProbe probe) {
            if (!editBaselineValid || probe == null || !probe.isClean()) {
                return false;
            }
            if (comboModelRef == null
                    || installedModel == null
                    || !handles.comboModelClass.isInstance(installedModel)
                    || !comboModelRef.refersTo(installedModel)
                    || modelSourceRef == null
                    || modelSource == null
                    || !modelSourceRef.refersTo(modelSource)
                    || docRef == null
                    || doc == null
                    || !docRef.refersTo(doc)
                    || itemByGuid == null
                    || showPartName != currentShowPartName
                    || allDeformersSize != deformerCount
                    || externalMutationVersion != currentExternalMutationVersion
                    || deformerPaletteEpoch != currentDeformerPaletteEpoch) {
                return false;
            }
            if (!sameRef(editModeRef, true, probe.editMode())
                    || !sameRef(undoManagerRef, true, probe.undoManager())
                    || !sameRef(topUndoRef, hasTopUndo, probe.topUndo())
                    || !sameRef(linkedUndoManagerRef, hasLinkedUndo, probe.linkedUndoManager())
                    || !sameRef(linkedTopUndoRef, hasLinkedTopUndo, probe.linkedTopUndo())) {
                return false;
            }
            return lastModifiedTimeMs == probe.lastModifiedTimeMs()
                    && undoPos == probe.undoPos()
                    && undoSize == probe.undoSize()
                    && linkedUndoPos == probe.linkedUndoPos()
                    && linkedUndoSize == probe.linkedUndoSize();
        }

        private void recordEditBaseline(
                final Object doc,
                final EditStateProbe probe,
                final long currentExternalMutationVersion,
                final long currentDeformerPaletteEpoch) {
            this.docRef = updateRef(this.docRef, doc);
            this.editModeRef = updateRef(this.editModeRef, probe.editMode());
            this.undoManagerRef = updateRef(this.undoManagerRef, probe.undoManager());
            this.hasTopUndo = probe.topUndo() != null;
            this.topUndoRef = updateRef(this.topUndoRef, probe.topUndo());
            this.hasLinkedUndo = probe.linkedUndoManager() != null;
            this.linkedUndoManagerRef = updateRef(this.linkedUndoManagerRef, probe.linkedUndoManager());
            this.hasLinkedTopUndo = probe.linkedTopUndo() != null;
            this.linkedTopUndoRef = updateRef(this.linkedTopUndoRef, probe.linkedTopUndo());
            this.lastModifiedTimeMs = probe.lastModifiedTimeMs();
            this.undoPos = probe.undoPos();
            this.undoSize = probe.undoSize();
            this.linkedUndoPos = probe.linkedUndoPos();
            this.linkedUndoSize = probe.linkedUndoSize();
            this.externalMutationVersion = currentExternalMutationVersion;
            this.deformerPaletteEpoch = currentDeformerPaletteEpoch;
            this.editBaselineValid = true;
        }

        private void clearEditBaseline() {
            this.editBaselineValid = false;
            this.editModeRef = null;
            this.undoManagerRef = null;
            this.hasTopUndo = false;
            this.topUndoRef = null;
            this.hasLinkedUndo = false;
            this.linkedUndoManagerRef = null;
            this.hasLinkedTopUndo = false;
            this.linkedTopUndoRef = null;
        }

        private static boolean sameRef(final WeakReference<Object> cached, final boolean hadValue, final Object live) {
            if (!hadValue) {
                return live == null;
            }
            return cached != null && live != null && cached.refersTo(live);
        }

        private static WeakReference<Object> updateRef(final WeakReference<Object> existing, final Object target) {
            if (target == null) {
                return null;
            }
            if (existing != null && existing.refersTo(target)) {
                return existing;
            }
            return new WeakReference<>(target);
        }

        private boolean matches(
                final Handles handles,
                final Object modelSource,
                final boolean currentShowPartName,
                final ComboBoxModel<?> installedModel,
                final List<?> allDeformers)
                throws Throwable {
            if (comboModelRef == null
                    || installedModel == null
                    || !handles.comboModelClass.isInstance(installedModel)
                    || comboModelRef.get() != installedModel
                    || modelSourceRef == null
                    || modelSourceRef.get() != modelSource
                    || itemByGuid == null
                    || showPartName != currentShowPartName
                    || allDeformers.size() != deformerCount) {
                return false;
            }
            if (currentShowPartName && (partRefs == null || partLocalNames == null || partIdStrings == null)) {
                return false;
            }
            long curFingerprint = FNV_OFFSET_BASIS;
            curFingerprint = mixLong(curFingerprint, currentShowPartName ? BOOL_TRUE_MIX : BOOL_FALSE_MIX);
            curFingerprint = mixLong(curFingerprint, deformerCount);
            for (int i = 0; i < deformerCount; i++) {
                final Object deformer = allDeformers.get(i);
                final Object guid = (Object) handles.deformerGetGuid.invokeExact(deformer);
                final Object targetGuid = (Object) handles.deformerGetTargetDeformerGuid.invokeExact(deformer);
                final Object src = (Object) handles.deformerGetSource.invokeExact(deformer);
                if (!Objects.equals(guid, guids[i])
                        || !Objects.equals(targetGuid, targetGuids[i])
                        || sourceRefs[i].get() != src) {
                    return false;
                }
                final String localName =
                        src == null ? null : (String) (Object) handles.sourceGetLocalName.invokeExact(src);
                final Object idObj = src == null ? null : (Object) handles.sourceGetId.invokeExact(src);
                final String idStr = idObj == null ? null : (String) (Object) handles.idGetIdString.invokeExact(idObj);
                if (!Objects.equals(localName, localNames[i]) || !Objects.equals(idStr, idStrings[i])) {
                    return false;
                }
                curFingerprint = mixObject(curFingerprint, guid);
                curFingerprint = mixObject(curFingerprint, targetGuid);
                curFingerprint = mixObject(curFingerprint, localName);
                curFingerprint = mixObject(curFingerprint, idStr);
                if (currentShowPartName) {
                    final Object part = src == null ? null : (Object) handles.sourceGetParent.invokeExact(src);
                    final WeakReference<Object> prevPartRef = partRefs[i];
                    if (prevPartRef == null ? part != null : prevPartRef.get() != part) {
                        return false;
                    }
                    final String partName =
                            part == null ? null : (String) (Object) handles.sourceGetLocalName.invokeExact(part);
                    final Object partIdObj = part == null ? null : (Object) handles.sourceGetId.invokeExact(part);
                    final String partIdStr =
                            partIdObj == null ? null : (String) (Object) handles.idGetIdString.invokeExact(partIdObj);
                    if (!Objects.equals(partName, partLocalNames[i]) || !Objects.equals(partIdStr, partIdStrings[i])) {
                        return false;
                    }
                    curFingerprint = mixObject(curFingerprint, partName);
                    curFingerprint = mixObject(curFingerprint, partIdStr);
                }
            }
            return curFingerprint == fingerprint;
        }

        // Verified host combo-box model and item list carry erased host element types.
        @SuppressWarnings("unchecked")
        private void update(
                final Object selectorFactory,
                final Object modelSource,
                final Object doc,
                final boolean currentShowPartName,
                final Object comboModel,
                final long nextFingerprint,
                final int count,
                final Object[] nextGuids,
                final Object[] nextTargetGuids,
                final Object[] nextSources,
                final String[] nextLocalNames,
                final String[] nextIdStrings,
                final Object[] nextParts,
                final String[] nextPartLocalNames,
                final String[] nextPartIdStrings,
                final Map<Object, Object> nextItemByGuid,
                final EditStateProbe probe,
                final long currentExternalMutationVersion,
                final long currentDeformerPaletteEpoch) {
            if (factoryRef.get() != selectorFactory) {
                return;
            }
            this.modelSourceRef = new WeakReference<>(modelSource);
            this.comboModelRef = new WeakReference<>(comboModel);
            this.docRef = updateRef(this.docRef, doc);
            this.showPartName = currentShowPartName;
            this.fingerprint = nextFingerprint;
            this.deformerCount = count;
            this.guids = nextGuids;
            this.targetGuids = nextTargetGuids;
            this.sourceRefs = (WeakReference<Object>[]) new WeakReference<?>[count];
            for (int i = 0; i < count; i++) {
                this.sourceRefs[i] = new WeakReference<>(nextSources[i]);
            }
            if (currentShowPartName && nextParts != null) {
                this.partRefs = (WeakReference<Object>[]) new WeakReference<?>[count];
                for (int i = 0; i < count; i++) {
                    this.partRefs[i] = nextParts[i] == null ? null : new WeakReference<>(nextParts[i]);
                }
                this.partLocalNames = nextPartLocalNames;
                this.partIdStrings = nextPartIdStrings;
            } else {
                this.partRefs = null;
                this.partLocalNames = null;
                this.partIdStrings = null;
            }
            this.localNames = nextLocalNames;
            this.idStrings = nextIdStrings;
            final Map<Object, WeakReference<Object>> weakItemByGuid =
                    new HashMap<>(hashCapacity(nextItemByGuid.size()));
            for (final Map.Entry<Object, Object> mapEntry : nextItemByGuid.entrySet()) {
                weakItemByGuid.put(mapEntry.getKey(), new WeakReference<>(mapEntry.getValue()));
            }
            this.itemByGuid = weakItemByGuid;
            if (probe != null && probe.isClean()) {
                recordEditBaseline(doc, probe, currentExternalMutationVersion, currentDeformerPaletteEpoch);
            } else {
                clearEditBaseline();
            }
        }
    }
}
