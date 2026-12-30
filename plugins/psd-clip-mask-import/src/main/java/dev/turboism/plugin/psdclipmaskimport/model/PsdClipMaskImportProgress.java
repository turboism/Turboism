package dev.turboism.plugin.psdclipmaskimport.model;

/** Progress surface for one PSD clip-mask import. */
public interface PsdClipMaskImportProgress extends AutoCloseable {

    public void show();

    default void hide() {}

    public void preparing();

    public void awaitingConfirmation();

    public void applying();

    public void focus();

    public boolean cancellationRequested();

    @Override
    public void close();

    public static PsdClipMaskImportProgress noop() {
        return NoopProgress.INSTANCE;
    }

    public enum NoopProgress implements PsdClipMaskImportProgress {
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
