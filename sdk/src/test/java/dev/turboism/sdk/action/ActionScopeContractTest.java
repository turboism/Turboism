package dev.turboism.sdk.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class ActionScopeContractTest {

    @Test
    void existingActionFactoriesDefaultToGlobalCommand() {
        final ActionRegistry.Action simple = ActionRegistry.Action.of("plugin.run", "Run", ignored -> {});
        assertEquals(ActionScope.GLOBAL_COMMAND, simple.scope());
        assertTrue(simple.defaultShortcut().isEmpty());

        final ActionRegistry.Action shortcut =
                ActionRegistry.Action.of("plugin.bound", "Bound", "Ctrl+Shift+R", ignored -> {});
        assertEquals(ActionScope.GLOBAL_COMMAND, shortcut.scope());
        assertEquals(Optional.of("Ctrl+Shift+R"), shortcut.defaultShortcut());

        final ActionRegistry.Action custom = new ActionRegistry.Action() {
            @Override
            public String id() {
                return "plugin.custom";
            }

            @Override
            public String label() {
                return "Custom";
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> {};
            }
        };
        assertEquals(ActionScope.GLOBAL_COMMAND, custom.scope());
    }

    @Test
    void internalWidgetAndScopedActionFactoriesPreserveScopeAndShortcut() {
        final ActionRegistry.Action widget =
                ActionRegistry.Action.internalWidget("panel.slider", "Adjust Slider", ignored -> {});
        assertEquals(ActionScope.INTERNAL_WIDGET, widget.scope());
        assertTrue(widget.defaultShortcut().isEmpty());

        final ActionRegistry.Action scoped = ActionRegistry.Action.of(
                "plugin.scoped", "Scoped", "Ctrl+Alt+S", ActionScope.INTERNAL_WIDGET, ignored -> {});
        assertEquals(ActionScope.INTERNAL_WIDGET, scoped.scope());
        assertEquals(Optional.of("Ctrl+Alt+S"), scoped.defaultShortcut());

        assertThrows(
                NullPointerException.class,
                () -> ActionRegistry.Action.of("plugin.bad", "Bad", null, null, ignored -> {}));
    }

    @Test
    void actionDescriptorRetainsFourArgBackwardsCompatibilityAndValidatesScope() {
        final ActionDescriptor legacy =
                new ActionDescriptor("dev.example.plugin", "example.run", "Run", Optional.empty());
        assertEquals(ActionScope.GLOBAL_COMMAND, legacy.scope());

        final ActionDescriptor widget = new ActionDescriptor(
                "dev.example.plugin", "example.slider", "Slider", Optional.empty(), ActionScope.INTERNAL_WIDGET);
        assertEquals(ActionScope.INTERNAL_WIDGET, widget.scope());

        assertThrows(
                NullPointerException.class,
                () -> new ActionDescriptor("dev.example.plugin", "example.bad", "Bad", Optional.empty(), null));
    }
}
