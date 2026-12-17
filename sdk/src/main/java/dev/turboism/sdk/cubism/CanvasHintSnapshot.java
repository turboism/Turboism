package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/** Snapshot of one active Cubism Editor canvas overlay hint banner. */
@CubismEditor
public record CanvasHintSnapshot(String message, Optional<String> key, boolean clickable) {
    public CanvasHintSnapshot {
        message = ProjectContracts.requireText(message, "message");
        key = Objects.requireNonNull(key, "key").map(String::trim).filter(text -> !text.isEmpty());
    }
}
