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

    public static Color workspace() {
        return light() ? MIST : background();
    }

    public static Color paper() {
        return light() ? Color.WHITE : surface();
    }

    public static Color ink() {
        return light() ? INK : foreground();
    }

    public static Color secondaryInk() {
        return light() ? SECONDARY : muted();
    }

    public static Color highlight() {
        return light() ? INDIGO : LILAC;
    }

    public static Color composerSurface() {
        return TurboismThemeTokens.blend(highlight(), paper(), INPUT_TINT);
    }

    public static Color selectedSession() {
        return INDIGO;
    }

    public static Color messageSurface() {
        return TurboismThemeTokens.blend(highlight(), paper(), MESSAGE_TINT);
    }

    /** Subtle fill for tool call cards, matching the reference (#fcfbfe on light themes). */
    public static Color toolCardSurface() {
        return light() ? new Color(0xFCFBFE) : TurboismThemeTokens.blend(foreground(), surface(), 0.04);
    }

    /** Card outline, matching the reference (#ece8f7 on light themes). */
    public static Color toolCardBorder() {
        return light() ? new Color(0xECE8F7) : TurboismThemeTokens.blend(foreground(), surface(), 0.16);
    }

    /** Tool name color on a card, matching the reference (#4d4766 on light themes). */
    public static Color toolCardName() {
        return light() ? new Color(0x4D4766) : foreground();
    }

    /** Tool description color on a card, matching the reference (#8c86a0 on light themes). */
    public static Color toolCardDetail() {
        return light() ? new Color(0x8C86A0) : muted();
    }

    /** Pale card outline tinted by the project access color, matching the reference cards. */
    public static Color accessBorder(final boolean write) {
        return TurboismThemeTokens.blend(write ? WRITE_MODE : READ_MODE, paper(), 0.38);
    }

    /** Green project access color: read-only tools and the switch in Read mode. */
    public static Color accessRead() {
        return READ_MODE;
    }

    /** Orange project access color: write tools and the switch in Write mode. */
    public static Color accessWrite() {
        return WRITE_MODE;
    }

    public static Color inputOutline() {
        return TurboismThemeTokens.blend(highlight(), paper(), INPUT_OUTLINE_TINT);
    }

    private AcpChatTheme() {}

    public static Color background() {
        return TurboismThemeTokens.resolveColor("CubismCommon.background", "Panel.background", Color.WHITE);
    }

    public static Color surface() {
        return TurboismThemeTokens.resolveColor("CubismCommon.surface", "Table.background", background());
    }

    /** Derives a subtle code fill from background toward foreground so light themes avoid stark white boxes. */
    public static Color codeBackground() {
        return TurboismThemeTokens.blend(foreground(), background(), CODE_BACKGROUND_TINT);
    }

    public static Color inputBackground() {
        return TurboismThemeTokens.resolveColor("CubismCommon.inputBackground", "TextArea.background", surface());
    }

    public static Color foreground() {
        return TurboismThemeTokens.resolveColor("CubismCommon.foreground", "Label.foreground", Color.BLACK);
    }

    public static Color muted() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.mutedForeground", "Label.disabledForeground", foreground());
    }

    public static Color accent() {
        return TurboismThemeTokens.resolveColor("CubismCommon.blue", "Component.accentColor", foreground());
    }

    public static Color border() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.border",
                "Component.borderColor",
                TurboismThemeTokens.resolveColor("Separator.foreground", "Panel.foreground", muted()));
    }

    public static Color selectionBackground() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.selectionBackground", "List.selectionBackground", surface());
    }

    public static Color selectionForeground() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.selectionForeground", "List.selectionForeground", foreground());
    }

    public static Color success() {
        return TurboismThemeTokens.resolveColor("CubismCommon.green", "Actions.Green", new Color(0x59A869));
    }

    public static Color error() {
        return TurboismThemeTokens.resolveColor(
                "CubismCommon.red",
                "Component.error.focusedBorderColor",
                TurboismThemeTokens.resolveColor("Actions.Red", "nb.errorForeground", new Color(0xDB5860)));
    }

    public static Color warning() {
        return TurboismThemeTokens.resolveColor("Component.warning.focusedBorderColor", "Actions.Yellow", accent());
    }
}
