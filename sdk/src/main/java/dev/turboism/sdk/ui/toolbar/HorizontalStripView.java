package dev.turboism.sdk.ui.toolbar;

import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, toolkit-neutral declarative model for a single-row interactive strip hosted above or
 * below the Cubism modeling canvas.
 *
 * <p>Supports compact interactive strip controls ({@link ChipButton}, {@link MenuButton},
 * {@link Text}) as well as embedded {@link PanelView} fragments ({@link Panel}).</p>
 *
 * @param items ordered single-row strip items (may be empty when the strip is hidden)
 */
public record HorizontalStripView(List<Item> items) {

    /**
     * Validates and defensively copies the strip items.
     *
     * @param items ordered strip items
     */
    public HorizontalStripView {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        for (final Item item : items) {
            Objects.requireNonNull(item, "item");
        }
    }

    /**
     * Returns an empty strip view.
     *
     * @return empty strip view
     */
    public static HorizontalStripView empty() {
        return new HorizontalStripView(List.of());
    }

    /**
     * Wraps a declarative {@link PanelView} as a single-item horizontal strip view.
     *
     * @param panelView the panel view to host
     * @return strip view wrapping {@code panelView}
     */
    public static HorizontalStripView ofPanel(final PanelView panelView) {
        return new HorizontalStripView(List.of(new Panel(panelView)));
    }

    /** Closed set of declarative items rendered inside a {@link HorizontalStripView}. */
    public sealed interface Item permits ChipButton, MenuButton, Text, Panel {}

    /**
     * Compact flat button with optional native icon, tooltip, and secondary Shift/right-click action.
     *
     * @param id control identifier
     * @param label visible text
     * @param icon optional native icon reference, may be {@code null}
     * @param tooltip optional tooltip text, never {@code null}
     * @param value selection payload emitted on click
     * @param actionId primary action identifier
     * @param secondaryActionId optional secondary action identifier (empty when unused)
     * @param emphasized whether to render with emphasized (active) styling
     * @param enabled whether the button accepts input
     */
    public record ChipButton(
            String id,
            String label,
            UiIconRef icon,
            String tooltip,
            String value,
            String actionId,
            String secondaryActionId,
            boolean emphasized,
            boolean enabled)
            implements Item {
        /**
         * Validates the record components.
         *
         * @param id control identifier
         * @param label visible text
         * @param icon optional native icon reference
         * @param tooltip tooltip text
         * @param value selection payload
         * @param actionId primary action identifier
         * @param secondaryActionId secondary action identifier
         * @param emphasized active styling flag
         * @param enabled enabled flag
         */
        public ChipButton {
            id = requireText(id, "id");
            label = requireText(label, "label");
            tooltip = Objects.requireNonNull(tooltip, "tooltip");
            value = requireText(value, "value");
            actionId = requireText(actionId, "actionId");
            secondaryActionId = Objects.requireNonNull(secondaryActionId, "secondaryActionId");
        }
    }

    /**
     * One entry inside a {@link MenuButton} popup menu.
     *
     * @param value selection payload emitted when clicked
     * @param label visible entry label
     * @param icon optional native icon reference, may be {@code null}
     * @param selected whether this entry represents the currently active item
     * @param enabled whether this entry can be clicked
     */
    public record MenuItem(String value, String label, UiIconRef icon, boolean selected, boolean enabled) {
        /**
         * Validates the record components.
         *
         * @param value selection payload
         * @param label visible label
         * @param icon optional native icon reference
         * @param selected active flag
         * @param enabled enabled flag
         */
        public MenuItem {
            value = requireText(value, "value");
            label = requireText(label, "label");
        }
    }

    /**
     * Compact button that opens a popup menu anchored below the control.
     *
     * @param id control identifier
     * @param label visible button text
     * @param icon optional native icon reference, may be {@code null}
     * @param tooltip tooltip text, never {@code null}
     * @param items menu entries, non-empty
     * @param actionId action identifier dispatched when a menu entry is chosen
     * @param enabled whether the button accepts input
     */
    public record MenuButton(
            String id,
            String label,
            UiIconRef icon,
            String tooltip,
            List<MenuItem> items,
            String actionId,
            boolean enabled)
            implements Item {
        /**
         * Validates the record components.
         *
         * @param id control identifier
         * @param label visible text
         * @param icon optional native icon reference
         * @param tooltip tooltip text
         * @param items popup menu entries
         * @param actionId action identifier
         * @param enabled enabled flag
         */
        public MenuButton {
            id = requireText(id, "id");
            label = requireText(label, "label");
            tooltip = Objects.requireNonNull(tooltip, "tooltip");
            items = List.copyOf(Objects.requireNonNull(items, "items"));
            if (items.isEmpty()) {
                throw new IllegalArgumentException("items must not be empty");
            }
            for (final MenuItem item : items) {
                Objects.requireNonNull(item, "item");
            }
            actionId = requireText(actionId, "actionId");
        }
    }

    /**
     * Compact non-interactive text label or separator inside a horizontal strip.
     *
     * @param value visible text
     * @param muted whether to render in a muted foreground style
     * @param fontScale relative font scale (positive finite value)
     */
    public record Text(String value, boolean muted, float fontScale) implements Item {
        /**
         * Validates the record components.
         *
         * @param value visible text
         * @param muted muted style flag
         * @param fontScale relative font scale
         */
        public Text {
            value = Objects.requireNonNull(value, "value");
            if (!Float.isFinite(fontScale) || fontScale <= 0f) {
                throw new IllegalArgumentException("fontScale must be positive and finite");
            }
        }

        /**
         * Creates a text item with default scale {@code 1.0f}.
         *
         * @param value visible text
         * @param muted muted style flag
         * @return text item
         */
        public static Text of(final String value, final boolean muted) {
            return new Text(value, muted, 1.0f);
        }
    }

    /**
     * Embedded declarative {@link PanelView} rendered via the runtime's panel view renderer.
     *
     * @param content panel view fragment
     */
    public record Panel(PanelView content) implements Item {
        /**
         * Validates the record components.
         *
         * @param content panel view fragment
         */
        public Panel {
            content = Objects.requireNonNull(content, "content");
        }
    }

    private static String requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
