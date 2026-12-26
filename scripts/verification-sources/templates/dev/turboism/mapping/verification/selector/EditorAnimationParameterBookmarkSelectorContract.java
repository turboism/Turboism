package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact additive selector contract for Animator parameter bookmark inspection, track-level CRUD,
 * carrier track / label ordering, and headless cross-track copy across all 21 reviewed Cubism
 * Editor releases (5.0.00 through 5.3.05).
 */
public final class EditorAnimationParameterBookmarkSelectorContract {

    /** Adapter slice identifier owning animation parameter bookmark selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Verification capability identifier for read-only parameter bookmark inspection. */
    public static final String READ_CAPABILITY_ID = "cubism.editor-model.animation-parameter-bookmark.read";

    /** Verification capability identifier for undo-protected parameter bookmark mutations and copy. */
    public static final String WRITE_CAPABILITY_ID = "cubism.editor-model.animation-parameter-bookmark.write";

    /** Record aliases newly contributed for parameter bookmark reads. */
    public static final Set<String> READ_RECORD_ALIASES = Set.of(
            "cubism.editor-model.scene-source.bookmark-carrier-track-set",
            "cubism.editor-model.bookmark-carrier-track-set.class",
            "cubism.editor-model.bookmark-carrier-track-set.sorted-track",
            "cubism.editor-model.bookmark-carrier-track-set.all-key-object-list",
            "cubism.editor-model.bookmark-carrier-track-set.contains",
            "cubism.editor-model.bookmark-label-set.class",
            "cubism.editor-model.bookmark-label-set.labels",
            "cubism.editor-model.bookmark-holder.class",
            "cubism.editor-model.bookmark-holder.track-guid",
            "cubism.editor-model.bookmark-holder.label-set",
            "cubism.editor-model.bookmark-label-handler.class",
            "cubism.editor-model.bookmark-label.class",
            "cubism.editor-model.bookmark-group-label.class",
            "cubism.editor-model.bookmark-key-object.class",
            "cubism.editor-model.bookmark-key-object.title",
            "cubism.editor-model.bookmark-key-object.param-id-list",
            "cubism.editor-model.bookmark-key-object.owner-track-guid",
            "cubism.editor-model.bookmark-key-object.track-position",
            "cubism.editor-model.bookmark-key-object.canvas-position",
            "cubism.editor-model.bookmark-key-object.view-position",
            "cubism.editor-model.bookmark-key-object.last-window-pos",
            "cubism.editor-model.track-model.bookmark-label-set",
            "cubism.editor-model.track-model.model-source",
            "cubism.editor-model.track-moc3.bookmark-label-set",
            "cubism.editor-model.track-moc3.model-source",
            "cubism.editor-model.cpoint.class",
            "cubism.editor-model.cpoint.x",
            "cubism.editor-model.cpoint.y");

    /** Record aliases newly contributed for parameter bookmark writes, ordering, copy, and refresh. */
    public static final Set<String> WRITE_RECORD_ALIASES = Set.of(
            "cubism.editor-model.bookmark-carrier-track-set.add-track",
            "cubism.editor-model.bookmark-carrier-track-set.remove-track",
            "cubism.editor-model.bookmark-carrier-track-set.track-change-order",
            "cubism.editor-model.bookmark-carrier-track-set.add-key-object",
            "cubism.editor-model.bookmark-carrier-track-set.remove-key-object",
            "cubism.editor-model.bookmark-carrier-track-set.key-object-change-order",
            "cubism.editor-model.bookmark-key-object.create",
            "cubism.editor-model.bookmark-key-object.set-title",
            "cubism.editor-model.bookmark-key-object.set-owner-track-guid",
            "cubism.editor-model.bookmark-key-object.set-track-position",
            "cubism.editor-model.bookmark-key-object.set-canvas-position",
            "cubism.editor-model.bookmark-key-object.set-view-position",
            "cubism.editor-model.bookmark-key-object.set-last-window-pos",
            "cubism.editor-model.bookmark-key-object.deep-copy",
            "cubism.editor-model.bookmark-key-object.is-same-param-list",
            "cubism.editor-model.bookmark-controller.class",
            "cubism.editor-model.bookmark-controller.update",
            "cubism.editor-model.scene-view-context.class",
            "cubism.editor-model.scene-view-context.bookmark-controller",
            "cubism.editor-model.cpoint.create",
            "cubism.editor-model.copy-context.create");

    /** Every alias newly contributed to the verification records by this contract. */
    public static final Set<String> RECORD_ALIASES = union(READ_RECORD_ALIASES, WRITE_RECORD_ALIASES);

    /** Full alias set required for reading animation parameter bookmarks. */
    public static final Set<String> READ_REQUIRED_ALIASES = union(
            union(READ_RECORD_ALIASES, EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES),
            Set.of(
                    "cubism.editor-model.model-source.parameter-source-set",
                    "cubism.editor-model.parameter-id.class",
                    "cubism.editor-model.parameter-id.create",
                    "cubism.editor-model.parameter-source-set.class",
                    "cubism.editor-model.parameter-source-set.get-by-id",
                    "cubism.editor-model.vector.x",
                    "cubism.editor-model.vector.y"));

    /** Full alias set required for undo-protected animation parameter bookmark writes and copy. */
    public static final Set<String> WRITE_REQUIRED_ALIASES = union(
            union(READ_REQUIRED_ALIASES, WRITE_RECORD_ALIASES),
            union(
                    EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_REQUIRED_ALIASES,
                    Set.of(
                            "cubism.editor-model.scene-document.view-contexts",
                            "cubism.editor-model.simple-undo.create",
                            "cubism.editor-model.vector.create")));

    private static Set<String> union(final Set<String> left, final Set<String> right) {
        final HashSet<String> values = new HashSet<>(left);
        values.addAll(right);
        return Set.copyOf(values);
    }

    private EditorAnimationParameterBookmarkSelectorContract() {}
}
