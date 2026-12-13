package dev.turboism.bootstrap;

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
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Non-modal startup feedback shared by every agent launch path. Uses only AWT:
 * initializing Swing's look and feel here would race Cubism's FlatLaf startup.
 * Closing this window dismisses feedback, never the editor or its bootstrap.
 *
 * <p>Every frame is composed into a compatible back buffer and blitted in one
 * operation, and the heavyweight canvas skips AWT's asynchronous background
 * erase. Painting the text and the antialiased spinner directly would let the
 * white erase land before the redraw, which reads as a flicker on each frame.
 */
final class StartupLoadingWindow implements AutoCloseable {

    enum Phase {
        WAITING,
        INITIALIZING,
        PLUGINS,
        INTERFACE,
        FAILED,
        TIMED_OUT
    }

    private static final String TITLE = "Turboism";
    private static final Color BACKGROUND = Color.WHITE;
    private static final Color TITLE_COLOR = new Color(35, 39, 47);
    private static final Color SUBTITLE_COLOR = new Color(105, 110, 119);
    private static final Color WARNING_COLOR = new Color(176, 95, 30);
    private static final Color SPINNER_TRACK = new Color(224, 228, 235);
    private static final Color SPINNER_ACCENT = new Color(65, 112, 210);
    private static final Font TITLE_FONT = new Font(Font.DIALOG, Font.BOLD, 19);
    private static final Font SUBTITLE_FONT = new Font(Font.DIALOG, Font.PLAIN, 14);
    private static final Font WARNING_FONT = new Font(Font.DIALOG, Font.BOLD, 24);
    private static final int PADDING = 18;
    private static final int SPINNER_SIZE = 22;
    private static final int TEXT_GAP = 14;
    private static final int LINE_GAP = 3;
    private static final int ARC_DEGREES = 100;
    private static final String ELLIPSIS = "…";
    /**
     * Widest subtitle the motto may occupy. A catalog line above this budget is elided, so an
     * edited quote can never stretch the undecorated window across the screen.
     */
    private static final int MAX_SUBTITLE_WIDTH = 420;
    /** ~60 fps: continuous motion for a 20k pixel blit, cheap enough for the shared EDT. */
    private static final long FRAME_INTERVAL_MILLIS = 16L;
    /** One spinner revolution; the angle is derived from the clock, so ticks never stutter. */
    private static final long SPIN_PERIOD_NANOS = TimeUnit.MILLISECONDS.toNanos(1100L);

    private static final long FADE_IN_NANOS = TimeUnit.MILLISECONDS.toNanos(140L);
    private static final long STARTUP_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(180L);
    private static final long TERMINAL_DISMISS_NANOS = TimeUnit.SECONDS.toNanos(30L);
    private static final long FULL_CIRCLE_DEGREES = 360L;
    private static final int TERMINAL_FRAME_KEY = -1;
    private static final int FRAME_KEY_DEGREE_SCALE = 100;
    private static final float FRAME_KEY_ALPHA_STEPS = 98f;
    private static final float MIN_FADE_ALPHA = 0.02f;
    private static final float FULL_ALPHA = 1f;
    private static final float SPINNER_STROKE_WIDTH = 3f;
    private static final int WARNING_X_OFFSET = 6;
    private static final String WARNING_GLYPH = "!";
    private static final String WINDOW_NAME = "turboism-startup-loading";
    private static final String CHINESE_LANGUAGE = "zh";
    private static final String DESKTOP_FONT_HINTS_PROPERTY = "awt.font.desktophints";

    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean repaintPending = new AtomicBoolean();
    /** Chosen once per launch, so the motto never changes while the spinner runs. */
    private final String motto;

    private final boolean chinese =
            Locale.getDefault(Locale.Category.DISPLAY).getLanguage().equals(CHINESE_LANGUAGE);
    private final long startedAt = System.nanoTime();
    private volatile Phase phase = Phase.WAITING;
    private volatile long terminalAt;
    private volatile long shownAt;
    private volatile int renderedKey = Integer.MIN_VALUE;
    private volatile int renderedAngle;
    // Dialog, canvas, back buffer and fade state are owned exclusively by the EDT.
    private final Map<Phase, StartupSubtitleFont.ResolvedText> phaseSubtitles = new EnumMap<>(Phase.class);
    private Dialog window;
    private Canvas content;
    private BufferedImage backBuffer;
    private StartupSubtitleFont.ResolvedText mottoSubtitle;
    private StartupSubtitleFont.ResolvedText displayedSubtitle;
    private String displayedMessage;
    private int stableSubtitleWidth;
    private int stableSubtitleHeight;
    private int stableSubtitleAscent;
    private int displayedSubtitleAscent;
    private float contentAlpha = MIN_FADE_ALPHA;
    private boolean windowOpacity;
    private boolean fadeSettled;
    private Timer timer;

