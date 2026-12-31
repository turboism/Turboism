package dev.turboism.plugin.acp.ui.theme;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;

/** Reads the same semantic defaults published by the host's appearance/theme service. */
public final class AcpChatTheme {
    private static final double CODE_BACKGROUND_TINT = 0.07;
    private static final Color INDIGO = new Color(0x6051CF);
    private static final Color LILAC = new Color(0xB3A7FF);
    private static final Color MIST = new Color(0xEFF0FA);
    private static final Color INK = new Color(0x23223B);
    private static final Color SECONDARY = new Color(0x686983);
    /** Project access palette shared with {@link ProjectAccessSwitch} and tool card borders. */
    private static final Color READ_MODE = new Color(0x16774C);

    private static final Color WRITE_MODE = new Color(0xB74B06);
    private static final double MESSAGE_TINT = 0.12;
    private static final double INPUT_TINT = 0.05;
    private static final double INPUT_OUTLINE_TINT = 0.20;

    private static boolean light() {
        return !TurboismThemeTokens.isDark(background());
    }

    /**
     * Returns the outer workspace canvas color.
     *
     * @return workspace background color
     */
    public static Color workspace() {
        return light() ? MIST : background();
    }

    /**
     * Returns the elevated paper container color.
     *
     * @return paper surface color
     */
    public static Color paper() {
        return light() ? Color.WHITE : surface();
    }

    /**
     * Returns the primary text ink color.
     *
     * @return primary ink color
     */
    public static Color ink() {
        return light() ? INK : foreground();
    }

    /**
     * Returns the secondary muted text ink color.
     *
     * @return secondary ink color
     */
    public static Color secondaryInk() {
        return light() ? SECONDARY : muted();
    }

    /**
     * Returns the primary accent highlight color.
     *
     * @return highlight color
     */
    public static Color highlight() {
        return light() ? INDIGO : LILAC;
    }

    /**
     * Returns the tinted composer card fill color.
     *
     * @return composer surface color
     */
    public static Color composerSurface() {
        return TurboismThemeTokens.blend(highlight(), paper(), INPUT_TINT);
    }

    /**
     * Returns the active session pill fill color.
     *
     * @return selected session color
     */
    public static Color selectedSession() {
        return INDIGO;
    }

    /**
     * Returns the tinted user message bubble fill color.
     *
     * @return message bubble surface color
     */
    public static Color messageSurface() {
        return TurboismThemeTokens.blend(highlight(), paper(), MESSAGE_TINT);
    }

    /**
     * Returns the subtle fill for tool call cards.
     *
     * @return tool card surface color
     */
    public static Color toolCardSurface() {
        return light() ? new Color(0xFCFBFE) : TurboismThemeTokens.blend(foreground(), surface(), 0.04);
    }

    /**
     * Returns the card outline color for tool call rows.
     *
     * @return tool card border color
     */
    public static Color toolCardBorder() {
        return light() ? new Color(0xECE8F7) : TurboismThemeTokens.blend(foreground(), surface(), 0.16);
    }

    /**
     * Returns the tool name color on a tool call card.
     *
     * @return tool card title color
     */
    public static Color toolCardName() {
        return light() ? new Color(0x4D4766) : foreground();
    }

    /**
     * Returns the tool description color on a tool call card.
     *
     * @return tool card detail color
     */
    public static Color toolCardDetail() {
        return light() ? new Color(0x8C86A0) : muted();
    }

    /**
     * Returns a pale card outline tinted by the project access mode color.
     *
     * @param write {@code true} for write access tint, {@code false} for read access tint
     * @return tinted access border color
     */
    public static Color accessBorder(final boolean write) {
        return TurboismThemeTokens.blend(write ? WRITE_MODE : READ_MODE, paper(), 0.38);
    }

    /**
     * Returns the green project access color for read-only tools and switch state.
     *
     * @return read access color
     */
    public static Color accessRead() {
        return READ_MODE;
    }

    /**
     * Returns the orange project access color for write tools and switch state.
     *
     * @return write access color
     */
    public static Color accessWrite() {
        return WRITE_MODE;
    }

    /**
     * Returns the default composer input outline color.
     *
     * @return input outline color
     */
    public static Color inputOutline() {
        return TurboismThemeTokens.blend(highlight(), paper(), INPUT_OUTLINE_TINT);
    }

    private AcpChatTheme() {}

    /**
     * Returns the host theme base background color.
     *
     * @return background color
     */
    public static Color background() {
        return TurboismThemeTokens.resolveColor("CubismCommon.background", "Panel.background", Color.WHITE);
    }

    /**
     * Returns the host theme elevated surface color.
     *
     * @return surface color
     */
    public static Color surface() {
        return TurboismThemeTokens.resolveColor("CubismCommon.surface", "Table.background", background());
    }

    /**
     * Derives a subtle code fill from background toward foreground so light themes avoid stark white boxes.
     *
     * @return inline and block code background color
     */
    public static Color codeBackground() {
        return TurboismThemeTokens.blend(foreground(), background(), CODE_BACKGROUND_TINT);
    }

    /**
     * Returns the text input background color.
     *
     * @return input background color
     */
    public static Color inputBackground() {
        return TurboismThemeTokens.resolveColor("CubismCommon.inputBackground", "TextArea.background", surface());
    }

    /**
     * Returns the host theme primary foreground color.
     *
     * @return foreground color
     */
    public static Color foreground() {
        return TurboismThemeTokens.resolveColor("CubismCommon.foreground", "Label.foreground", Color.BLACK);
    }

    /**
     * Returns the host theme muted foreground color.
     *
     * @return muted foreground color
     */
    public static Color muted() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.mutedForeground", "Label.disabledForeground", foreground());
    }

    /**
     * Returns the host theme accent color.
     *
     * @return accent color
     */
    public static Color accent() {
        return TurboismThemeTokens.resolveColor("CubismCommon.blue", "Component.accentColor", foreground());
    }

    /**
     * Returns the host theme separator and control border color.
     *
     * @return border color
     */
    public static Color border() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.border",
                "Component.borderColor",
                TurboismThemeTokens.resolveColor("Separator.foreground", "Panel.foreground", muted()));
    }

    /**
     * Returns the host theme list selection background color.
     *
     * @return selection background color
     */
    public static Color selectionBackground() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.selectionBackground", "List.selectionBackground", surface());
    }

    /**
     * Returns the host theme list selection foreground color.
     *
     * @return selection foreground color
     */
    public static Color selectionForeground() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.selectionForeground", "List.selectionForeground", foreground());
    }

    /**
     * Returns the semantic success status color.
     *
     * @return success color
     */
    public static Color success() {
        return TurboismThemeTokens.resolveColor("CubismCommon.green", "Actions.Green", new Color(0x59A869));
    }

    /**
     * Returns the semantic error status color.
     *
     * @return error color
     */
    public static Color error() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.red",
                "Component.error.focusedBorderColor",
                TurboismThemeTokens.resolveColor("Actions.Red", "nb.errorForeground", new Color(0xDB5860)));
    }

    /**
     * Returns the semantic warning status color.
     *
     * @return warning color
     */
    public static Color warning() {
        return TurboismThemeTokens.resolveColor("Component.warning.focusedBorderColor", "Actions.Yellow", accent());
    }
}
