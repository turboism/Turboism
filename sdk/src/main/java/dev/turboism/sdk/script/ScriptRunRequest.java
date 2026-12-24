package dev.turboism.sdk.script;

import java.util.Map;
import java.util.Objects;

/**
 * Request to execute one installed script.
 *
 * @param scriptId the script ID
 * @param arguments the arguments
 */
public record ScriptRunRequest(ScriptId scriptId, Map<String, String> arguments) {

    /**
     * Creates a new {@code ScriptRunRequest} instance.
     *
     * @param scriptId the script ID
     * @param arguments the arguments
     */
    public ScriptRunRequest {
        scriptId = Objects.requireNonNull(scriptId, "scriptId");
        arguments = Map.copyOf(Objects.requireNonNull(arguments, "arguments"));
        if (arguments.size() > ScriptContracts.MAX_ARGUMENTS) {
            throw new IllegalArgumentException(
                    "Script arguments are limited to " + ScriptContracts.MAX_ARGUMENTS + " entries");
        }
        arguments.forEach((key, value) -> {
            if (key == null || key.isBlank() || key.length() > ScriptContracts.MAX_IDENTIFIER_LENGTH) {
                throw new IllegalArgumentException(
                        "Script argument keys must contain 1-" + ScriptContracts.MAX_IDENTIFIER_LENGTH + " characters");
            }
            if (value == null || value.length() > ScriptContracts.MAX_ARGUMENT_VALUE_LENGTH) {
                throw new IllegalArgumentException("Script argument values are limited to "
                        + ScriptContracts.MAX_ARGUMENT_VALUE_LENGTH + " characters");
            }
        });
    }

    /**
     * Creates a new {@code ScriptRunRequest} instance.
     *
     * @param scriptId the script ID
     */
    public ScriptRunRequest(final ScriptId scriptId) {
        this(scriptId, Map.of());
    }
}
