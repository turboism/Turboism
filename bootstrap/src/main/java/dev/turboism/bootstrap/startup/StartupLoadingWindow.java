package dev.turboism.bootstrap.startup;

import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Canvas;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.EnumMap;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/**
 * Non-modal startup feedback shared by every agent launch path. Uses only AWT:
 * initializing Swing's look and feel here would race Cubism's FlatLaf startup.
 * Closing this window dismisses feedback, never the editor or its bootstrap.
 *
 * <p>Every frame is composed into a compatible back buffer and blitted in one
 * operation, and the heavyweight canvas skips AWT's asynchronous background
 * erase. Painting directly would let the background erase land before the
 * redraw, which reads as a flicker on each frame.
 */
public final class StartupLoadingWindow implements AutoCloseable {

    /** Startup lifecycle stages reflected by the loading window progress bar and status label. */
    public enum Phase {
        /** Waiting for Cubism Editor to initialize. */
        WAITING(0.18f, "startup.status.waiting", "Starting Cubism…"),
        /** Initializing Turboism runtime services. */
        INITIALIZING(0.46f, "startup.status.initializing", "Initializing Turboism…"),
        /** Loading installed Turboism plugins. */
        PLUGINS(0.74f, "startup.status.plugins", "Loading plugins…"),
        /** Preparing the Turboism UI surface. */
        INTERFACE(0.95f, "startup.status.interface", "Preparing the interface…"),
        /** Terminal failure state when bootstrap or runtime initialization fails. */
        FAILED(1.0f, "startup.status.failed", "Turboism failed to load. Check the startup log."),
        /** Terminal state when waiting for the Cubism host timed out. */
        TIMED_OUT(1.0f, "startup.status.timed-out", "Startup wait timed out. Check the startup log.");

        final float progress;
        /** Catalog key whose value this phase shows, resolved from {@link StartupStatusText#BUNDLE}. */
        final String key;
        /** English baseline shown when the catalog is absent, unreadable or missing the key. */
        final String baseline;

        Phase(final float progress, final String key, final String baseline) {
            this.progress = progress;
            this.key = key;
            this.baseline = baseline;
        }
    }

    enum ChannelStyle {
        STABLE(
                "STABLE",
                new Color(0xF1F7FE),
                new Color(122, 186, 248, 52),
                new Color(122, 174, 232, 108),
                new Color(0x2D72D2),
                new Color(0x70C0FA),
                new Color(0xD8EEFF),
                new Color(0x2A6BC4)),
        BETA(
                "BETA",
                new Color(0xF4F3FE),
                new Color(142, 148, 248, 58),
                new Color(138, 142, 234, 118),
                new Color(0x5A62DC),
                new Color(0x958CF8),
                new Color(0xE6E2FF),
                new Color(0x525AD4)),
        NIGHTLY(
                "NIGHTLY",
                new Color(0xF2F6FE),
                new Color(118, 166, 244, 54),
                new Color(124, 160, 228, 112),
                new Color(0x3D6AD6),
                new Color(0x7DA8F8),
                new Color(0xDCEBFF),
                new Color(0x3860C2)),
        LOCAL(
                "LOCAL",
                new Color(0xFEF2F2),
                new Color(232, 92, 102, 56),
                new Color(220, 96, 108, 114),
                new Color(0xC6202E),
                new Color(0xF0606A),
                new Color(0xFFDCE0),
                new Color(0xC41E2A)),
        DEV(
                "DEV",
                new Color(0xF2F7FD),
                new Color(130, 178, 238, 48),
                new Color(134, 172, 222, 104),
                new Color(0x3C78C8),
                new Color(0x7EB8F0),
                new Color(0xDDF0FF),
                new Color(0x3B70B8));

        final String label;
        final Color cardTint;
        final Color mistColor;
        final Color borderColor;
        final Color barStart;
        final Color barEnd;
        final Color barSheen;
        final Color channelForeground;

        ChannelStyle(
                final String label,
                final Color cardTint,
                final Color mistColor,
                final Color borderColor,
                final Color barStart,
                final Color barEnd,
                final Color barSheen,
                final Color channelForeground) {
            this.label = label;
            this.cardTint = cardTint;
            this.mistColor = mistColor;
            this.borderColor = borderColor;
            this.barStart = barStart;
            this.barEnd = barEnd;
            this.barSheen = barSheen;
            this.channelForeground = channelForeground;
        }

        private static final String CHANNEL_BETA_TOKEN = "beta";
        private static final String CHANNEL_NIGHTLY_TOKEN = "nightly";
        private static final String CHANNEL_LOCAL_TOKEN = "local";
        private static final String CHANNEL_DEV_TOKEN = "dev";
        private static final String VERSION_BETA_MARKER = "-beta";
        private static final String VERSION_LOCAL_MARKER = ".local";
        private static final String VERSION_SNAPSHOT_MARKER = "snapshot";

