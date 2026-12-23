package dev.turboism.ui;

import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.UiThemeTokens;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.util.Objects;

/**
 * Derives toolkit-neutral {@link UiThemeTokens} directly from {@link TurboismThemeTokens}.
 */
final class RuntimeThemeTokens {

    private static final UiThemeTokens LIGHT = build(UiHostColorMode.LIGHT);
    private static final UiThemeTokens DARK = build(UiHostColorMode.DARK);

    private RuntimeThemeTokens() {}

    static UiThemeTokens forMode(final UiHostColorMode mode) {
        Objects.requireNonNull(mode, "mode");
        return mode == UiHostColorMode.DARK ? DARK : LIGHT;
    }

    private static UiThemeTokens build(final UiHostColorMode mode) {
        return new UiThemeTokens(
                mode,
                TurboismThemeTokens.toHex(TurboismThemeTokens.surfaceBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.surfaceSubtleBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.cardBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.cardSubtleBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.inputBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.borderColor(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.destructiveBorder(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.textPrimary(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.textMuted(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.linkForeground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.successForeground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.warningForeground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.errorForeground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.primaryActionBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.primaryActionForeground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.secondaryActionBackground(mode)),
                TurboismThemeTokens.toHex(TurboismThemeTokens.secondaryActionForeground(mode)),
                banner(TurboismThemeTokens.infoBanner(mode)),
                banner(TurboismThemeTokens.successBanner(mode)),
                banner(TurboismThemeTokens.warningBanner(mode)),
                banner(TurboismThemeTokens.errorBanner(mode)),
                highlight(TurboismThemeTokens.tableHighlight(mode)),
                TurboismThemeTokens.codeBlockBackgroundHex(mode),
                TurboismThemeTokens.tableBorderHex(mode),
                TurboismThemeTokens.blockquoteHex(mode),
                TurboismThemeTokens.linkHex(mode));
    }

    private static UiThemeTokens.BannerTokens banner(final TurboismThemeTokens.BannerColors colors) {
        return new UiThemeTokens.BannerTokens(
                TurboismThemeTokens.toHex(colors.background()),
                TurboismThemeTokens.toHex(colors.foreground()),
                TurboismThemeTokens.toHex(colors.border()));
    }

    private static UiThemeTokens.HighlightTokens highlight(final TurboismThemeTokens.HighlightColors colors) {
        return new UiThemeTokens.HighlightTokens(
                TurboismThemeTokens.toHex(colors.background()), TurboismThemeTokens.toHex(colors.foreground()));
    }
}
