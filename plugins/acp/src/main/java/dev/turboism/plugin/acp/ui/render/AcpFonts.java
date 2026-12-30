package dev.turboism.plugin.acp.ui.render;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Registers bundled open-source fonts (Inter and JetBrains Mono, SIL OFL 1.1) and resolves CJK-safe
 * platform body and code fonts for ACP UI surfaces.
 */
public final class AcpFonts {

    private static final List<String> BUNDLED_FONT_RESOURCES =
            List.of("/fonts/JetBrainsMono-Regular.ttf", "/fonts/JetBrainsMono-Bold.ttf", "/fonts/Inter.ttf");

    private static final List<String> BODY_FONT_CANDIDATES = List.of(
            "Noto Sans CJK SC",
            "Source Han Sans SC",
            "LXGW WenKai",
            "HarmonyOS Sans SC",
            "MiSans",
            "Microsoft YaHei UI",
            "PingFang SC",
            "Microsoft YaHei",
            "Segoe UI",
            "Hiragino Sans GB",
            "Yu Gothic UI",
            "Meiryo UI");

    private static final List<String> CODE_FONT_CANDIDATES = List.of(
            "JetBrains Mono", "Cascadia Mono", "Cascadia Code", "SF Mono", "Consolas", "Menlo", "DejaVu Sans Mono");

    private static final char CJK_SAMPLE = '中';
    private static final int PROBE_SIZE = 14;
    private static final String CACHED_BODY_FAMILY;
    private static final String CACHED_CODE_FAMILY;
    private static final Font CACHED_CODE_PROBE;

    static {
        registerBundledFonts();
        final Set<String> installed = installedFamilies();
        CACHED_BODY_FAMILY = resolveBodyFamily(installed);
        CACHED_CODE_FAMILY = resolveCodeFamily(installed);
        CACHED_CODE_PROBE = new Font(CACHED_CODE_FAMILY, Font.PLAIN, PROBE_SIZE);
    }

    private AcpFonts() {}

    /**
     * Resolves a CJK-safe body font sized for ACP transcript prose.
     *
     * @param fallback the fallback font when no preferred CJK family is installed
     * @param size the target point size
     * @return the resolved body font
     */
    public static Font messageFont(final Font fallback, final float size) {
        if (CACHED_BODY_FAMILY != null) {
            return new Font(CACHED_BODY_FAMILY, Font.PLAIN, Math.max(1, Math.round(size))).deriveFont(size);
        }
        return fallback.deriveFont(Font.PLAIN, size);
    }

    /**
     * Returns the preferred monospace code font family.
     *
     * @return the resolved monospace font family name
     */
    public static String codeFontFamily() {
        return CACHED_CODE_FAMILY;
    }

    /**
     * Returns the monospace code font family when it can render every glyph in {@code text},
     * falling back to the CJK-capable body font when non-Latin glyphs appear inside code spans.
     *
     * @param text the inline code text to render
     * @return the resolved font family name
     */
    public static String codeFontFamilyFor(final String text) {
        if (text == null || text.isEmpty() || CACHED_CODE_PROBE.canDisplayUpTo(text) == -1) {
            return CACHED_CODE_FAMILY;
        }
        return CACHED_BODY_FAMILY != null ? CACHED_BODY_FAMILY : Font.SANS_SERIF;
    }

    private static void registerBundledFonts() {
        final GraphicsEnvironment environment;
        try {
            environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable unavailable) {
            return;
        }
        for (String resourcePath : BUNDLED_FONT_RESOURCES) {
            try (InputStream stream = AcpFonts.class.getResourceAsStream(resourcePath)) {
                if (stream == null) continue;
                final Font font = Font.createFont(Font.TRUETYPE_FONT, stream);
                environment.registerFont(font);
            } catch (IOException | FontFormatException | RuntimeException ignored) {
                // Bundled font registration is fail-soft so headless or restricted hosts keep working.
            }
        }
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
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable unavailable) {
            return Set.of();
        }
    }

    private static String resolveBodyFamily(final Set<String> installed) {
        for (String candidate : BODY_FONT_CANDIDATES) {
            if (!installed.contains(candidate)) continue;
            final Font probe = new Font(candidate, Font.PLAIN, PROBE_SIZE);
            if (probe.canDisplay(CJK_SAMPLE)) return candidate;
        }
        return null;
    }

    private static String resolveCodeFamily(final Set<String> installed) {
        for (String candidate : CODE_FONT_CANDIDATES) {
            if (installed.contains(candidate)) return candidate;
        }
        return Font.MONOSPACED;
    }
}
