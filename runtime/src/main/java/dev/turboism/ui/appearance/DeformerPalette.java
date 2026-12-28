package dev.turboism.ui.appearance;

import dev.turboism.sdk.appearance.DeformerPart;
import java.util.Map;
import java.util.function.Consumer;

/** Retains the theme when the editor starts before the canvas. */
public final class DeformerPalette {
    private static Consumer<Map<DeformerPart, Integer>> current;
    private static Map<DeformerPart, Integer> theme = Map.of();
    private static Object previewOwner;

    private DeformerPalette() {}

    /**
     * Sends the committed colors to a new canvas before enabling previews.
     *
     * @param sink the sink
     */
    public static synchronized void bind(Consumer<Map<DeformerPart, Integer>> sink) {
        sink.accept(theme);
        current = sink;
        previewOwner = null;
    }

    /**
     * Releases the active canvas without disturbing a replacement session.
     *
     * @param sink the sink
     */
    public static synchronized void unbind(Consumer<Map<DeformerPart, Integer>> sink) {
        if (current == sink) {
            current = null;
            previewOwner = null;
            theme = Map.of();
        }
    }

    /** Sets the committed palette and supersedes any active preview. */
    static synchronized void theme(Map<DeformerPart, Integer> palette) {
        final var snapshot = Map.copyOf(palette);
        if (current != null) {
            current.accept(snapshot);
            previewOwner = null;
        }
        theme = snapshot;
    }

    /**
     * Shows temporary colors until the owner ends the preview or a theme replaces it.
     *
     * @param owner the owner
     * @param palette the palette
     */
    public static synchronized void preview(Object owner, Map<DeformerPart, Integer> palette) {
        if (current == null) return;
        previewOwner = owner;
        current.accept(Map.copyOf(palette));
    }

    /**
     * Restores the committed palette only if this owner still controls the preview.
     *
     * @param owner the owner
     */
    public static synchronized void endPreview(Object owner) {
        if (current != null && previewOwner == owner) {
            previewOwner = null;
            current.accept(theme);
        }
    }
}
