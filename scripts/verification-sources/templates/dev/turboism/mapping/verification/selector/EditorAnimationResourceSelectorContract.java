package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact additive selector contract for Editor animation resource tree inspection,
 * broken-link diagnostics, and undo-protected resource/group mutations across all
 * 21 reviewed Cubism Editor releases (5.0.00 through 5.3.05).
 *
 * <p>Tree traversal intentionally uses {@code CResourceGroup#getChildren()} recursively
 * rather than the 5.3.00+ {@code CResourceGroup#getDescendant(boolean)} helper so that
 * every reviewed release shares one uniform traversal path.</p>
 */
public final class EditorAnimationResourceSelectorContract {

    /** Adapter slice identifier owning animation resource selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Verification capability identifier for read-only animation resource tree inspection. */
    public static final String READ_CAPABILITY_ID = "cubism.editor-model.animation-resource.read";

    /** Verification capability identifier for undo-protected animation resource/group mutations. */
    public static final String WRITE_CAPABILITY_ID = "cubism.editor-model.animation-resource.write";

    /** Record aliases consumed by animation resource tree read and broken-link diagnostics. */
    public static final Set<String> READ_RECORD_ALIASES = Set.of(
            "cubism.editor-model.animation.resource-manager",
            "cubism.editor-model.resource-manager.class",
            "cubism.editor-model.resource-manager.root-group",
            "cubism.editor-model.resource-entry.class",
            "cubism.editor-model.resource-entry.guid",
            "cubism.editor-model.resource-entry.parent",
            "cubism.editor-model.resource-data.class",
            "cubism.editor-model.resource-data.name",
            "cubism.editor-model.resource-data.custom-name",
            "cubism.editor-model.resource-data.path",
            "cubism.editor-model.resource-data.resource-ref",
            "cubism.editor-model.resource-data.is-valid",
            "cubism.editor-model.resource-group.class",
            "cubism.editor-model.resource-group.name",
            "cubism.editor-model.resource-group.children",
            "cubism.editor-model.resource-ref.class",
            "cubism.editor-model.resource-ref.is-valid",
            "cubism.editor-model.resource-ref.is-available",
            "cubism.editor-model.resource-ref.src-file",
            "cubism.editor-model.resource-ref.users",
            "cubism.editor-model.resource-file.class",
            "cubism.editor-model.resource-linked-model.class",
            "cubism.editor-model.resource-linked-moc3.class",
            "cubism.editor-model.resource-linked-sound.class",
            "cubism.editor-model.resource-linked-image.class",
            "cubism.editor-model.resource-linked-guide-images.class",
            "cubism.editor-model.resource-linked-qt-clone.class");

    /** Record aliases additionally consumed by undo-protected resource/group mutations, relinking, and model replacement. */
    public static final Set<String> WRITE_RECORD_ALIASES = Set.of(
            "cubism.editor-model.resource-manager.update-map",
            "cubism.editor-model.resource-manager.get-resource-for",
            "cubism.editor-model.resource-data.rename",
            "cubism.editor-model.resource-group.create",
            "cubism.editor-model.resource-group.set-name",
            "cubism.editor-model.resource-group.add-entry",
            "cubism.editor-model.resource-group.add-ref",
            "cubism.editor-model.resource-group.remove-entry",
            "cubism.editor-model.resource-file.set-src-file",
            "cubism.editor-model.resource-ref.reload",
            "cubism.editor-model.resource-linked-model.reload",
            "cubism.editor-model.resource-reload-context.companion",
            "cubism.editor-model.resource-reload-context.create",
            "cubism.editor-model.track-model.reset-model");

    /** Optional 5.2+ extension alias for resetting scene view contexts after model reload; absent on 5.0-5.1. */
    public static final Set<String> RESET_ALL_VIEW_CONTEXT_EXTENSION_ALIASES =
            Set.of("cubism.editor-model.scene-document.reset-all-view-context");

    /** Every alias newly contributed to the verification records by this contract. */
    public static final Set<String> RECORD_ALIASES = union(READ_RECORD_ALIASES, WRITE_RECORD_ALIASES);

    /** Full alias set required for reading animation resource trees and track bindings. */
    public static final Set<String> READ_REQUIRED_ALIASES =
            union(READ_RECORD_ALIASES, EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES);

    /** Full alias set required for undo-protected resource/group writes and relinking. */
    public static final Set<String> WRITE_REQUIRED_ALIASES = union(
            union(READ_REQUIRED_ALIASES, WRITE_RECORD_ALIASES),
            EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_REQUIRED_ALIASES);

    private static Set<String> union(final Set<String> left, final Set<String> right) {
        final HashSet<String> values = new HashSet<>(left);
        values.addAll(right);
        return Set.copyOf(values);
    }

    private EditorAnimationResourceSelectorContract() {}
}
