package dev.turboism.sdk.script;

/**
 * Runtime identity of one script execution.
 *
 * @param value the value
 */
public record ScriptExecutionId(String value) {

    /**
     * Creates a new {@code ScriptExecutionId} instance.
     *
     * @param value the value
     */
    public ScriptExecutionId {
        value = ScriptContracts.requireTrimmedText(
                value, "value", "Script execution id", ScriptContracts.MAX_IDENTIFIER_LENGTH);
    }

    @Override
    public String toString() {
        return value;
    }
}