        static ChannelStyle resolve(final String channel, final String version) {
            return resolve(channel, version, "");
        }

        /** Resolves startup badge styling, prioritizing local build provenance over release channel. */
        static ChannelStyle resolve(final String channel, final String version, final String buildKind) {
            final String normalizedKind =
                    buildKind == null ? "" : buildKind.trim().toLowerCase(Locale.ROOT);
            final String normalizedChannel =
                    channel == null ? "" : channel.trim().toLowerCase(Locale.ROOT);
            final String normalizedVersion =
                    version == null ? "" : version.trim().toLowerCase(Locale.ROOT);
            if (CHANNEL_LOCAL_TOKEN.equals(normalizedKind)
                    || CHANNEL_LOCAL_TOKEN.equals(normalizedChannel)
                    || normalizedVersion.contains(VERSION_LOCAL_MARKER)
                    || normalizedVersion.contains(VERSION_SNAPSHOT_MARKER)) {
                return LOCAL;
            }
            if (CHANNEL_BETA_TOKEN.equals(normalizedChannel) || normalizedVersion.contains(VERSION_BETA_MARKER)) {
                return BETA;
            }
            if (CHANNEL_NIGHTLY_TOKEN.equals(normalizedChannel) || normalizedVersion.contains(CHANNEL_NIGHTLY_TOKEN)) {
                return NIGHTLY;
            }
            if (CHANNEL_DEV_TOKEN.equals(normalizedChannel)) {
                return DEV;
            }
            return STABLE;
        }
    }

    private record BuildIdentity(String version, ChannelStyle channel) {
        private static final String VERSION_RESOURCE_PATH = "/META-INF/turboism/framework-version.properties";
        private static final String VERSION_PROP = "version";
        private static final String CHANNEL_PROP = "channel";
        private static final String BUILD_KIND_PROP = "buildKind";
        private static final String MANIFEST_PATH = "META-INF/MANIFEST.MF";
        private static final String VERSION_ATTR = "Turboism-Version";
        private static final String CHANNEL_ATTR = "Turboism-Channel";

        static BuildIdentity detect() {
            final BuildIdentity fromProperties = detectFromProperties();
            if (fromProperties != null) {
                return fromProperties;
            }
            String version = "";
            String channel = "";
            try {
                final ClassLoader loader = StartupLoadingWindow.class.getClassLoader();
                final Enumeration<URL> manifests = loader != null
                        ? loader.getResources(MANIFEST_PATH)
                        : ClassLoader.getSystemResources(MANIFEST_PATH);
                while (manifests.hasMoreElements()) {
                    try (InputStream stream = manifests.nextElement().openStream()) {
                        final Attributes attrs = new Manifest(stream).getMainAttributes();
                        final String foundVersion = attrs.getValue(VERSION_ATTR);
                        if (foundVersion != null && !foundVersion.isBlank()) {
                            version = foundVersion.trim();
                            final String foundChannel = attrs.getValue(CHANNEL_ATTR);
                            channel = foundChannel != null ? foundChannel.trim() : "";
                            break;
                        }
                    } catch (IOException ignored) {
                        // Skip unreadable manifests on the classpath.
                    }
                }
            } catch (IOException ignored) {
                // Missing manifest metadata falls back to clean default styling.
            }
            return from(version, channel);
        }

        private static BuildIdentity detectFromProperties() {
            try (InputStream stream = StartupLoadingWindow.class.getResourceAsStream(VERSION_RESOURCE_PATH)) {
                if (stream == null) {
                    return null;
                }
                final Properties properties = new Properties();
                properties.load(stream);
                final String foundVersion =
                        properties.getProperty(VERSION_PROP, "").trim();
                if (foundVersion.isEmpty()) {
                    return null;
                }
                final String foundChannel =
                        properties.getProperty(CHANNEL_PROP, "").trim();
                final String foundKind =
                        properties.getProperty(BUILD_KIND_PROP, "").trim();
                return from(foundVersion, foundChannel, foundKind);
            } catch (IOException ignored) {
                return null;
            }
        }

        static BuildIdentity from(final String version, final String channel) {
            return from(version, channel, "");
        }

        static BuildIdentity from(final String version, final String channel, final String buildKind) {
            final String cleanVersion = version == null ? "" : version.trim();
            final String formatted =
                    cleanVersion.isEmpty() || cleanVersion.startsWith("v") ? cleanVersion : "v" + cleanVersion;
            return new BuildIdentity(formatted, ChannelStyle.resolve(channel, cleanVersion, buildKind));
        }
    }

