package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Configures lip-sync effect options on a model track in the active animation scene without
 * opening a dialog.
 *
 * @param modelTrackName non-blank target Live2D model track name
 * @param invert whether to invert lip-sync output values
 * @param relative whether to apply lip-sync values relatively
 * @param parameterIds optional list of Live2D parameter IDs to bind to the lip-sync effect (empty leaves existing bindings unchanged)
 */
@CubismEditor
public record EditorLipSyncRequest(String modelTrackName, boolean invert, boolean relative, List<String> parameterIds)
        implements EditorParameterizedRequest {

    /**
     * Validates that the model track name is non-blank and normalizes optional parameter IDs.
     *
     * @param modelTrackName non-blank target Live2D model track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     * @param parameterIds optional list of Live2D parameter IDs to bind (empty or null leaves existing bindings unchanged)
     */
    public EditorLipSyncRequest {
        Objects.requireNonNull(modelTrackName, "modelTrackName");
        modelTrackName = modelTrackName.trim();
        if (modelTrackName.isEmpty()) {
            throw new IllegalArgumentException("modelTrackName must not be blank");
        }
        if (parameterIds == null || parameterIds.isEmpty()) {
            parameterIds = List.of();
        } else {
            final List<String> normalized = new ArrayList<>(parameterIds.size());
            for (String parameterId : parameterIds) {
                Objects.requireNonNull(parameterId, "parameterIds entry");
                final String trimmed = parameterId.trim();
                if (trimmed.isEmpty()) {
                    throw new IllegalArgumentException("parameterIds must not contain blank entries");
                }
                normalized.add(trimmed);
            }
            parameterIds = List.copyOf(normalized);
        }
    }

    /**
     * Creates a lip-sync request without changing existing parameter bindings.
     *
     * @param modelTrackName non-blank target Live2D model track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     */
    public EditorLipSyncRequest(final String modelTrackName, final boolean invert, final boolean relative) {
        this(modelTrackName, invert, relative, List.of());
    }

    /**
     * @return the parameterized command this request drives: lip-sync settings
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.LIPSYNC;
    }
}
