package dev.turboism.plugin.psdclipmaskimport.model;

/** Progress surface for one PSD clip-mask import. */
public interface PsdClipMaskImportProgress extends AutoCloseable {

    /** Displays the progress surface. */
    public void show();

    /** Hides the progress surface if visible. */
    default void hide() {}

    /** Updates progress to the preparing phase. */
    public void preparing();

    /** Updates progress to the confirmation-waiting phase. */
    public void awaitingConfirmation();

    /** Updates progress to the batch-apply phase. */
    public void applying();

    /** Brings the active progress surface to the foreground. */
    public void focus();

    /**
     * Returns whether the user or shutdown has requested cancellation.
     *
     * @return {@code true} if cancellation was requested
     */
    public boolean cancellationRequested();

    @Override
    public void close();

    /**
     * Returns a shared no-op progress implementation.
     *
     * @return no-op progress instance
     */
    public static PsdClipMaskImportProgress noop() {
        return NoopProgress.INSTANCE;
    }

    /** Singleton no-op {@link PsdClipMaskImportProgress} implementation. */
    public enum NoopProgress implements PsdClipMaskImportProgress {
        /** Shared no-op progress instance. */
        INSTANCE;

        @Override
        public void show() {}

        @Override
        public void preparing() {}

        @Override
        public void awaitingConfirmation() {}

        @Override
        public void applying() {}

        @Override
        public void focus() {}

        @Override
        public boolean cancellationRequested() {
            return false;
        }

        @Override
        public void close() {}
    }
}