    private static final String TITLE = "TURBOISM";
    private static final Color BACKGROUND = Color.WHITE;
    private static final Color TITLE_COLOR = new Color(0x16263B);
    private static final Color VERSION_COLOR = new Color(0x233E5C);
    private static final Color MOTTO_COLOR = new Color(0x2D4561);
    private static final Color STATUS_COLOR = new Color(0x69829E);
    private static final Color ERROR_COLOR = new Color(0xC2414B);

    private static final Font TITLE_FONT = new Font(Font.SERIF, Font.PLAIN, 18);
    private static final Font CHANNEL_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 10);
    private static final Font VERSION_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private static final Font MOTTO_FONT = new Font(Font.SERIF, Font.PLAIN, 14);
    private static final Font STATUS_FONT = new Font(Font.DIALOG, Font.PLAIN, 11);

    private static final int HORIZONTAL_PADDING = 28;
    private static final int TOP_PADDING = 26;
    private static final int HEADER_MOTTO_GAP = 10;
    private static final int MOTTO_STATUS_GAP = 8;
    private static final int STATUS_BAR_GAP = 12;
    private static final int BOTTOM_PADDING = 11;
    private static final int MIN_WINDOW_WIDTH = 424;
    private static final float CARD_ARC = 18f;
    private static final float TITLE_TRACKING = 2.8f;
    private static final float CHANNEL_TRACKING = 1.4f;
    private static final float CHANNEL_GAP = 11f;
    private static final int HEADER_RIGHT_GAP = 24;
    private static final float PROGRESS_BAR_HEIGHT = 2.2f;
    private static final float TIP_GLOW_RADIUS = 7f;
    private static final float MIST_RADIUS = 145f;
    private static final int MIST_RIGHT_INSET = 34;
    private static final int MIST_TOP_INSET = 18;
    private static final int TRACK_ALPHA = 38;
    private static final float MIN_PROGRESS_FRACTION = 0.02f;
    private static final String ELLIPSIS = "…";
    /**
     * Widest subtitle the motto may occupy. A catalog line above this budget is elided, so an
     * edited quote can never stretch the undecorated window across the screen.
     */
    private static final int MAX_SUBTITLE_WIDTH = 420;

    private static final String WINDOW_NAME = "turboism-startup-loading";
    private static final String DESKTOP_FONT_HINTS_PROPERTY = "awt.font.desktophints";
    private static final BuildIdentity DETECTED_IDENTITY = BuildIdentity.detect();

    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean systemFontFallbackScheduled = new AtomicBoolean();
    /** Chosen once per launch, so the motto never changes while the window runs. */
    private final String motto;

    private final BuildIdentity identity;
    /** Chosen once per launch, so the progress text never changes language while the window runs. */
    private final StartupStatusText statusText;

    private final Font mottoFont;
    private final BiFunction<Font, String, Font> fontLoader;
    private final Supplier<List<String>> installedFamiliesSupplier;

    private volatile Phase phase = Phase.WAITING;
    private volatile boolean terminal;
    private volatile List<String> systemFontFamilies;
    // Dialog, canvas, and back buffer are owned exclusively by the EDT.
    private final Map<Phase, StartupSubtitleFont.ResolvedText> phaseStatuses = new EnumMap<>(Phase.class);
    private Dialog window;
    private Canvas content;
    private BufferedImage backBuffer;
    private StartupSubtitleFont.ResolvedText mottoSubtitle;
    private StartupSubtitleFont.ResolvedText displayedStatus;
    private String displayedMessage;
    private int stableContentWidth;
    private int stableStatusHeight;
    private int stableStatusAscent;
    private int displayedStatusAscent;
    private boolean windowShaped;

    private StartupLoadingWindow() {
        this(StartupMottoCatalog.choose(ThreadLocalRandom.current()), DETECTED_IDENTITY);
    }

    private StartupLoadingWindow(final String motto, final BuildIdentity identity) {
        this(motto, identity, StartupStatusText.resolve());
    }

    private StartupLoadingWindow(final String motto, final BuildIdentity identity, final StartupStatusText statusText) {
        this(
                motto,
                identity,
                statusText,
                MOTTO_FONT,
                (base, family) -> new Font(family, base.getStyle(), base.getSize()),
                StartupSubtitleFont::installedFamilies);
    }

    private StartupLoadingWindow(
            final String motto,
            final BuildIdentity identity,
            final StartupStatusText statusText,
            final Font mottoFont,
            final BiFunction<Font, String, Font> fontLoader,
            final Supplier<List<String>> installedFamiliesSupplier) {
        this.motto = motto;
        this.identity = identity;
        this.statusText = statusText;
        this.mottoFont = Objects.requireNonNull(mottoFont, "mottoFont");
        this.fontLoader = Objects.requireNonNull(fontLoader, "fontLoader");
        this.installedFamiliesSupplier = Objects.requireNonNull(installedFamiliesSupplier, "installedFamiliesSupplier");
    }

    /**
     * Opens the non-modal startup feedback window unless running in a headless environment.
     *
     * @return the opened startup loading window handle
     */
    public static StartupLoadingWindow open() {
        return open(new StartupLoadingWindow());
    }

    /** Test seam: fixes the motto so the window geometry is reproducible across runs. */
    static StartupLoadingWindow openWithMotto(final String motto) {
        return open(new StartupLoadingWindow(motto, DETECTED_IDENTITY));
    }

    /** Test seam: fixes motto, version, and channel so channel styling is reproducible under test. */
    static StartupLoadingWindow openWith(final String motto, final String version, final String channel) {
        return open(new StartupLoadingWindow(motto, BuildIdentity.from(version, channel)));
    }

    /** Test seam: fixes the locale so the progress text is reproducible on any machine locale. */
    static StartupLoadingWindow openWithLocale(final String motto, final Locale locale) {
        return open(new StartupLoadingWindow(motto, DETECTED_IDENTITY, StartupStatusText.forLocale(locale)));
    }

    /** Test seam: overrides motto font, font loading, and system family discovery to verify off-EDT fallback. */
    static StartupLoadingWindow openForFontFallbackTest(
            final String motto,
            final Locale locale,
            final Font mottoFont,
            final BiFunction<Font, String, Font> fontLoader,
            final Supplier<List<String>> installedFamiliesSupplier) {
        return open(new StartupLoadingWindow(
                motto,
                DETECTED_IDENTITY,
                StartupStatusText.forLocale(locale),
                mottoFont,
                fontLoader,
                installedFamiliesSupplier));
    }

    private static StartupLoadingWindow open(final StartupLoadingWindow loading) {
        try {
            if (GraphicsEnvironment.isHeadless()) {
                loading.closed.set(true);
                return loading;
            }
            loading.scheduleRender();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            loading.close();
        }
        return loading;
    }

    /**
     * Advances the displayed startup feedback phase unless a terminal phase has been reached or the window is closed.
     *
     * @param next next startup phase to display
     */
    public synchronized void phase(final Phase next) {
        if (terminal || closed.get()) return;
        phase = next;
        if (next == Phase.FAILED || next == Phase.TIMED_OUT) terminal = true;
        scheduleRender();
    }

    /** Test seam: returns the Y coordinate where the progress strip begins. */
    static int progressStripTop(final int windowHeight) {
        return windowHeight - BOTTOM_PADDING - (int) Math.ceil(TIP_GLOW_RADIUS);
    }

    private void scheduleRender() {
        if (closed.get()) return;
        try {
            EventQueue.invokeLater(() -> {
                try {
                    if (closed.get()) return;
                    if (window == null) showWindow();
                    applyMessage();
                    content.repaint();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    close();
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
        }
    }

    private void showWindow() {
        window = new Dialog((Frame) null, "Turboism", false);
        window.setUndecorated(true);
        window.setName(WINDOW_NAME);
        window.setBackground(BACKGROUND);
        window.setResizable(false);
        window.setAutoRequestFocus(false);
        window.setFocusableWindowState(false);
        // Keep feedback visible when Cubism opens its main window, without
        // activating it or taking keyboard focus away from the editor.
        if (window.isAlwaysOnTopSupported()) window.setAlwaysOnTop(true);
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                close();
            }
        });
        content = new Canvas() {
            @Override
            public void update(final Graphics graphics) {
                // Skip the asynchronous background erase that blinks a heavyweight
                // canvas on every frame; paint() blits one fully rendered buffer.
                paint(graphics);
            }

            @Override
            public void paint(final Graphics graphics) {
                paintContent((Graphics2D) graphics);
            }
        };
        content.setBackground(BACKGROUND);
        mottoSubtitle = fitSubtitle(motto);
        boolean needsSystemFallback = mottoSubtitle.hasMissingGlyphs();
        for (final Phase candidate : Phase.values()) {
            final StartupSubtitleFont.ResolvedText resolved = resolveOnEdt(STATUS_FONT, message(candidate));
            phaseStatuses.put(candidate, resolved);
            if (resolved.hasMissingGlyphs()) {
                needsSystemFallback = true;
            }
        }
        cacheStableMetrics();
        displayedStatus = phaseStatuses.get(phase);
        displayedStatusAscent = Math.max(stableStatusAscent, measureAscent(displayedStatus, STATUS_FONT));
        displayedMessage = message();
        window.getAccessibleContext().setAccessibleDescription(displayedMessage);
        final Dimension size = contentSize(displayedStatus);
        content.setPreferredSize(size);
        window.add(content);
        window.pack();
        window.setLocationRelativeTo(null);
        final GraphicsConfiguration configuration = content.getGraphicsConfiguration();
        windowShaped = configuration != null
                && configuration
                        .getDevice()
                        .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT);
        applyRoundedShape(window.getWidth(), window.getHeight());
        window.setVisible(true);
        if (needsSystemFallback) {
            scheduleSystemFontFallback();
        }
    }

    private StartupSubtitleFont.ResolvedText resolveOnEdt(final Font baseFont, final String text) {
        final List<String> cachedFamilies = systemFontFamilies;
        return StartupSubtitleFont.resolve(
                baseFont,
                text,
                family -> fontLoader.apply(baseFont, family),
                cachedFamilies != null ? () -> cachedFamilies : List::of);
    }

    private StartupSubtitleFont.ResolvedText resolveWithFamilies(
            final Font baseFont, final String text, final List<String> families) {
        return StartupSubtitleFont.resolve(
                baseFont, text, family -> fontLoader.apply(baseFont, family), () -> families);
    }

    private void scheduleSystemFontFallback() {
        if (closed.get() || !systemFontFallbackScheduled.compareAndSet(false, true)) {
            return;
        }
        final Thread fallbackThread = new Thread(
                () -> {
                    try {
                        if (closed.get()) {
                            return;
                        }
                        final List<String> scanned = installedFamiliesSupplier.get();
                        final List<String> families = scanned == null ? List.of() : List.copyOf(scanned);
                        if (closed.get()) {
                            return;
                        }
                        systemFontFamilies = families;
                        final StartupSubtitleFont.ResolvedText resolvedFullMotto =
                                resolveWithFamilies(mottoFont, motto, families);
                        final Map<Phase, StartupSubtitleFont.ResolvedText> resolvedPhases = new EnumMap<>(Phase.class);
                        for (final Phase candidate : Phase.values()) {
                            resolvedPhases.put(
                                    candidate, resolveWithFamilies(STATUS_FONT, message(candidate), families));
                        }
                        if (closed.get()) {
                            return;
                        }
                        EventQueue.invokeLater(() -> applySystemFontFallback(resolvedFullMotto, resolvedPhases));
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                    }
                },
                "turboism-startup-font-fallback");
        fallbackThread.setDaemon(true);
        fallbackThread.start();
    }

    private void applySystemFontFallback(
            final StartupSubtitleFont.ResolvedText resolvedFullMotto,
            final Map<Phase, StartupSubtitleFont.ResolvedText> resolvedPhases) {
        if (closed.get() || window == null || content == null) {
            return;
        }
        try {
            mottoSubtitle = fitSubtitle(motto, resolvedFullMotto);
            phaseStatuses.putAll(resolvedPhases);
            cacheStableMetrics();
            displayedStatus = phaseStatuses.get(phase);
            displayedStatusAscent = Math.max(stableStatusAscent, measureAscent(displayedStatus, STATUS_FONT));
            final Dimension size = contentSize(displayedStatus);
            if (!size.equals(content.getPreferredSize())) {
                content.setPreferredSize(size);
                window.pack();
                applyRoundedShape(window.getWidth(), window.getHeight());
                window.setLocationRelativeTo(null);
            }
            content.repaint();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void applyRoundedShape(final int width, final int height) {
        if (!windowShaped || window == null) return;
        try {
            window.setShape(new RoundRectangle2D.Float(0f, 0f, width, height, CARD_ARC, CARD_ARC));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            windowShaped = false;
        }
    }

    private void applyMessage() {
        final String message = message();
        if (!message.equals(displayedMessage)) {
            displayedMessage = message;
            window.getAccessibleContext().setAccessibleDescription(message);
        }
        final StartupSubtitleFont.ResolvedText status = phaseStatuses.get(phase);
        if (status.text().equals(displayedStatus.text())) return;
        displayedStatus = status;
        displayedStatusAscent = Math.max(stableStatusAscent, measureAscent(status, STATUS_FONT));
        final Dimension size = contentSize(status);
        if (size.equals(content.getPreferredSize())) return;
        content.setPreferredSize(size);
        window.pack();
        applyRoundedShape(window.getWidth(), window.getHeight());
        // A wider terminal message must not leave the window off center.
        window.setLocationRelativeTo(null);
    }

    private Dimension contentSize(final StartupSubtitleFont.ResolvedText status) {
        final FontMetrics title = content.getFontMetrics(TITLE_FONT);
        final int innerWidth = Math.max(stableContentWidth, measureWidth(status, STATUS_FONT));
        final int width = HORIZONTAL_PADDING * 2 + innerWidth;
        final int mottoHeight =
                Math.max(content.getFontMetrics(MOTTO_FONT).getHeight(), measureHeight(mottoSubtitle, MOTTO_FONT));
        final int statusHeight = Math.max(stableStatusHeight, measureHeight(status, STATUS_FONT));
        final int height = TOP_PADDING
                + title.getHeight()
                + HEADER_MOTTO_GAP
                + mottoHeight
                + MOTTO_STATUS_GAP
                + statusHeight
                + STATUS_BAR_GAP
                + (int) Math.ceil(PROGRESS_BAR_HEIGHT)
                + BOTTOM_PADDING;
        return new Dimension(width, height);
    }

    /**
     * Caches the widest and tallest non-terminal metrics so phase transitions never resize
     * the window or shift the baseline.
     */
    private void cacheStableMetrics() {
        final FontMetrics baseStatus = content.getFontMetrics(STATUS_FONT);
        final int headerWidth = (int) Math.ceil(spacedWidth(content.getFontMetrics(TITLE_FONT), TITLE, TITLE_TRACKING)
                + CHANNEL_GAP
                + spacedWidth(content.getFontMetrics(CHANNEL_FONT), identity.channel().label, CHANNEL_TRACKING)
                + (identity.version().isEmpty()
                        ? 0
                        : HEADER_RIGHT_GAP
                                + content.getFontMetrics(VERSION_FONT).stringWidth(identity.version())));
        int width = Math.max(MIN_WINDOW_WIDTH - HORIZONTAL_PADDING * 2, headerWidth);
        width = Math.max(width, Math.min(measureWidth(mottoSubtitle, MOTTO_FONT), MAX_SUBTITLE_WIDTH));
        int height = baseStatus.getHeight();
        int ascent = baseStatus.getAscent();
        for (final Phase candidate : Phase.values()) {
            if (candidate == Phase.FAILED || candidate == Phase.TIMED_OUT) continue;
            final StartupSubtitleFont.ResolvedText resolved = phaseStatuses.get(candidate);
            width = Math.max(width, measureWidth(resolved, STATUS_FONT));
            height = Math.max(height, measureHeight(resolved, STATUS_FONT));
            ascent = Math.max(ascent, measureAscent(resolved, STATUS_FONT));
        }
        stableContentWidth = width;
        stableStatusHeight = height;
        stableStatusAscent = ascent;
    }

    /**
     * Elides only the motto when it exceeds {@link #MAX_SUBTITLE_WIDTH}; fixed phase messages keep
     * their full text so operators always see the current state.
     */
    private StartupSubtitleFont.ResolvedText fitSubtitle(final String text) {
        return fitSubtitle(text, resolveOnEdt(mottoFont, text));
    }

    private StartupSubtitleFont.ResolvedText fitSubtitle(
            final String text, final StartupSubtitleFont.ResolvedText full) {
        if (measureWidth(full, mottoFont) <= MAX_SUBTITLE_WIDTH) return full;
        final Font single = full.singleFont();
        final FontMetrics fastMetrics =
                single != null && single.canDisplay(ELLIPSIS.codePointAt(0)) ? content.getFontMetrics(single) : null;
        int end = text.length();
        while (end > 0) {
            final int previous = Character.offsetByCodePoints(text, end, -1);
            final String candidate = text.substring(0, previous) + ELLIPSIS;
            if (fastMetrics != null) {
                if (fastMetrics.stringWidth(candidate) <= MAX_SUBTITLE_WIDTH) {
                    return resolveOnEdt(mottoFont, candidate);
                }
            } else {
                final StartupSubtitleFont.ResolvedText resolved = resolveOnEdt(mottoFont, candidate);
                if (measureWidth(resolved, mottoFont) <= MAX_SUBTITLE_WIDTH) return resolved;
            }
            end = previous;
        }
        return resolveOnEdt(mottoFont, ELLIPSIS);
    }

    private int measureWidth(final StartupSubtitleFont.ResolvedText resolved, final Font base) {
        return resolved.width(content, base);
    }

    private int measureHeight(final StartupSubtitleFont.ResolvedText resolved, final Font base) {
        return resolved.height(content, base);
    }

    private int measureAscent(final StartupSubtitleFont.ResolvedText resolved, final Font base) {
        return resolved.ascent(content, base);
    }

    private void paintContent(final Graphics2D target) {
        final int width = Math.max(1, content.getWidth());
        final int height = Math.max(1, content.getHeight());
        final AffineTransform tx = target.getTransform();
        final double scaleX;
        final double scaleY;
        if (tx != null && tx.getScaleX() > 0.0 && tx.getScaleY() > 0.0) {
            scaleX = tx.getScaleX();
            scaleY = tx.getScaleY();
        } else {
            final GraphicsConfiguration configuration = content.getGraphicsConfiguration();
            final AffineTransform defaultTx = configuration != null ? configuration.getDefaultTransform() : null;
            if (defaultTx != null && defaultTx.getScaleX() > 0.0 && defaultTx.getScaleY() > 0.0) {
                scaleX = defaultTx.getScaleX();
                scaleY = defaultTx.getScaleY();
            } else {
                scaleX = 1.0;
                scaleY = 1.0;
            }
        }
        final int bufferWidth = Math.max(1, (int) Math.round(width * scaleX));
        final int bufferHeight = Math.max(1, (int) Math.round(height * scaleY));
        if (backBuffer == null || backBuffer.getWidth() != bufferWidth || backBuffer.getHeight() != bufferHeight) {
            backBuffer = createBackBuffer(bufferWidth, bufferHeight);
        }
        final Graphics2D graphics = backBuffer.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setColor(BACKGROUND);
            graphics.fillRect(0, 0, bufferWidth, bufferHeight);
            graphics.scale((double) bufferWidth / width, (double) bufferHeight / height);
            render(graphics, width, height);
        } finally {
            graphics.dispose();
        }
        target.drawImage(backBuffer, 0, 0, width, height, null);
        // Without an explicit flush the X11 pipeline batches frames and presents
        // them up to half a second late; a no-op where the platform already flushes.
        Toolkit.getDefaultToolkit().sync();
    }

    private BufferedImage createBackBuffer(final int width, final int height) {
        final GraphicsConfiguration configuration = content.getGraphicsConfiguration();
        if (configuration != null) {
            try {
                return configuration.createCompatibleImage(width, height);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        return new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    }

    private void render(final Graphics2D graphics, final int width, final int height) {
        final ChannelStyle style = identity.channel();
        graphics.setComposite(AlphaComposite.SrcOver);
        applyRenderingHints(graphics);

        // Porcelain white to subtle channel tint backdrop
        graphics.setPaint(new GradientPaint(0f, 0f, BACKGROUND, width, height, style.cardTint));
        graphics.fillRect(0, 0, width, height);

        // Soft top-right channel mist
        final Color mistTransparent =
                new Color(style.mistColor.getRed(), style.mistColor.getGreen(), style.mistColor.getBlue(), 0);
        graphics.setPaint(new RadialGradientPaint(
                new Point2D.Float(width - MIST_RIGHT_INSET, MIST_TOP_INSET),
                MIST_RADIUS,
                new float[] {0f, 1f},
                new Color[] {style.mistColor, mistTransparent}));
        graphics.fillRect(0, 0, width, height);

        // Header row: spaced TURBOISM + text-only channel label + crisp version number
        final FontMetrics titleMetrics = graphics.getFontMetrics(TITLE_FONT);
        final int headerBaseline = TOP_PADDING + titleMetrics.getAscent();
        final float titleEnd = drawSpacedString(
                graphics, TITLE, HORIZONTAL_PADDING, headerBaseline, TITLE_FONT, TITLE_COLOR, TITLE_TRACKING);
        drawSpacedString(
                graphics,
                style.label,
                titleEnd + CHANNEL_GAP,
                headerBaseline - 1,
                CHANNEL_FONT,
                style.channelForeground,
                CHANNEL_TRACKING);
        if (!identity.version().isEmpty()) {
            graphics.setFont(VERSION_FONT);
            graphics.setColor(VERSION_COLOR);
            final int versionWidth = graphics.getFontMetrics(VERSION_FONT).stringWidth(identity.version());
            graphics.drawString(identity.version(), width - HORIZONTAL_PADDING - versionWidth, headerBaseline - 1);
        }

        // Motto row
        final int mottoTop = TOP_PADDING + titleMetrics.getHeight() + HEADER_MOTTO_GAP;
        final int mottoAscent =
                Math.max(graphics.getFontMetrics(MOTTO_FONT).getAscent(), measureAscent(mottoSubtitle, MOTTO_FONT));
        final int mottoHeight =
                Math.max(graphics.getFontMetrics(MOTTO_FONT).getHeight(), measureHeight(mottoSubtitle, MOTTO_FONT));
        graphics.setColor(MOTTO_COLOR);
        mottoSubtitle.draw(graphics, HORIZONTAL_PADDING, mottoTop + mottoAscent);

        // Quiet status row
        final int statusTop = mottoTop + mottoHeight + MOTTO_STATUS_GAP;
        graphics.setColor(terminal ? ERROR_COLOR : STATUS_COLOR);
        displayedStatus.draw(graphics, HORIZONTAL_PADDING, statusTop + displayedStatusAscent);

        // Bottom silk progress thread
        final float barY = height - BOTTOM_PADDING - PROGRESS_BAR_HEIGHT;
        final int barWidth = Math.max(1, width - HORIZONTAL_PADDING * 2);
        drawSilkProgress(graphics, HORIZONTAL_PADDING, barY, barWidth, style);

        // Hairline card border matching the rounded window shape (or crisp rectangle fallback)
        graphics.setStroke(new BasicStroke(1f));
        graphics.setColor(style.borderColor);
        if (windowShaped) {
            graphics.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, CARD_ARC, CARD_ARC));
        } else {
            graphics.drawRect(0, 0, width - 1, height - 1);
        }
    }

    private void drawSilkProgress(
            final Graphics2D graphics, final float x, final float y, final int width, final ChannelStyle style) {
        final Color track =
                new Color(style.barStart.getRed(), style.barStart.getGreen(), style.barStart.getBlue(), TRACK_ALPHA);
        graphics.setColor(track);
        graphics.fill(
                new RoundRectangle2D.Float(x, y, width, PROGRESS_BAR_HEIGHT, PROGRESS_BAR_HEIGHT, PROGRESS_BAR_HEIGHT));

        final float fraction = Math.max(MIN_PROGRESS_FRACTION, Math.min(1f, phase.progress));
        final float fillWidth = Math.max(PROGRESS_BAR_HEIGHT * 2f, width * fraction);
        final RoundRectangle2D fill = new RoundRectangle2D.Float(
                x, y, fillWidth, PROGRESS_BAR_HEIGHT, PROGRESS_BAR_HEIGHT, PROGRESS_BAR_HEIGHT);
        if (terminal) {
            graphics.setColor(ERROR_COLOR);
            graphics.fill(fill);
            return;
        }
        graphics.setPaint(new GradientPaint(x, y, style.barStart, x + fillWidth, y, style.barEnd));
        graphics.fill(fill);

        final float tipX = x + fillWidth;
        final float tipY = y + PROGRESS_BAR_HEIGHT / 2f;
        final Color tipTransparent =
                new Color(style.barSheen.getRed(), style.barSheen.getGreen(), style.barSheen.getBlue(), 0);
        graphics.setPaint(new RadialGradientPaint(
                new Point2D.Float(tipX, tipY), TIP_GLOW_RADIUS, new float[] {0f, 1f}, new Color[] {
                    style.barSheen, tipTransparent
                }));
        graphics.fill(new Ellipse2D.Float(
                tipX - TIP_GLOW_RADIUS, tipY - TIP_GLOW_RADIUS, TIP_GLOW_RADIUS * 2f, TIP_GLOW_RADIUS * 2f));
    }

    private static void applyRenderingHints(final Graphics2D graphics) {
        boolean hasTextAntialiasingHint = false;
        try {
            final Object desktopHints = Toolkit.getDefaultToolkit().getDesktopProperty(DESKTOP_FONT_HINTS_PROPERTY);
            if (desktopHints instanceof Map<?, ?> hints) {
                graphics.addRenderingHints(hints);
                hasTextAntialiasingHint = hints.containsKey(RenderingHints.KEY_TEXT_ANTIALIASING);
            }
        } catch (RuntimeException ignored) {
            // Desktop font hints are optional; retain the default antialiasing fallback.
        }
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (!hasTextAntialiasingHint) {
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        }
        graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private static float drawSpacedString(
            final Graphics2D graphics,
            final String text,
            final float x,
            final float y,
            final Font font,
            final Color color,
            final float tracking) {
        graphics.setFont(font);
        graphics.setColor(color);
        final FontMetrics metrics = graphics.getFontMetrics();
        float cursor = x;
        for (int i = 0; i < text.length(); i++) {
            final String ch = text.substring(i, i + 1);
            graphics.drawString(ch, cursor, y);
            cursor += metrics.stringWidth(ch) + tracking;
        }
        return text.isEmpty() ? x : cursor - tracking;
    }

    private static float spacedWidth(final FontMetrics metrics, final String text, final float tracking) {
        float width = 0f;
        for (int i = 0; i < text.length(); i++) {
            width += metrics.stringWidth(text.substring(i, i + 1));
            if (i + 1 < text.length()) width += tracking;
        }
        return width;
    }

    private String message() {
        return message(phase);
    }

    private String message(final Phase current) {
        return statusText.text(current.key, current.baseline);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        EventQueue.invokeLater(() -> {
            if (window == null) return;
            try {
                window.dispose();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                // Optional feedback must never interrupt the editor bootstrap.
            }
        });
    }
}
