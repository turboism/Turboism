package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Reverses all keyforms (including BlendShape morph target keys and extended interpolation state)
 * along one or more target parameters across the entire active model without opening a dialog.
 *
 * @param parameterId non-blank primary target parameter identifier (always equals the first entry of {@code parameterIds})
 * @param parameterIds non-empty, deduplicated list of target parameter identifiers to reverse atomically
 */
@CubismEditor
public record EditorEditReverseAllKeysRequest(String parameterId, List<String> parameterIds)
        implements EditorParameterizedRequest {

    /**
     * Validates and normalizes target parameter identifiers.
     *
     * @param parameterId optional primary target parameter identifier (merged first when non-blank; defaults to the first entry of {@code parameterIds})
     * @param parameterIds target parameter identifiers to reverse atomically (merged and deduplicated in order)
     */
    public EditorEditReverseAllKeysRequest {
        if (parameterId == null && parameterIds == null) {
            throw new NullPointerException("parameterId");
        }
        final LinkedHashSet<String> deduplicated = new LinkedHashSet<>();
        if (parameterId != null) {
            final String trimmedPrimary = parameterId.trim();
            if (!trimmedPrimary.isEmpty()) {
                deduplicated.add(trimmedPrimary);
            } else if (parameterIds == null || parameterIds.isEmpty()) {
                throw new IllegalArgumentException("parameterId must not be blank");
            }
        }
        if (parameterIds != null) {
            for (String entry : parameterIds) {
                Objects.requireNonNull(entry, "parameterIds entry");
                final String trimmed = entry.trim();
                if (trimmed.isEmpty()) {
                    throw new IllegalArgumentException("parameterIds must not contain blank entries");
                }
                deduplicated.add(trimmed);
            }
        }
        if (deduplicated.isEmpty()) {
            throw new IllegalArgumentException("parameterIds must not be empty");
        }
        parameterIds = List.copyOf(deduplicated);
        parameterId = parameterIds.get(0);
    }

    /**
     * Creates a backward-compatible single-parameter reverse-all-keys request.
     *
     * @param parameterId non-blank target parameter identifier
     */
    public EditorEditReverseAllKeysRequest(final String parameterId) {
        this(Objects.requireNonNull(parameterId, "parameterId"), List.of());
    }

    /**
     * Creates a multi-parameter reverse-all-keys request.
     *
     * @param parameterIds non-empty list of target parameter identifiers
     */
    public EditorEditReverseAllKeysRequest(final List<String> parameterIds) {
        this(null, Objects.requireNonNull(parameterIds, "parameterIds"));
    }

    /**
     * @return the parameterized command this request drives: reverse all keys on one or more parameters
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS;
    }
}
