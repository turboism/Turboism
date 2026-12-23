package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Creates and opens a new animation document with a validated non-blank title.
 *
 * @param name animation document title ({@code 1..128} non-control characters)
 */
@CubismEditor
public record EditorNewAnimationRequest(String name) implements EditorParameterizedRequest {

    /** Minimum allowed trimmed animation title length. */
    public static final int MIN_NAME_LENGTH = 1;
    /** Maximum allowed trimmed animation title length. */
    public static final int MAX_NAME_LENGTH = 128;

    /**
     * Validates and trims the requested animation document title.
     *
     * @param name animation document title ({@code 1..128} non-control characters)
     */
    public EditorNewAnimationRequest {
        Objects.requireNonNull(name, "name");
        name = name.trim();
        if (name.length() < MIN_NAME_LENGTH || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "name must be between " + MIN_NAME_LENGTH + " and " + MAX_NAME_LENGTH + " characters");
        }
        for (int index = 0; index < name.length(); index++) {
            if (Character.isISOControl(name.charAt(index))) {
                throw new IllegalArgumentException("name must not contain control characters");
            }
        }
    }

    /**
     * @return the parameterized command this request drives: new animation
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.NEW_ANIMATION;
    }
}
