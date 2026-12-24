package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Updates the Cubism Editor animation parameter bookmark settings without opening a dialog.
 *
 * @param windowPositionRecall whether bookmark window positions are recalled
 * @param defaultLockPin whether bookmark pins default to locked
 * @param labelCopyWithTrack whether bookmark labels copy with tracks
 * @param windowOpacity window opacity percentage in {@code [0, 100]}
 * @param labelOpacity label opacity percentage in {@code [0, 100]}
 * @param labelSizeEffect label size effect percentage in {@code [0, 200]}
 * @param hideParameterBookmarkLabel whether parameter bookmark labels are hidden
 */
@CubismEditor
public record EditorParameterBookmarkSettingRequest(
        boolean windowPositionRecall,
        boolean defaultLockPin,
        boolean labelCopyWithTrack,
        int windowOpacity,
        int labelOpacity,
        int labelSizeEffect,
        boolean hideParameterBookmarkLabel)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated parameter bookmark settings request.
     *
     * @param windowPositionRecall whether bookmark window positions are recalled
     * @param defaultLockPin whether bookmark pins default to locked
     * @param labelCopyWithTrack whether bookmark labels copy with tracks
     * @param windowOpacity window opacity percentage in {@code [0, 100]}
     * @param labelOpacity label opacity percentage in {@code [0, 100]}
     * @param labelSizeEffect label size effect percentage in {@code [0, 200]}
     * @param hideParameterBookmarkLabel whether parameter bookmark labels are hidden
     */
    public EditorParameterBookmarkSettingRequest {
        if (windowOpacity < 0 || windowOpacity > 100) {
            throw new IllegalArgumentException("windowOpacity must be in [0, 100]: " + windowOpacity);
        }
        if (labelOpacity < 0 || labelOpacity > 100) {
            throw new IllegalArgumentException("labelOpacity must be in [0, 100]: " + labelOpacity);
        }
        if (labelSizeEffect < 0 || labelSizeEffect > 200) {
            throw new IllegalArgumentException("labelSizeEffect must be in [0, 200]: " + labelSizeEffect);
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING;
    }
}
