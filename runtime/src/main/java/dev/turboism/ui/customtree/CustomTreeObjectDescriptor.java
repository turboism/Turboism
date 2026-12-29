package dev.turboism.ui.customtree;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Lightweight descriptor adapting tree-specific SDK types and synthetic row payloads to the shared
 * custom tree runtime core without modifying SDK type hierarchies.
 *
 * @param <T> custom object type definition
 * @param <O> custom object snapshot
 * @param <E> synthetic row entry payload
 */
public interface CustomTreeObjectDescriptor<T, O, E extends CustomTreeSyntheticEntrySupport<T, O>> {

    /**
     * Declarative context-menu action view adapted from a tree-specific SDK action descriptor.
     *
     * @param <O> custom object snapshot
     * @param id action identifier passed back to the handler
     * @param label display label shown in the popup menu
     * @param separatorBefore whether a separator precedes this item
     * @param visibleWhen predicate controlling visibility
     * @param enabledWhen predicate controlling enabled state
     */
    record MenuAction<O>(
            String id, String label, boolean separatorBefore, Predicate<O> visibleWhen, Predicate<O> enabledWhen) {}

    /**
     * Returns the type identifier declared by {@code type}.
     *
     * @param type type definition
     * @return type identifier
     */
    String typeIdOfType(T type);

    /**
     * Returns the type identifier referenced by {@code object}.
     *
     * @param object object snapshot
     * @return type identifier
     */
    String typeIdOfObject(O object);

    /**
     * Returns the owning model GUID of {@code object}.
     *
     * @param object object snapshot
     * @return owning model GUID
     */
    String modelGuidOf(O object);

    /**
     * Returns the stable object identifier of {@code object}.
     *
     * @param object object snapshot
     * @return object identifier
     */
    String objectIdOf(O object);

    /**
     * Returns the tooltip text of {@code object}.
     *
     * @param object object snapshot
     * @return tooltip text
     */
    String tooltipOf(O object);

    /**
     * Returns the optional parent target declared by {@code object}.
     *
     * @param object object snapshot
     * @return optional parent target representation
     */
    Optional<?> parentTargetOf(O object);

    /**
     * Maps {@code object}'s status to the shared visual tone.
     *
     * @param object object snapshot
     * @return visual status tone
     */
    CustomTreeSyntheticEntrySupport.StatusTone statusToneOf(O object);

    /**
     * Creates a synthetic row entry for the given plugin, object, and type.
     *
     * @param pluginId owning plugin ID
     * @param object snapshot
     * @param type type definition
     * @return synthetic entry
     */
    E createEntry(String pluginId, O object, T type);

    /**
     * Returns the adapted context-menu actions declared on {@code type}.
     *
     * @param type type definition
     * @return ordered context-menu actions
     */
    List<MenuAction<O>> actionsOf(T type);

    /**
     * Builds the optional Inspector view for {@code entry}.
     *
     * @param entry synthetic entry
     * @return optional Inspector view
     */
    Optional<PanelView> buildInspectorView(E entry);

    /**
     * Dispatches an Inspector control action for {@code entry}.
     *
     * @param entry synthetic entry
     * @param actionId action ID
     * @param event optional payload
     */
    void onInspectorAction(E entry, String actionId, Optional<UiActionEvent> event);

    /**
     * Dispatches single-click selection for {@code entry}.
     *
     * @param entry synthetic entry
     */
    void onSelected(E entry);

    /**
     * Dispatches activation for {@code entry}.
     *
     * @param entry synthetic entry
     */
    void onActivated(E entry);

    /**
     * Dispatches a context-menu action invocation for {@code entry}.
     *
     * @param entry synthetic entry
     * @param actionId action ID
     */
    void onAction(E entry, String actionId);

    /**
     * Dispatches a delete request for {@code entry}.
     *
     * @param entry synthetic entry
     */
    void onDeleteRequested(E entry);

    /**
     * Dispatches a visibility toggle for {@code entry}.
     *
     * @param entry synthetic entry
     * @param visible requested visibility
     */
    void onVisibilityToggled(E entry, boolean visible);

    /**
     * Dispatches a lock toggle for {@code entry}.
     *
     * @param entry synthetic entry
     * @param locked requested lock state
     */
    void onLockToggled(E entry, boolean locked);
}
