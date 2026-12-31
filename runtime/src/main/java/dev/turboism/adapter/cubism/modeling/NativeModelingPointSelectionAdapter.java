package dev.turboism.adapter.cubism.modeling;

import static dev.turboism.adapter.cubism.modeling.NativeModelingPointProjector.*;
import static dev.turboism.mapping.selector.ModelingSelectionSelectorContract.*;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.mesh.SelectionMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** One release-time native selection-only transaction; object selections and foreign point types are retained. */
final class NativeModelingPointSelectionAdapter {
    private final VerifiedMemberResolver resolver;
    private final NativeModelingToolSessionResolver sessions;
    private final NativeModelingToolSessionResolver.Identity identity;
    private final BooleanSupplier leaseCurrent;

    NativeModelingPointSelectionAdapter(
            VerifiedMemberResolver resolver,
            NativeModelingToolSessionResolver sessions,
            NativeModelingToolSessionResolver.Identity identity,
            BooleanSupplier leaseCurrent) {
        this.resolver = resolver;
        this.sessions = sessions;
        this.identity = identity;
        this.leaseCurrent = leaseCurrent;
    }

    boolean sessionActive() {
        return leaseCurrent.getAsBoolean() && sessions.isCurrent(identity);
    }

    boolean current(Snapshot snapshot) {
        return sessionActive() && (snapshot == null || snapshot.sameTargets(capture(resolver, identity)));
    }

    void commit(Snapshot snapshot, List<Integer> ordinals, SelectionMode mode) {
        if (snapshot == null || !current(snapshot)) {
            throw new IllegalStateException("ordinary brush target snapshot is stale");
        }
        if (ordinals.isEmpty()) return;
        final Map<Key, Candidate> requested = new LinkedHashMap<>();
        for (int ordinal : ordinals) {
            if (ordinal < 0 || ordinal >= snapshot.candidates().size()) {
                throw new IllegalArgumentException("brush ordinal is outside the candidate snapshot");
            }
            final Candidate point = snapshot.candidates().get(ordinal);
            requested.put(point.key(), point);
        }
        final Map<Key, Selected> before = read(snapshot);
        final Set<Key> expected = expected(before.keySet(), requested.keySet(), mode);
        if (expected.equals(before.keySet())) return;
        if (modeEditing()) {
            throw new IllegalStateException("another native edit is already in progress");
        }
        // A selection-only GroupUndo follows native ordinary selection history. No model edit,
        // parameter, geometric undo payload or plugin edit session/UI lock is opened.
        final Object undo = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::editModeBegin, identity.mode(), "Selection Brush");
        boolean editing = true;
        try {
            NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::undoCaptureSelection, undo);
            if (!sessionActive() || !modeEditing()) {
                throw new IllegalStateException("ordinary brush target changed while beginning selection");
            }
            for (Map.Entry<Key, Selected> entry : before.entrySet()) {
                requireLease();
                if (!expected.contains(entry.getKey())) {
                    if (!Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                            resolver,
                            GeneratedModelingToolCallSites::pointSelectorRemove,
                            entry.getValue().selector,
                            entry.getValue().ref))) {
                        throw new IllegalStateException("native point selector rejected removal");
                    }
                }
            }
            for (Key key : expected) {
                requireLease();
                if (before.containsKey(key)) continue;
                final Candidate candidate = requested.get(key);
                final Object pointSelector = snapshot.selectorFor(key.owner);
                if (!Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                        resolver,
                        GeneratedModelingToolCallSites::pointSelectorAddWeighted,
                        pointSelector,
                        candidate.ref(),
                        1.0f,
                        true))) {
                    throw new IllegalStateException("native point selector rejected addition");
                }
            }
            requireLease();
            refresh();
            if (!sessionActive() || !read(snapshot).keySet().equals(expected)) {
                throw new IllegalStateException("native point selection readback did not match the requested result");
            }
            // Native endEdit's first argument is isCancel, not isCommit.
            NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::editModeEnd, identity.mode(), false, null);
            editing = false;
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: nested restore runs before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            // Never restore old point refs into a replacement document/mode/model.
            if (editing && sessions.isCurrent(identity)) {
                try {
                    restore(snapshot, before);
                    NativeModelingToolSessionResolver.CALL_SITES.call(
                            resolver, GeneratedModelingToolCallSites::editModeEnd, identity.mode(), true, null);
                    refresh();
                } catch (RuntimeException | Error cleanup) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
                }
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    private Map<Key, Selected> read(Snapshot snapshot) {
        final Map<Key, Selected> selected = new LinkedHashMap<>();
        for (Owner owner : snapshot.owners()) {
            for (Object ref : list(NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::pointSelectorSelectedPoints, owner.pointSelector()))) {
                final Key key = key(resolver, ref);
                if (key == null) continue;
                if (key.owner != owner.source())
                    throw new IllegalStateException("native selected point has foreign ownership");
                final float weight = ((Number) NativeModelingToolSessionResolver.CALL_SITES.call(
                                resolver,
                                GeneratedModelingToolCallSites::pointSelectorWeight,
                                owner.pointSelector(),
                                ref,
                                1.0f))
                        .floatValue();
                if (!Float.isFinite(weight))
                    throw new IllegalStateException("native selected point weight is not finite");
                selected.put(key, new Selected(owner.pointSelector(), ref, weight));
            }
        }
        return selected;
    }

    private void restore(Snapshot snapshot, Map<Key, Selected> before) {
        for (Selected point : new ArrayList<>(read(snapshot).values())) {
            NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::pointSelectorRemove, point.selector, point.ref);
        }
        for (Selected point : before.values()) {
            NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver,
                    GeneratedModelingToolCallSites::pointSelectorAddWeighted,
                    point.selector,
                    point.ref,
                    point.weight,
                    true);
        }
    }

    private void refresh() {
        // Native rectangle/lasso release invalidates this separate UI cache. Publishing
        // object GUIDs alone leaves its old corners intact; setDirty does not dirty the model.
        final Object boundingBox = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingSelectorBoundingBox, identity.selector());
        NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::boundingBoxMarkDirty, boundingBox);
        final Object manager = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::completePackUpdateManager, identity.pack());
        NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver,
                GeneratedModelingToolCallSites::updateManagerRefreshSelection,
                manager,
                identity.component(),
                true,
                false,
                false);
        identity.component().repaint();
    }

    private boolean modeEditing() {
        return Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingModeIsEditing, identity.mode()));
    }

    private void requireLease() {
        if (!sessionActive()) {
            throw new IllegalStateException("ordinary brush activation ended during selection");
        }
    }

    static Set<Key> expected(Set<Key> before, Set<Key> hits, SelectionMode mode) {
        final Set<Key> result = new HashSet<>(before);
        switch (mode) {
            case REPLACE -> {
                result.clear();
                result.addAll(hits);
            }
            case ADD -> result.addAll(hits);
            case REMOVE -> result.removeAll(hits);
            case TOGGLE -> {
                for (Key key : hits) if (!result.remove(key)) result.add(key);
            }
        }
        return Set.copyOf(result);
    }

    private record Selected(Object selector, Object ref, float weight) {}
}
