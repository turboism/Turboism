package dev.turboism.plugin.acp.ui;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Resolves clean platform UI/CJK and monospace fonts for ACP transcript, composer, and code blocks. */
final class AcpFonts {

    private static final List<String> BODY_FONT_CANDIDATES = List.of(
            "Microsoft YaHei UI",
            "PingFang SC",
            "Noto Sans CJK SC",
            "Source Han Sans SC",
            "Microsoft YaHei",
            "Segoe UI",
            "Hiragino Sans GB",
            "Yu Gothic UI",
            "Meiryo UI");

    private static final List<String> CODE_FONT_CANDIDATES = List.of(
            "JetBrains Mono", "Cascadia Mono", "Cascadia Code", "SF Mono", "Consolas", "Menlo", "DejaVu Sans Mono");

    private static final char CJK_SAMPLE = '中';
    private static final String CACHED_BODY_FAMILY = resolveBodyFamily();
    private static final String CACHED_CODE_FAMILY = resolveCodeFamily();

    private AcpFonts() {}

    static Font messageFont(final Font fallback, final float size) {
        if (CACHED_BODY_FAMILY != null) {
            return new Font(CACHED_BODY_FAMILY, Font.PLAIN, Math.max(1, Math.round(size))).deriveFont(size);
        }
        return fallback.deriveFont(Font.PLAIN, size);
    }

    static String codeFontFamily() {
        return CACHED_CODE_FAMILY;
    }

    private static Set<String> installedFamilies() {
        try {
            final String[] names =
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT);
            final Set<String> installed = new LinkedHashSet<>(names.length * 2);
            for (String name : names) {
                if (name != null && !name.isBlank()) installed.add(name);
            }
            return installed;
        } catch (Throwable unavailable) {
            return Set.of();
        }
    }

    private static String resolveBodyFamily() {
        final Set<String> installed = installedFamilies();
        for (String candidate : BODY_FONT_CANDIDATES) {
            if (!installed.contains(candidate)) continue;
            final Font probe = new Font(candidate, Font.PLAIN, 14);
            if (probe.canDisplay(CJK_SAMPLE)) return candidate;
        }
        return null;
    }

    private static String resolveCodeFamily() {
        final Set<String> installed = installedFamilies();
        for (String candidate : CODE_FONT_CANDIDATES) {
            if (installed.contains(candidate)) return candidate;
        }
        return Font.MONOSPACED;
    }
}
