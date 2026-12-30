package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

/** Post-state resolution holder shared by {@code BasicDataUndoDecoder}. */
public record BasicDataPostState(Kind kind, Object holder) {

    /** Classification of how post-state was obtained for a BasicData undo entry. */
    public enum Kind {
        /** Captured from the host redo snapshot. */
        REDO,
        /** Read from the live host object when the entry is the current undo tip. */
        LIVE,
        /** No post-state could be safely read. */
        UNAVAILABLE,
        /** The host post-state value type is unsupported. */
        UNSUPPORTED_VALUE
    }

    /**
     * Wraps a host redo snapshot as post-state.
     *
     * @param redo host redo snapshot object
     * @return redo-backed post-state
     */
    public static BasicDataPostState fromRedo(final Object redo) {
        return new BasicDataPostState(Kind.REDO, redo);
    }

    /**
     * Wraps a live host object as post-state.
     *
     * @param live live host object
     * @return live-backed post-state
     */
    public static BasicDataPostState fromLive(final Object live) {
        return new BasicDataPostState(Kind.LIVE, live);
    }

    /**
     * Returns an unavailable post-state sentinel.
     *
     * @return unavailable post-state
     */
    public static BasicDataPostState unavailable() {
        return new BasicDataPostState(Kind.UNAVAILABLE, null);
    }

    /**
     * Returns an unsupported-value post-state sentinel.
     *
     * @return unsupported-value post-state
     */
    public static BasicDataPostState unsupportedValue() {
        return new BasicDataPostState(Kind.UNSUPPORTED_VALUE, null);
    }

    /**
     * Returns whether this post-state was sourced from the live host object.
     *
     * @return {@code true} when backed by live state
     */
    public boolean useLivePost() {
        return kind == Kind.LIVE;
    }
}
