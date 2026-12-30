package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Updates a parameter group's display name, description, and optionally its identifier without
 * opening the parameter group dialog.
 *
 * @param groupId identifier of the parameter group to update
 * @param name new non-blank display name for the parameter group
 * @param description new description (may be empty, never {@code null})
 * @param newGroupId optional new non-blank identifier for the parameter group, or {@code null} to keep {@code groupId}
 */
@CubismEditor(from = "5.1.02")
public record EditorParameterGroupSettingRequest(String groupId, String name, String description, String newGroupId)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated parameter group setting request.
     *
     * @param groupId identifier of the parameter group to update
     * @param name new non-blank display name for the parameter group
     * @param description new description (may be empty, never {@code null})
     * @param newGroupId optional new non-blank identifier for the parameter group, or {@code null} to keep {@code groupId}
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
        if (newGroupId != null && newGroupId.isBlank()) {
            throw new IllegalArgumentException("newGroupId must not be blank when provided");
        }
    }

    /**
     * Creates a backward-compatible parameter group setting request that preserves the existing
     * group identifier.
     *
     * @param groupId identifier of the parameter group to update
     * @param name new non-blank display name for the parameter group
     * @param description new description (may be empty, never {@code null})
     */
    public EditorParameterGroupSettingRequest(final String groupId, final String name, final String description) {
        this(groupId, name, description, null);
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING;
    }
}
