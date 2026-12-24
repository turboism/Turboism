package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Typed parameters for {@link EditorParameterizedCommand#PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG}
 * on Cubism 5.2.00+: configures the five Parameter Controller canvas display toggles backed by
 * {@code AppSetting.INSTANCE.getTool().getParamCtrlSetting()} and triggers a canvas repaint.
 *
 * @param showMarkerName whether controller marker names are displayed on canvas
 * @param showMarkerTargetLink whether links between a controller and its tracked target are displayed
 * @param showMoveArea whether controller move areas are displayed
 * @param showWhenPlayScene whether controller markers remain visible while playing the scene
 * @param showWhenHideTrack whether controller markers remain visible when the track is hidden
 */
@CubismEditor(from = "5.2.00")
public record EditorParamControllerDisplaySettingsRequest(
        boolean showMarkerName,
        boolean showMarkerTargetLink,
        boolean showMoveArea,
        boolean showWhenPlayScene,
        boolean showWhenHideTrack)
        implements EditorParameterizedRequest {

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG;
    }
}
