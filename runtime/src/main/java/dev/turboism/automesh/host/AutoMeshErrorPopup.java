package dev.turboism.automesh.host;

/**
 * Presents one Auto Mesh failure dialog without blocking the guard.
 *
 * <p>The runtime supplies the Swing implementation; tests and headless runtimes replace it with a
 * recording or no-op hook.</p>
 */
@FunctionalInterface
public interface AutoMeshErrorPopup {

    /** Hook that discards every popup. */
    AutoMeshErrorPopup NONE = (title, message) -> {};

    /**
     * Shows one error dialog.
     *
     * @param title the already-localized dialog title
     * @param message the already-localized error text
     */
    void show(String title, String message);
}
