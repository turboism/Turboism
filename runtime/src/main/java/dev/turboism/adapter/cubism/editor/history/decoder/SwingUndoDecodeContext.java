package dev.turboism.adapter.cubism.editor.history.decoder;

/**
 * Execution context governing whether Tier-2 Swing undo decoders may invoke authorized read-only
 * getters on live host targets to reconstruct lazily populated post-state fields.
 */
public enum SwingUndoDecodeContext {
    /**
     * Decoding an edit as it is pushed onto the tip of a Swing {@code UndoManager} via
     * {@code addEdit}. The live host target reflects this edit's post-state, so authorized
     * read-only live-target getters may be used when the edit's own {@code after} field has not
     * yet been populated by {@code undo()}.
     */
    ADD_EDIT_TIP(true),

    /**
     * Decoding an edit during snapshot projection or historical stack inspection. Live host
     * targets may have diverged from this edit's post-state, so live-target reads are forbidden.
     */
    SNAPSHOT_PROJECTION(false);

    private final boolean allowLiveTargetPostState;

    SwingUndoDecodeContext(final boolean allowLiveTargetPostState) {
        this.allowLiveTargetPostState = allowLiveTargetPostState;
    }

    /**
     * Returns whether Tier-2 decoders may read live host targets to reconstruct lazily populated
     * post-state fields.
     *
     * @return {@code true} only for {@link #ADD_EDIT_TIP}
     */
    public boolean allowLiveTargetPostState() {
        return allowLiveTargetPostState;
    }
}
