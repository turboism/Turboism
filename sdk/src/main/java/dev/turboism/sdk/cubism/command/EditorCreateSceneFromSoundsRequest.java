package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed request for {@link EditorParameterizedCommand#CREATE_SCENE_FROM_SOUNDS}, creating one
 * animation scene per granted audio file without opening modal dialogs.
 *
 * @param soundFiles non-empty list of active {@link UserFileMode#READ} grants for audio files
 * @param targetModelName optional linked model resource name to place in each created scene
 *     (defaults to the first linked model resource in the active animation document)
 */
@CubismEditor
public record EditorCreateSceneFromSoundsRequest(List<UserFileHandle> soundFiles, Optional<String> targetModelName)
        implements EditorParameterizedRequest {

    /**
     * Validates active READ audio file grants and optional target model name.
     *
     * @param soundFiles non-empty list of active READ grants for audio files
     * @param targetModelName optional linked model resource name
     */
    public EditorCreateSceneFromSoundsRequest {
        Objects.requireNonNull(soundFiles, "soundFiles");
        targetModelName = Objects.requireNonNull(targetModelName, "targetModelName");
        if (soundFiles.isEmpty()) {
            throw new IllegalArgumentException("soundFiles must not be empty");
        }
        soundFiles = List.copyOf(soundFiles);
        for (UserFileHandle handle : soundFiles) {
            Objects.requireNonNull(handle, "soundFiles entry");
            if (handle.state() != UserFileHandleState.ACTIVE) {
                throw new IllegalArgumentException("every sound file grant must be active");
            }
            if (handle.mode() != UserFileMode.READ) {
                throw new IllegalArgumentException("every sound file grant must have READ mode");
            }
        }
        if (targetModelName.isPresent() && targetModelName.get().isBlank()) {
            throw new IllegalArgumentException("targetModelName must be non-blank when present");
        }
    }

    /**
     * Creates a request targeting the first linked model resource in the active animation document.
     *
     * @param soundFiles non-empty list of active READ audio file grants
     */
    public EditorCreateSceneFromSoundsRequest(final List<UserFileHandle> soundFiles) {
        this(soundFiles, Optional.empty());
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS;
    }

    @Override
    public String commandId() {
        return command().id();
    }
}
