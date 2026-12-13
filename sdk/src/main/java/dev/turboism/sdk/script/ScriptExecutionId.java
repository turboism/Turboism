package dev.turboism.sdk.script;

/** Runtime identity of one script execution. */
public record ScriptExecutionId(String value) {

    public ScriptExecutionId {
        value = ScriptContracts.requireTrimmedText(
                value, "value", "Script execution id", ScriptContracts.MAX_IDENTIFIER_LENGTH);
    }

    @Override
    public String toString() {
        return value;
    }
}
