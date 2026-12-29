package dev.turboism.sdk.action;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Registry for actions that can be bound to menus or invoked by the framework. */
public interface ActionRegistry {

    /**
     * Registers an action under {@code id} and returns the registration handle whose
     * {@code close()} removes it again.
     *
     * @param id framework-unique action id
     * @param action the action definition to publish
     * @return the registration; closing it unregisters the action
     */
    Registration register(String id, Action action);

    /** An invocable action shown under its {@link #label()} and dispatched to {@link #handler()}. */
    interface Action {
        /**
         * Returns the framework-unique action id.
         *
         * @return the ID
         */
        String id();

        /**
         * Returns the user-facing action label.
         *
         * @return the label
         */
        String label();

        /**
         * Returns the callback invoked with the invocation's {@link ActionContext}.
         *
         * @return the handler
         */
        Consumer<ActionContext> handler();

        /**
         * Returns the action's declared default keyboard shortcut in canonical
         * {@code "Ctrl+Shift+S"}-style text, or {@link Optional#empty()} when the action
         * ships unbound. The runtime keybinding service may bind or rebind it; the user
         * always wins over this declared default.
         *
         * @return an optional default shortcut
         */
        default Optional<String> defaultShortcut() {
            return Optional.empty();
        }

        /**
         * Returns the invocation scope of this action.
         *
         * <p>Defaults to {@link ActionScope#GLOBAL_COMMAND} so existing actions without an
         * explicit scope remain globally invocable.</p>
         *
         * @return the action scope
         */
        default ActionScope scope() {
            return ActionScope.GLOBAL_COMMAND;
        }

        /**
         * Returns an action with the given identity, display label and handler.
         *
         * @param id action identity matching the {@code register} id
         * @param label display text
         * @param handler invoked with the invocation context on trigger
         * @return the resulting {@code Action}
         */
        static Action of(final String id, final String label, final Consumer<ActionContext> handler) {
            return new SimpleAction(id, label, handler);
        }

        /**
         * Returns an action with the given identity, display label, declared default
         * shortcut and handler.
         *
         * @param id action identity matching the {@code register} id
         * @param label display text
         * @param defaultShortcut declared default shortcut text such as {@code "Ctrl+Alt+K"},
         *     or {@code null}/blank for none
         * @param handler invoked with the invocation context on trigger
         * @return the resulting {@code Action}
         */
        static Action of(
                final String id,
                final String label,
                final String defaultShortcut,
                final Consumer<ActionContext> handler) {
            return new ShortcutAction(id, label, defaultShortcut, handler);
        }

        /**
         * Returns an action with the given identity, display label, declared default
         * shortcut, invocation scope and handler.
         *
         * @param id action identity matching the {@code register} id
         * @param label display text
         * @param defaultShortcut declared default shortcut text such as {@code "Ctrl+Alt+K"},
         *     or {@code null}/blank for none
         * @param scope invocation scope declaring whether this action is a global command or an
         *     internal panel widget callback
         * @param handler invoked with the invocation context on trigger
         * @return the resulting {@code Action}
         */
        static Action of(
                final String id,
                final String label,
                final String defaultShortcut,
                final ActionScope scope,
                final Consumer<ActionContext> handler) {
            return new ScopedAction(id, label, defaultShortcut, scope, handler);
        }

        /**
         * Returns an action scoped to {@link ActionScope#INTERNAL_WIDGET} for panel widget
         * callbacks driven by {@link UiActionEvent}.
         *
         * @param id action identity matching the {@code register} id
         * @param label display text
         * @param handler invoked with the invocation context on trigger
         * @return the resulting internal widget {@code Action}
         */
        static Action internalWidget(final String id, final String label, final Consumer<ActionContext> handler) {
            return new ScopedAction(id, label, "", ActionScope.INTERNAL_WIDGET, handler);
        }
    }

    /**
     * Value-style {@link Action} implementation for registrations that carry
     * no per-callback state.
     *
     * @param id action identity
     * @param label display text
     * @param handler invoked with the invocation context on trigger
     */
    record SimpleAction(String id, String label, Consumer<ActionContext> handler) implements Action {
        /**
         * Creates a new {@code SimpleAction} instance.
         *
         * @param id the ID
         * @param label the label
         * @param handler the handler
         */
        public SimpleAction {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(handler, "handler");
        }
    }

    /**
     * Value-style {@link Action} implementation carrying a declared default shortcut.
     *
     * @param id action identity
     * @param label display text
     * @param shortcut declared default shortcut text; blank means unbound
     * @param handler invoked with the invocation context on trigger
     */
    record ShortcutAction(String id, String label, String shortcut, Consumer<ActionContext> handler) implements Action {
        /**
         * Creates a new {@code ShortcutAction} instance.
         *
         * @param id the ID
         * @param label the label
         * @param shortcut the shortcut
         * @param handler the handler
         */
        public ShortcutAction {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(handler, "handler");
            shortcut = shortcut == null ? "" : shortcut;
        }

        @Override
        public Optional<String> defaultShortcut() {
            return shortcut.isBlank() ? Optional.empty() : Optional.of(shortcut);
        }
    }

    /**
     * Value-style {@link Action} implementation carrying both a declared default shortcut and an
     * explicit {@link ActionScope}.
     *
     * @param id action identity
     * @param label display text
     * @param shortcut declared default shortcut text; blank means unbound
     * @param scope invocation scope for this action
     * @param handler invoked with the invocation context on trigger
     */
    record ScopedAction(String id, String label, String shortcut, ActionScope scope, Consumer<ActionContext> handler)
            implements Action {
        /**
         * Creates a new {@code ScopedAction} instance.
         *
         * @param id the ID
         * @param label the label
         * @param shortcut the shortcut
         * @param scope the invocation scope
         * @param handler the handler
         */
        public ScopedAction {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(handler, "handler");
            shortcut = shortcut == null ? "" : shortcut;
        }

        @Override
        public Optional<String> defaultShortcut() {
            return shortcut.isBlank() ? Optional.empty() : Optional.of(shortcut);
        }
    }

    /** Per-invocation context handed to an {@link Action} handler. */
    interface ActionContext {
        /**
         * UI control event for panel-originated actions, if this invocation has one.
         *
         * @return an optional UI event
         */
        default Optional<UiActionEvent> uiEvent() {
            return Optional.empty();
        }

        /**
         * Object selection for context-menu-originated actions, if this invocation has one.
         *
         * @return an optional context menu selection
         */
        default Optional<ContextMenuSelection> contextMenuSelection() {
            return Optional.empty();
        }

        /**
         * Panel-tab context for panel floating/docking actions, if present.
         *
         * @return an optional panel tab selection
         */
        default Optional<dev.turboism.sdk.ui.context.PanelTabSelection> panelTabSelection() {
            return Optional.empty();
        }
    }
}
