package dev.turboism.sdk.script;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stable identifier of one installed Turboism script.
 *
 * @param value the value
 */
public record ScriptId(String value) {

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    /**
     * Creates a new {@code ScriptId} instance.
     *
     * @param value the value
     */
    public ScriptId {
        value = Objects.requireNonNull(value, "value").trim();
        if (!VALID.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid script id: " + value);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
