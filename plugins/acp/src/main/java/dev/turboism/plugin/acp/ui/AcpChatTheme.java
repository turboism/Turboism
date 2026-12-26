package dev.turboism.plugin.acp.ui;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import javax.swing.UIManager;

/** Reads the same semantic defaults published by the host's appearance/theme service. */
final class AcpChatTheme {
    private static final int CODE_BACKGROUND_TINT_PERCENT = 7;
    private static final int FULL_PERCENT = 100;
    private static final Color INDIGO = new Color(0x6051CF);
    private static final Color LILAC = new Color(0xB3A7FF);
    private static final Color MIST = new Color(0xEFF0FA);
    private static final Color INK = new Color(0x23223B);
    private static final Color SECONDARY = new Color(0x686983);
    /** Project access palette shared with {@link ProjectAccessSwitch} and tool card borders. */
    private static final Color READ_MODE = new Color(0x16774C);

    private static final Color WRITE_MODE = new Color(0xB74B06);
    private static final int MESSAGE_TINT = 12;
    private static final int INPUT_TINT = 5;
    private static final int INPUT_OUTLINE_TINT = 20;
    private static final int TOOL_CARD_TINT = 3;
    private static final int TOOL_CARD_BORDER_TINT = 14;

    private static boolean light() {
        return !isDark();
    }

    static boolean isDark() {
        return TurboismThemeTokens.isDark(background());
    }

    static Color workspace() {
        return light() ? MIST : background();
    }

    static Color paper() {
        return light() ? Color.WHITE : surface();
    }

    static Color ink() {
        return light() ? INK : foreground();
    }

    static Color secondaryInk() {
        return light() ? SECONDARY : muted();
    }

    static Color highlight() {
        return light() ? INDIGO : LILAC;
    }

    static Color composerSurface() {
        return blend(paper(), highlight(), INPUT_TINT, FULL_PERCENT);
    }

    static Color selectedSession() {
        return INDIGO;
    }

    static Color messageSurface() {
        return blend(paper(), highlight(), MESSAGE_TINT, FULL_PERCENT);
    }

    /** Subtle fill for tool call cards, matching the reference (#fcfbfe on light themes). */
    static Color toolCardSurface() {
        return light() ? new Color(0xFCFBFE) : blend(surface(), foreground(), 4, FULL_PERCENT);
    }

    /** Card outline, matching the reference (#ece8f7 on light themes). */
    static Color toolCardBorder() {
        return light() ? new Color(0xECE8F7) : blend(surface(), foreground(), 16, FULL_PERCENT);
    }

    /** Tool name color on a card, matching the reference (#4d4766 on light themes). */
    static Color toolCardName() {
        return light() ? new Color(0x4D4766) : foreground();
    }

    /** Tool description color on a card, matching the reference (#8c86a0 on light themes). */
    static Color toolCardDetail() {
        return light() ? new Color(0x8C86A0) : muted();
    }

    /** Pale card outline tinted by the project access color, matching the reference cards. */
    static Color accessBorder(final boolean write) {
        return blend(paper(), write ? WRITE_MODE : READ_MODE, 38, FULL_PERCENT);
    }

    /** Green project access color: read-only tools and the switch in Read mode. */
    static Color accessRead() {
        return READ_MODE;
    }

    /** Orange project access color: write tools and the switch in Write mode. */
    static Color accessWrite() {
        return WRITE_MODE;
    }

    static Color inputOutline() {
        return blend(paper(), highlight(), INPUT_OUTLINE_TINT, FULL_PERCENT);
    }

    private AcpChatTheme() {}

    static Color background() {
        return color("CubismCommon.background", "Panel.background", Color.WHITE);
    }

    static Color surface() {
        return color("CubismCommon.surface", "Table.background", background());
    }

    /** Derives a subtle code fill from background toward foreground so light themes avoid stark white boxes. */
    static Color codeBackground() {
        return blend(background(), foreground(), CODE_BACKGROUND_TINT_PERCENT, FULL_PERCENT);
    }

    static Color inputBackground() {
        return color("CubismCommon.inputBackground", "TextArea.background", surface());
    }

    static Color foreground() {
        return color("CubismCommon.foreground", "Label.foreground", Color.BLACK);
    }

    static Color muted() {
        return color("CubismCommon.mutedForeground", "Label.disabledForeground", foreground());
    }

    static Color accent() {
        return color("CubismCommon.blue", "Component.accentColor", foreground());
    }

    static Color border() {
        return color(
                "CubismCommon.border",
                "Component.borderColor",
                color("Separator.foreground", "Panel.foreground", muted()));
    }

    static Color selectionBackground() {
        return color("CubismCommon.selectionBackground", "List.selectionBackground", surface());
    }

    static Color selectionForeground() {
        return color("CubismCommon.selectionForeground", "List.selectionForeground", foreground());
    }

    static Color success() {
        return color("CubismCommon.green", "Actions.Green", new Color(0x59A869));
    }

    static Color error() {
        return color(
                "CubismCommon.red",
                "Component.error.focusedBorderColor",
                color("Actions.Red", "nb.errorForeground", new Color(0xDB5860)));
    }

    static Color warning() {
        return color("Component.warning.focusedBorderColor", "Actions.Yellow", accent());
    }

    private static Color color(final String semantic, final String fallback, final Color defaultValue) {
        final Color value = UIManager.getColor(semantic);
        if (value != null) return value;
        final Color nativeValue = UIManager.getColor(fallback);
        return nativeValue == null ? defaultValue : nativeValue;
    }

    private static Color blend(final Color base, final Color target, final int weight, final int scale) {
        final int keep = scale - weight;
        return new Color(
                (base.getRed() * keep + target.getRed() * weight) / scale,
                (base.getGreen() * keep + target.getGreen() * weight) / scale,
                (base.getBlue() * keep + target.getBlue() * weight) / scale);
    }
}