    private StartupLoadingWindow() {
        this(StartupMottoCatalog.choose(ThreadLocalRandom.current()));
    }

    private StartupLoadingWindow(final String motto) {
        this.motto = motto;
    }

    static StartupLoadingWindow open() {
        return open(new StartupLoadingWindow());
    }

    /** Test seam: fixes the motto so the window geometry is reproducible across runs. */
    static StartupLoadingWindow openWithMotto(final String motto) {
        return open(new StartupLoadingWindow(motto));
    }

    private static StartupLoadingWindow open(final StartupLoadingWindow loading) {
        try {
            if (GraphicsEnvironment.isHeadless()) {
                loading.closed.set(true);
                return loading;
            }
            loading.timer = new Timer(WINDOW_NAME, true);
            loading.timer.scheduleAtFixedRate(
                    new TimerTask() {
                        @Override
                        public void run() {
                            loading.tick();
                        }
                    },
                    0L,
                    FRAME_INTERVAL_MILLIS);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            loading.close();
        }
        return loading;
    }

    synchronized void phase(final Phase next) {
        if (terminalAt != 0L || closed.get()) return;
        phase = next;
        if (next == Phase.FAILED || next == Phase.TIMED_OUT) terminalAt = System.nanoTime();
    }

    private void tick() {
        if (closed.get()) return;
        final long now = System.nanoTime();
        if (terminalAt == 0L && now - startedAt >= STARTUP_TIMEOUT_NANOS) {
            phase(Phase.TIMED_OUT);
        }
        // A failed bootstrap must not leave an AWT window keeping the JVM alive.
        if (terminalAt != 0L && now - terminalAt >= TERMINAL_DISMISS_NANOS) {
            close();
            return;
        }
        final int key = frameKey(now);
        if (key == renderedKey && window != null) return;
        if (!repaintPending.compareAndSet(false, true)) return;
        renderedKey = key;
        renderedAngle = terminalAt == 0L ? spinnerDegrees(now) : TERMINAL_FRAME_KEY;
        try {
            EventQueue.invokeLater(() -> {
                try {
                    if (closed.get()) return;
                    if (window == null) showWindow();
                    applyMessage();
                    presentFrame();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    close();
                } finally {
                    repaintPending.set(false);
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            repaintPending.set(false);
            close();
        }
    }

    /**
     * Repaint trigger for the next frame. The spinner angle alone would already
     * change on every tick; folding the fade progress in keeps the appearance
     * animation continuous for its whole duration.
     */
    private int frameKey(final long now) {
        if (terminalAt != 0L) return TERMINAL_FRAME_KEY;
        final int degrees = spinnerDegrees(now);
        final float alpha = fadeAlpha(now);
        return alpha >= FULL_ALPHA
                ? degrees * FRAME_KEY_DEGREE_SCALE
                : degrees * FRAME_KEY_DEGREE_SCALE + 1 + (int) (alpha * FRAME_KEY_ALPHA_STEPS);
    }

    private int spinnerDegrees(final long now) {
        return (int) ((now - startedAt) % SPIN_PERIOD_NANOS * FULL_CIRCLE_DEGREES / SPIN_PERIOD_NANOS);
    }

    /**
     * Fade-in progress for the first {@link #FADE_IN_NANOS} of the window life.
     * Terminal states are shown at full opacity so a failure is never dimmed.
     */
    private float fadeAlpha(final long now) {
        if (terminalAt != 0L) return FULL_ALPHA;
        if (shownAt == 0L) return MIN_FADE_ALPHA;
        final long elapsed = now - shownAt;
        if (elapsed >= FADE_IN_NANOS) return FULL_ALPHA;
        return Math.max(MIN_FADE_ALPHA, elapsed / (float) FADE_IN_NANOS);
    }

    private void showWindow() {
        window = new Dialog((Frame) null, TITLE, false);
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
        for (final Phase candidate : Phase.values()) {
            phaseSubtitles.put(candidate, StartupSubtitleFont.resolve(SUBTITLE_FONT, message(candidate)));
        }
        cacheStableSubtitleMetrics();
        displayedSubtitle = terminalAt == 0L ? mottoSubtitle : phaseSubtitles.get(phase);
        displayedSubtitleAscent = Math.max(stableSubtitleAscent, measureAscent(displayedSubtitle));
        displayedMessage = message();
        window.getAccessibleContext().setAccessibleDescription(displayedMessage);
        content.setPreferredSize(contentSize(displayedSubtitle));
        window.add(content);
        window.pack();
        window.setLocationRelativeTo(null);
        final GraphicsConfiguration configuration = content.getGraphicsConfiguration();
        windowOpacity = configuration != null
                && configuration
                        .getDevice()
                        .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT);
        final float initialAlpha = fadeAlpha(System.nanoTime());
        contentAlpha = windowOpacity ? FULL_ALPHA : initialAlpha;
        if (windowOpacity) applyWindowOpacity(initialAlpha);
        window.setVisible(true);
        shownAt = System.nanoTime();
    }

    private void applyMessage() {
        final String message = message();
        if (!message.equals(displayedMessage)) {
            displayedMessage = message;
            window.getAccessibleContext().setAccessibleDescription(message);
        }
        final StartupSubtitleFont.ResolvedText subtitle = terminalAt == 0L ? mottoSubtitle : phaseSubtitles.get(phase);
        if (subtitle.text().equals(displayedSubtitle.text())) return;
        displayedSubtitle = subtitle;
        displayedSubtitleAscent = Math.max(stableSubtitleAscent, measureAscent(subtitle));
        final Dimension size = contentSize(subtitle);
        if (size.equals(content.getPreferredSize())) return;
        content.setPreferredSize(size);
        window.pack();
        // A taller terminal message must not leave the window off center.
        window.setLocationRelativeTo(null);
    }

    private void presentFrame() {
        final float alpha = fadeAlpha(System.nanoTime());
        if (windowOpacity) {
            applyWindowOpacity(alpha);
        } else {
            contentAlpha = alpha;
        }
        content.repaint();
    }

    private void applyWindowOpacity(final float alpha) {
        if (fadeSettled) return;
        try {
            window.setOpacity(alpha >= FULL_ALPHA ? FULL_ALPHA : alpha);
            fadeSettled = alpha >= FULL_ALPHA;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // No compositing support after all: fall back to fading the content.
            windowOpacity = false;
            contentAlpha = alpha;
        }
    }

    private Dimension contentSize(final StartupSubtitleFont.ResolvedText subtitle) {
        final FontMetrics title = content.getFontMetrics(TITLE_FONT);
        final int textWidth = Math.max(Math.max(title.stringWidth(TITLE), stableSubtitleWidth), measureWidth(subtitle));
        final int textHeight = title.getHeight() + LINE_GAP + Math.max(stableSubtitleHeight, measureHeight(subtitle));
        return new Dimension(
                PADDING * 2 + SPINNER_SIZE + TEXT_GAP + textWidth, PADDING * 2 + Math.max(SPINNER_SIZE, textHeight));
    }

    /**
     * Caches the widest and tallest non-terminal subtitle metrics so phase transitions never resize
     * the window or shift the baseline.
     */
    private void cacheStableSubtitleMetrics() {
        final FontMetrics baseBody = content.getFontMetrics(SUBTITLE_FONT);
        int width = Math.min(measureWidth(mottoSubtitle), MAX_SUBTITLE_WIDTH);
        int height = Math.max(baseBody.getHeight(), measureHeight(mottoSubtitle));
        int ascent = Math.max(baseBody.getAscent(), measureAscent(mottoSubtitle));
        for (final Phase candidate : Phase.values()) {
            if (candidate == Phase.FAILED || candidate == Phase.TIMED_OUT) continue;
            final StartupSubtitleFont.ResolvedText resolved = phaseSubtitles.get(candidate);
            width = Math.max(width, measureWidth(resolved));
            height = Math.max(height, measureHeight(resolved));
            ascent = Math.max(ascent, measureAscent(resolved));
        }
        stableSubtitleWidth = width;
        stableSubtitleHeight = height;
        stableSubtitleAscent = ascent;
    }

    /**
     * Elides only the motto when it exceeds {@link #MAX_SUBTITLE_WIDTH}; fixed phase messages keep
     * their full text so operators always see the current state.
     */
    private StartupSubtitleFont.ResolvedText fitSubtitle(final String text) {
        final StartupSubtitleFont.ResolvedText full = StartupSubtitleFont.resolve(SUBTITLE_FONT, text);
        if (measureWidth(full) <= MAX_SUBTITLE_WIDTH) return full;
        final Font single = full.singleFont();
        final FontMetrics fastMetrics =
                single != null && single.canDisplay(ELLIPSIS.codePointAt(0)) ? content.getFontMetrics(single) : null;
        int end = text.length();
        while (end > 0) {
            final int previous = Character.offsetByCodePoints(text, end, -1);
            final String candidate = text.substring(0, previous) + ELLIPSIS;
            if (fastMetrics != null) {
                if (fastMetrics.stringWidth(candidate) <= MAX_SUBTITLE_WIDTH) {
                    return StartupSubtitleFont.resolve(SUBTITLE_FONT, candidate);
                }
            } else {
                final StartupSubtitleFont.ResolvedText resolved = StartupSubtitleFont.resolve(SUBTITLE_FONT, candidate);
                if (measureWidth(resolved) <= MAX_SUBTITLE_WIDTH) return resolved;
            }
            end = previous;
        }
        return StartupSubtitleFont.resolve(SUBTITLE_FONT, ELLIPSIS);
    }

    private int measureWidth(final StartupSubtitleFont.ResolvedText resolved) {
        return resolved.width(content, SUBTITLE_FONT);
    }

    private int measureHeight(final StartupSubtitleFont.ResolvedText resolved) {
        return resolved.height(content, SUBTITLE_FONT);
    }

    private int measureAscent(final StartupSubtitleFont.ResolvedText resolved) {
        return resolved.ascent(content, SUBTITLE_FONT);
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
        graphics.setComposite(AlphaComposite.Src);
        graphics.setColor(BACKGROUND);
        graphics.fillRect(0, 0, width, height);
        graphics.setComposite(
                contentAlpha >= FULL_ALPHA
                        ? AlphaComposite.SrcOver
                        : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, contentAlpha));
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
        final FontMetrics title = graphics.getFontMetrics(TITLE_FONT);
        final int x = PADDING + SPINNER_SIZE + TEXT_GAP;
        graphics.setColor(TITLE_COLOR);
        graphics.setFont(TITLE_FONT);
        graphics.drawString(TITLE, x, PADDING + title.getAscent());
        graphics.setColor(SUBTITLE_COLOR);
        displayedSubtitle.draw(graphics, x, PADDING + title.getHeight() + LINE_GAP + displayedSubtitleAscent);
        final int spinnerY = (height - SPINNER_SIZE) / 2;
        if (terminalAt != 0L) {
            graphics.setColor(WARNING_COLOR);
            graphics.setFont(WARNING_FONT);
            graphics.drawString(WARNING_GLYPH, PADDING + WARNING_X_OFFSET, spinnerY + SPINNER_SIZE);
        } else {
            graphics.setStroke(new BasicStroke(SPINNER_STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            graphics.setColor(SPINNER_TRACK);
            graphics.drawOval(PADDING, spinnerY, SPINNER_SIZE, SPINNER_SIZE);
            graphics.setColor(SPINNER_ACCENT);
            graphics.drawArc(PADDING, spinnerY, SPINNER_SIZE, SPINNER_SIZE, -renderedAngle, ARC_DEGREES);
        }
    }

    private String message() {
        return message(phase);
    }

    private String message(final Phase current) {
        return switch (current) {
            case WAITING -> chinese ? "正在启动 Cubism…" : "Starting Cubism…";
            case INITIALIZING -> chinese ? "正在初始化 Turboism…" : "Initializing Turboism…";
            case PLUGINS -> chinese ? "正在加载插件…" : "Loading plugins…";
            case INTERFACE -> chinese ? "正在准备界面…" : "Preparing the interface…";
            case FAILED -> chinese ? "Turboism 加载失败，请查看启动日志" : "Turboism failed to load. Check the startup log.";
            case TIMED_OUT -> chinese ? "启动等待超时，请查看启动日志" : "Startup wait timed out. Check the startup log.";
        };
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (timer != null) timer.cancel();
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
