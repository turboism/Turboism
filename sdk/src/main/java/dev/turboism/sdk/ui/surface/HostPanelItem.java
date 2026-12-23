package dev.turboism.sdk.ui.surface;

import java.util.Objects;

/** One item rendered inside a {@link HostPanelSection}. */
public sealed interface HostPanelItem permits HostPanelItem.Text, HostPanelItem.NativeParameterRow {

    /**
     * Creates a plain text item with an optional tooltip.
     *
     * @param text the visible label text, never {@code null}
     * @param tooltip the optional tooltip text, may be {@code null}
     * @return a new immutable text item
     */
    static Text text(final String text, final String tooltip) {
        return new Text(text, tooltip);
    }

    /**
     * Creates an embedded native parameter row bound to {@code parameterId}.
     *
     * @param parameterId the host parameter identifier, never {@code null}
     * @return a new native parameter row item
     */
    static NativeParameterRow nativeParameterRow(final String parameterId) {
        return new NativeParameterRow(parameterId);
    }

    /**
     * Static text label item.
     *
     * @param text the visible label text, never {@code null}
     * @param tooltip the optional tooltip text, may be {@code null}
     */
    record Text(String text, String tooltip) implements HostPanelItem {
        /**
         * Validates non-null text for a static label item.
         *
         * @param text the visible label text, never {@code null}
         * @param tooltip the optional tooltip text, may be {@code null}
         */
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Embedded native Cubism parameter row widget that reuses the host slider and model write-back.
     *
     * @param parameterId the host parameter identifier, never {@code null}
     */
    record NativeParameterRow(String parameterId) implements HostPanelItem {
        /**
         * Validates non-null parameter identity for an embedded native row.
         *
         * @param parameterId the host parameter identifier, never {@code null}
         */
        public NativeParameterRow {
            Objects.requireNonNull(parameterId, "parameterId");
        }
    }
}
