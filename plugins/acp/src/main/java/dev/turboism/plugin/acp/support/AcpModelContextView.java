package dev.turboism.plugin.acp.support;

/**
 * View-side contract for binding active Cubism model entities and editor selection context to the
 * ACP composer.
 */
public interface AcpModelContextView {

    /**
     * Binds a callback invoked on demand when the user types {@code @} in the composer so the
     * plugin can trigger a lazy background refresh of the model entity index when dirty.
     *
     * @param refreshAction callback requesting a non-blocking model entity refresh
     */
    void bindModelEntityRefresh(Runnable refreshAction);

    /**
     * Updates the cached model entity snapshot supplied to {@code @} completion and selection chip
     * display labels.
     *
     * @param snapshot immutable model entity snapshot
     */
    void showModelEntities(AcpModelEntityIndex.ModelEntitySnapshot snapshot);

    /**
     * Updates the collapsible selection context chip strip above the composer.
     *
     * @param selection immutable editor selection snapshot
     */
    void showSelectionContext(AcpSelectionContext selection);

    /**
     * Returns the current selection context displayed by the composer chip strip.
     *
     * @return current selection context
     */
    AcpSelectionContext selectionContext();

    /**
     * Reports whether the user currently has selection context attachment enabled for the next
     * non-command turn.
     *
     * @return {@code true} if selection context should be attached
     */
    boolean isSelectionContextIncluded();

    /**
     * Sets whether selection context is attached to the next non-command prompt.
     *
     * @param include {@code true} to attach selection context, {@code false} to omit it
     */
    void setSelectionContextIncluded(boolean include);
}
