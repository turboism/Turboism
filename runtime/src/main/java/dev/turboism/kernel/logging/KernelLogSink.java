package dev.turboism.kernel.logging;

/**
 * Narrow kernel logging sink contract implemented by {@code dev.turboism.kernel.KernelLog}.
 *
 * <p>Allows leaf and wiring sub-packages under {@code dev.turboism.kernel} to emit structured
 * diagnostics without depending on the kernel composition root.
 */
public interface KernelLogSink {

    /**
     * Records a debug diagnostic message for a named component.
     *
     * @param component logical component name
     * @param message diagnostic message text
     */
    void debug(String component, String message);

    /**
     * Records an informational message for a named component.
     *
     * @param component logical component name
     * @param message informational message text
     */
    void info(String component, String message);

    /**
     * Records a warning message for a named component.
     *
     * @param component logical component name
     * @param message warning message text
     */
    void warn(String component, String message);

    /**
     * Records an error message and optional cause for a named component.
     *
     * @param component logical component name
     * @param message error message text
     * @param failure optional failure cause, or {@code null}
     */
    void error(String component, String message, Throwable failure);
}
