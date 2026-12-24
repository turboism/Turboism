package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of one active Cubism Editor canvas overlay hint banner.
 *
 * @param message the detail message
 * @param key the key
 * @param clickable the clickable
 */
@CubismEditor
public record CanvasHintSnapshot(String message, Optional<String> key, boolean clickable) {
    /**
     * Creates a new {@code CanvasHintSnapshot} instance.
     *
     * @param message the detail message
     * @param key the key
     * @param clickable the clickable
     */
    public CanvasHintSnapshot {
        message = ProjectContracts.requireText(message, "message");
        key = Objects.requireNonNull(key, "key").map(String::trim).filter(text -> !text.isEmpty());
    }
}
