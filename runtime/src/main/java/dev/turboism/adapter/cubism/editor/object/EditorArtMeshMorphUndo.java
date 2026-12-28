package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;

/** Pure admission snapshots. The eager native creation undo must never be registered too. */
public final class EditorArtMeshMorphUndo implements EditorUndoContribution.UndoAdmission {
    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;
    private final Object controllableSource;
    private final Object formList;
    private final Object targetSet;
    private final Runnable requireCurrent;
    private final Runnable refresh;
    private Object captured;

    /**
     * Creates a morph undo admission without an extended-interpolation controllable source.
     *
     * @param resolver verified member resolver for the active host
     * @param formList native keyform list
     * @param targetSet native morph target set
     * @param requireCurrent callback verifying the document and target are still current
     * @param refresh callback refreshing dependent editor views after undo replay
     */
    public EditorArtMeshMorphUndo(
            final VerifiedMemberResolver resolver,
            final Object formList,
            final Object targetSet,
            final Runnable requireCurrent,
            final Runnable refresh) {
        this(resolver, null, formList, targetSet, requireCurrent, refresh);
    }

    /**
     * Creates a morph undo admission for a controllable source and its morph target set.
     *
     * @param resolver verified member resolver for the active host
     * @param controllableSource native controllable source for extended interpolation sync, or {@code null}
     * @param formList native keyform list
     * @param targetSet native morph target set
     * @param requireCurrent callback verifying the document and target are still current
     * @param refresh callback refreshing dependent editor views after undo replay
     */
    public EditorArtMeshMorphUndo(
            final VerifiedMemberResolver resolver,
            final Object controllableSource,
            final Object formList,
            final Object targetSet,
            final Runnable requireCurrent,
            final Runnable refresh) {
        this.resolver = Objects.requireNonNull(resolver);
        this.callSites = EditorObjectCallSites.open(this.resolver);
        this.controllableSource = controllableSource;
        this.formList = Objects.requireNonNull(formList);
        this.targetSet = Objects.requireNonNull(targetSet);
        this.requireCurrent = Objects.requireNonNull(requireCurrent);
        this.refresh = Objects.requireNonNull(refresh);
    }

    @Override
    public void admit(final Object edit, final String label) {
        requireCurrent.run();
        if (captured != null) throw new IllegalStateException("morph Undo already admitted");
        final Object forms = callSites.construct("cubism.editor-model.list-undo.create", label, formList);
        final Object targets = callSites.invoke("cubism.editor-model.morph-target-set.create-undo", targetSet, label);
        final Object group = callSites.construct("cubism.editor-model.group-undo.create", label);
        add(group, forms);
        add(group, targets);
        ExtendedInterpolationSync.recordUndo(resolver, controllableSource, group, label);
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            // Fail closed rather than refresh another document; do not hide listener errors.
            // Native listener exception isolation remains an exact-host observation.
            requireCurrent.run();
            ExtendedInterpolationSync.rebuild(resolver, controllableSource);
            refresh.run();
            return null;
        });
        if (!Boolean.TRUE.equals(callSites.invoke("cubism.editor-model.undo.add-listener", group, listener))) {
            throw new IllegalStateException("morph Undo listener admission failed");
        }
        // All snapshots and their listener exist before the one root registration. No eager call here.
        add(edit, group);
        captured = group;
    }

    /** Replays the captured native morph undo group and rebuilds extended interpolation state. */
    public void restore() {
        requireCurrent.run();
        // Call the captured group directly, even when native abort has already replayed it.
        // Do not move the history stack: reverse contributions rebuild before_k then the root.
        callSites.invoke(
                "cubism.editor-model.undo.execute-undo", Objects.requireNonNull(captured, "unadmitted morph Undo"));
        ExtendedInterpolationSync.rebuild(resolver, controllableSource);
    }

    private void add(final Object group, final Object child) {
        if (!Boolean.TRUE.equals(callSites.invoke("cubism.editor-model.undo.add", group, child, Boolean.TRUE))) {
            throw new IllegalStateException("morph Undo admission failed");
        }
    }
}
