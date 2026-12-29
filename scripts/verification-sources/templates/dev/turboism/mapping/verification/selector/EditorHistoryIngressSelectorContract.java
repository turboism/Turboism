package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact public selectors required to observe native Editor Undo-history state changes.
 *
 * <p>These selectors let the runtime register a state-change listener on the active document's
 * native undo manager, so an edit performed through the Cubism UI — which never enters the
 * Turboism facade — can still be observed. The listener is a trigger only: it carries no
 * verified fact and must not be treated as commit proof. The facts themselves come from the
 * already-admitted history read aliases in {@link EditorHistoryReadSelectorContract}.</p>
 *
 * <p>The listener contract deliberately reuses the {@code cubism.editor-history.read}
 * capability: registering an observer on the undo manager reads history state and performs no
 * model mutation, so no new capability is admitted.</p>
 *
 * <p>The selectors are admitted for the reviewed 5.2.03, 5.3.02 and 5.3.03 records: each
 * record's selectors were verified directly against that version's reviewed artifact.</p>
 */
public final class EditorHistoryIngressSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "adapter.editor-model.readwrite";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = EditorHistoryReadSelectorContract.CAPABILITY_ID;

    /**
     * The inherited {@code beginEdit} entry of {@code com.live2d.cubism.doc.ACEditMode}, which the
     * scene and game-data editors reach.
     *
     * <p>The modeling editor does not reach it: {@code CModelingEditMode_Main} overrides
     * {@code beginEdit} and, while form animation is active, returns through
     * {@code CModelEditAnimationHandler} without calling {@code super}. It is admitted because the
     * scene editor ({@code CSceneEditMode}) and the game-data editor
     * ({@code CGameDataEditMode_Main} via {@code CGameDataEditMode_Base}) both resolve their
     * {@code beginEdit} to this one. {@code CSceneEditMode} declares no override of its own, so
     * there is no third target.</p>
     */
    public static final String BASE_EDIT_ENTRY_ALIAS = "cubism.editor-history.edit-mode.begin";

    /**
     * The modeling editor's own {@code beginEdit} entry, which the four HR-05 ingress families
     * actually reach.
     *
     * <p>It belongs to the mature Editor surface and is already admitted under its own alias, so it
     * is deliberately <em>not</em> part of {@link #REQUIRED_ALIASES}: adding it there would change
     * what exact Cubism 5.3.03 excludes, and 5.3.03 is expected to keep excluding this whole
     * family.</p>
     */
    public static final String MODELING_EDIT_ENTRY_ALIAS = "cubism.editor-model.edit-mode.begin";

    /** Verified {@code CUndoManager.addEdit(ACUndoable)} hook selector alias. */
    public static final String MANAGER_ADD_EDIT_ALIAS = "cubism.editor-history.manager.add-edit";
    /** Verified {@code CUndoManager.undo()} hook selector alias. */
    public static final String MANAGER_UNDO_ALIAS = "cubism.editor-history.manager.undo";
    /** Verified {@code CUndoManager.redo()} hook selector alias. */
    public static final String MANAGER_REDO_ALIAS = "cubism.editor-history.manager.redo";
    /** Verified {@code CUndoManager.clear()} hook selector alias. */
    public static final String MANAGER_CLEAR_ALIAS = "cubism.editor-history.manager.clear";
    /** Verified {@code CUndoManager.revert()} hook selector alias. */
    public static final String MANAGER_REVERT_ALIAS = "cubism.editor-history.manager.revert";
    /** Verified {@code CUndoManager.undoRedoTo(int)} hook selector alias. */
    public static final String MANAGER_UNDO_REDO_TO_ALIAS = "cubism.editor-history.manager.move-to";
    /** Verified {@code CUndoManager.createGroupUndoForAllHistory(String, boolean)} hook selector alias. */
    public static final String MANAGER_CREATE_GROUP_UNDO_FOR_ALL_HISTORY_ALIAS =
            "cubism.editor-history.manager.create-group-undo-for-all-history";
    /** Verified {@code CUndoManager.enabled} field selector alias. */
    public static final String MANAGER_ENABLED_FIELD_ALIAS = "cubism.editor-history.manager.enabled-field";
    /** Verified {@code CUndoManager.currentPos} field selector alias. */
    public static final String MANAGER_CURRENT_POS_FIELD_ALIAS = "cubism.editor-history.manager.current-pos-field";

    /** Complete set of verified {@code CUndoManager} state-mutating hook selector aliases. */
    public static final Set<String> MANAGER_HOOK_ALIASES = Set.of(
            MANAGER_ADD_EDIT_ALIAS,
            MANAGER_UNDO_ALIAS,
            MANAGER_REDO_ALIAS,
            MANAGER_CLEAR_ALIAS,
            MANAGER_REVERT_ALIAS,
            MANAGER_UNDO_REDO_TO_ALIAS,
            MANAGER_CREATE_GROUP_UNDO_FOR_ALL_HISTORY_ALIAS,
            MANAGER_ENABLED_FIELD_ALIAS,
            MANAGER_CURRENT_POS_FIELD_ALIAS);

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.manager.undo-state-listener",
            "cubism.editor-history.manager.undo-state-listener-remove",
            "cubism.editor-history.undo-state-listener.class",
            "cubism.editor-history.edit-mode.begin",
            MANAGER_ADD_EDIT_ALIAS,
            MANAGER_UNDO_ALIAS,
            MANAGER_REDO_ALIAS,
            MANAGER_CLEAR_ALIAS,
            MANAGER_REVERT_ALIAS,
            MANAGER_UNDO_REDO_TO_ALIAS,
            MANAGER_CREATE_GROUP_UNDO_FOR_ALL_HISTORY_ALIAS,
            MANAGER_ENABLED_FIELD_ALIAS,
            MANAGER_CURRENT_POS_FIELD_ALIAS);

    private EditorHistoryIngressSelectorContract() {}
}
