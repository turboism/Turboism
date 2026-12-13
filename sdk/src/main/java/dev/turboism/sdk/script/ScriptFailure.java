package dev.turboism.sdk.script;

import java.util.Objects;

/** Sanitized failure returned from a script execution. */
public record ScriptFailure(String code, String message) {

    public ScriptFailure {
        code = ScriptContracts.requireTrimmedText(
                code, "code", "Script failure code", ScriptContracts.MAX_IDENTIFIER_LENGTH);
        message = Objects.requireNonNull(message, "message").trim();
        if (message.length() > ScriptContracts.MAX_FAILURE_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("Script failure message is limited to "
                    + ScriptContracts.MAX_FAILURE_MESSAGE_LENGTH + " characters");
        }
    }
}
