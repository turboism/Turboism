package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Editor-assigned identity of one layer entry inside a raw layered image.
 *
 * <p>This is a separate identity space from {@link RawImageId}: the value is
 * projected from the native {@code ACLayerEntry.getGuid()} and never from the
 * owning layered-image wrapper or a PSD numeric layer id.</p>
 *
 * @param value the host-issued raw layer identifier, never {@code null}
 */
@CubismEditor
public record RawLayerId(String value) {
    /**
     * Creates a new {@code RawLayerId} instance.
     *
     * @param value the value
     */
    public RawLayerId {
        value = Objects.requireNonNull(value, "value");
    }
}
