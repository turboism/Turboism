package dev.turboism.adapter.cubism.temporarydeform;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Coordinates per-frame model-update coalescing across all selected
 * {@link NativeTemporaryDeformTarget} instances during a single pointer press or drag event.
 *
 * <p>Independent targets defer {@code CModel.update()} until the end of the event so an {@code N}-target
 * drag frame triggers at most one model propagation. When parent and child deformers/drawables are
 * co-selected, writing across an ancestor-descendant boundary flushes dirty models immediately so
 * child {@code CPointRefEx} canvas-to-local projections observe the updated parent transform.</p>
 */
final class TemporaryDeformFrameBatch {

    private final Map<Object, Set<Object>> selectedAncestorsBySource;
    private final boolean hasHierarchyDependencies;
    private final Set<Object> dirtySources = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> dirtyModels = Collections.newSetFromMap(new IdentityHashMap<>());

    private TemporaryDeformFrameBatch(final Map<Object, Set<Object>> selectedAncestorsBySource) {
        this.selectedAncestorsBySource = selectedAncestorsBySource;
        this.hasHierarchyDependencies = !selectedAncestorsBySource.isEmpty();
    }

    static TemporaryDeformFrameBatch forTargets(
            final TemporaryDeformHostBindings bindings, final List<NativeTemporaryDeformTarget> targets) {
        if (targets == null || targets.size() <= 1) {
            return new TemporaryDeformFrameBatch(Map.of());
        }
        final Set<Object> selectedSources = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final NativeTemporaryDeformTarget target : targets) {
            final Object source = target.source();
            if (source != null) {
                selectedSources.add(source);
            }
        }
        if (selectedSources.size() <= 1) {
            return new TemporaryDeformFrameBatch(Map.of());
        }
        final Map<Object, Set<Object>> ancestorsBySource = new IdentityHashMap<>();
        for (final NativeTemporaryDeformTarget target : targets) {
            final Object source = target.source();
            if (source == null) {
                continue;
            }
            final Iterable<?> parents = NativeTargetHostSupport.readParentDeformers(bindings, source);
            if (parents == null) {
                continue;
            }
            Set<Object> matched = null;
            for (final Object parent : parents) {
                if (parent != null && parent != source && selectedSources.contains(parent)) {
                    if (matched == null) {
                        matched = Collections.newSetFromMap(new IdentityHashMap<>());
                    }
                    matched.add(parent);
                }
            }
            if (matched != null) {
                ancestorsBySource.put(source, matched);
            }
        }
        return new TemporaryDeformFrameBatch(ancestorsBySource);
    }

    @FunctionalInterface
    interface FrameAction {
        void run() throws ReflectiveOperationException;
    }

    void runBatched(final List<NativeTemporaryDeformTarget> targets, final FrameAction action)
            throws ReflectiveOperationException {
        begin(targets);
        try {
            action.run();
        } finally {
            endAndFlush(targets);
        }
    }

    void begin(final List<NativeTemporaryDeformTarget> targets) {
        dirtySources.clear();
        dirtyModels.clear();
        for (final NativeTemporaryDeformTarget target : targets) {
            target.setFrameBatch(this);
        }
    }

    void beforeTargetWrite(final NativeTemporaryDeformTarget target) throws ReflectiveOperationException {
        if (!hasHierarchyDependencies || dirtySources.isEmpty()) {
            return;
        }
        final Object source = target.source();
        if (source == null) {
            return;
        }
        if (hasAncestorDescendantOverlap(source)) {
            flush();
        }
    }

    void markDirty(final NativeTemporaryDeformTarget target, final Object model) {
        final Object source = target.source();
        if (source != null) {
            dirtySources.add(source);
        }
        if (model != null) {
            dirtyModels.add(model);
        }
    }

    void endAndFlush(final List<NativeTemporaryDeformTarget> targets) throws ReflectiveOperationException {
        try {
            for (final NativeTemporaryDeformTarget target : targets) {
                target.setFrameBatch(null);
            }
            flush();
        } finally {
            dirtySources.clear();
            dirtyModels.clear();
        }
    }

    private void flush() throws ReflectiveOperationException {
        if (dirtyModels.isEmpty()) {
            dirtySources.clear();
            return;
        }
        try {
            for (final Object model : dirtyModels) {
                NativeTargetHostSupport.propagateModelChanges(model);
            }
        } finally {
            dirtyModels.clear();
            dirtySources.clear();
        }
    }

    private boolean hasAncestorDescendantOverlap(final Object source) {
        final Set<Object> ancestors = selectedAncestorsBySource.get(source);
        if (ancestors != null) {
            for (final Object dirty : dirtySources) {
                if (ancestors.contains(dirty)) {
                    return true;
                }
            }
        }
        for (final Object dirty : dirtySources) {
            final Set<Object> dirtyAncestors = selectedAncestorsBySource.get(dirty);
            if (dirtyAncestors != null && dirtyAncestors.contains(source)) {
                return true;
            }
        }
        return false;
    }
}
