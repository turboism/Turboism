package dev.turboism.adapter.cubism.command;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.nio.file.Path;
import java.util.Set;

/**
 * Domain-scoped executor for a cohesive family of verified parameterized Editor commands.
 *
 * <p>Each executor owns its selector verification, precondition checks, mutation sequence,
 * and rollback readback so independent command domains stay isolated and fail closed when
 * their verification slice is absent or unverified.</p>
 */
interface VerifiedParameterizedCommandExecutor {

    /**
     * Returns the parameterized commands handled by this domain executor.
     *
     * @return non-empty immutable set of supported commands
     */
    Set<EditorParameterizedCommand> supportedCommands();

    /**
     * Executes a typed parameterized command request on the Swing EDT.
     *
     * @param request the validated parameterized request
     * @param resolvedFile pre-resolved target path for file-backed requests, or {@code null}
     * @return the sanitized command result
     */
    EditorCommandResult execute(EditorParameterizedRequest request, Path resolvedFile);
}
