package dev.turboism.sdk.ui.surface;

import java.util.Objects;

/** One item rendered inside a {@link HostPanelSection}. */
public sealed interface HostPanelItem permits HostPanelItem.Text, HostPanelItem.NativeParameterRow {

    /** Creates a plain text item with an optional tooltip. */
    static Text text(final String text, final String tooltip) {
        return new Text(text, tooltip);
    }

    /** Creates an embedded native parameter row bound to {@code parameterId}. */
    static NativeParameterRow nativeParameterRow(final String parameterId) {
        return new NativeParameterRow(parameterId);
    }

    /** Static text label item. */
    record Text(String text, String tooltip) implements HostPanelItem {
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    /** Embedded native Cubism parameter row widget that reuses the host slider and model write-back. */
    record NativeParameterRow(String parameterId) implements HostPanelItem {
        public NativeParameterRow {
            Objects.requireNonNull(parameterId, "parameterId");
        }
    }
}
