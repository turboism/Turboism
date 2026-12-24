package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Updates the modeling paste-blend settings without opening the paste-blend setting dialog.
 *
 * @param overwriteKeyform whether paste-blend overwrites existing keyform values
 * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
 */
@CubismEditor
public record EditorPasteBlendSettingRequest(boolean overwriteKeyform, float blendWeight)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated paste-blend setting request.
     *
     * @param overwriteKeyform whether paste-blend overwrites existing keyform values
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     */
    public EditorPasteBlendSettingRequest {
        if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
            throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG;
    }
}
