package dev.turboism.sdk.cubism.recentfile;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/** Opaque, cross-session-stable identity of a recently opened Cubism project file. */
@CubismEditor
public record RecentFileId(String value) {
    private static final int MAX_VALUE_LENGTH = 128;

    public RecentFileId {
        value = Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("value must not be blank");
        }
        if (value.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("value must not exceed " + MAX_VALUE_LENGTH + " characters");
        }
    }
}
