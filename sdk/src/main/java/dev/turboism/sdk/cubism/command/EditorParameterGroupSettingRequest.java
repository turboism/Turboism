package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Updates a parameter group's display name and description without opening the parameter group dialog.
 *
 * @param groupId identifier of the parameter group to update
 * @param name new non-blank display name for the parameter group
 * @param description new description (may be empty, never {@code null})
 */
@CubismEditor(from = "5.1.02")
public record EditorParameterGroupSettingRequest(String groupId, String name, String description)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated parameter group setting request.
     *
     * @param groupId identifier of the parameter group to update
     * @param name new non-blank display name for the parameter group
     * @param description new description (may be empty, never {@code null})
     */
    public EditorParameterGroupSettingRequest {
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        if (groupId.isBlank()) {
            throw new IllegalArgumentException("groupId must not be blank");
        }
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING;
    }
}
