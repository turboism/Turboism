package dev.turboism.test.action;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Recording test fake for {@link ActionRegistry}.
 */
public class RecordingActionRegistry implements ActionRegistry {

    private final List<Action> actions = new CopyOnWriteArrayList<>();
    private final Map<String, Action> byId = new ConcurrentHashMap<>();

    @Override
    public Registration register(final String id, final Action action) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(action, "action");
        actions.add(action);
        byId.put(id, action);
        return () -> {
            actions.remove(action);
            byId.remove(id, action);
        };
    }

    /**
     * Returns an immutable snapshot of all registered actions.
     *
     * @return registered actions in registration order
     */
    public List<Action> actions() {
        return List.copyOf(actions);
    }

    /**
     * Returns the identifiers of all registered actions.
     *
     * @return registered action IDs
     */
    public List<String> ids() {
        return actions.stream().map(Action::id).toList();
    }

    /**
     * Looks up a registered action by identifier.
     *
     * @param id action identifier
     * @return matching action, if registered
     */
    public Optional<Action> find(final String id) {
        return Optional.ofNullable(byId.get(id));
    }

    /**
     * Returns the registered action for {@code id}, throwing if absent.
     *
     * @param id action identifier
     * @return matching action
     */
    public Action require(final String id) {
        return find(id).orElseThrow(() -> new NoSuchElementException("Action not found: " + id));
    }

    /**
     * Executes the registered action with an empty action context.
     *
     * @param id action identifier
     */
    public void execute(final String id) {
        execute(id, new ActionContext() {});
    }

    /**
     * Executes the registered action with the supplied context-menu selection.
     *
     * @param id action identifier
     * @param selection context-menu selection exposed to the handler
     */
    public void execute(final String id, final ContextMenuSelection selection) {
        execute(id, new ActionContext() {
            @Override
            public Optional<ContextMenuSelection> contextMenuSelection() {
                return Optional.ofNullable(selection);
            }
        });
    }

    /**
     * Executes the registered action with the given context.
     *
     * @param id action identifier
     * @param context invocation context passed to the action handler
     */
    public void execute(final String id, final ActionContext context) {
        require(id).handler().accept(context);
    }
}
