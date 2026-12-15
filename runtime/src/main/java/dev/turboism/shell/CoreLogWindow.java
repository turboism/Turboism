package dev.turboism.shell;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/** Built-in core viewer for the Runtime-owned Turboism log. */
final class CoreLogWindow implements AutoCloseable {

    private static final Pattern LEVEL =
            Pattern.compile("^\\S+ \\[(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)] \\[", Pattern.MULTILINE);
    private static final Pattern LOG_HEADER =
            Pattern.compile("^(\\S+)( )(\\[(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)])( )(\\[[^\\]]+])(.*)$");

    private static final int DIALOG_WIDTH = 900;
    private static final int DIALOG_HEIGHT = 600;
    private static final int LAYOUT_GAP = 8;
    private static final int TOOLBAR_GAP = 6;
    private static final int KEYWORD_COLUMNS = 22;
    private static final int MONO_FONT_SIZE = 12;
    private static final int REFRESH_INTERVAL_MS = 1_000;
    private static final int BOTTOM_SCROLL_TOLERANCE_PX = 8;
    private static final int LEVEL_COUNT = 6;
    private static final int DARK_LUMA_THRESHOLD = 128;

    private static final int TRACE_LIGHT_RGB = 0x5F6368;
    private static final int TRACE_DARK_RGB = 0xA0A7B4;
    private static final int DEBUG_LIGHT_RGB = 0x0057B8;
    private static final int DEBUG_DARK_RGB = 0x6CB6FF;
    private static final int INFO_BADGE_LIGHT_RGB = 0x1A7F37;
    private static final int INFO_BADGE_DARK_RGB = 0x3FB950;
    private static final int WARN_LIGHT_RGB = 0x8A5A00;
    private static final int WARN_DARK_RGB = 0xFFD166;
    private static final int ERROR_LIGHT_RGB = 0xB00020;
    private static final int ERROR_DARK_RGB = 0xFF6B6B;
    private static final int TIMESTAMP_LIGHT_RGB = 0x6E7781;
    private static final int TIMESTAMP_DARK_RGB = 0x8B949E;
    private static final int SOURCE_LIGHT_RGB = 0x0969DA;
    private static final int SOURCE_DARK_RGB = 0x79C0FF;

    private static final String[] LEVEL_OPTIONS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"};

    private final PluginLocalization i18n;
    private final RuntimeLogReader logs;
    private JDialog dialog;
    private JTextPane output;
    private JScrollPane scrollPane;
    private JTextField keyword;
    private JComboBox<String> minimumLevel;
    private String lastRenderedText;
    private volatile Timer refreshTimer;

    CoreLogWindow(final PluginLocalization i18n, final RuntimeLogReader logs) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.logs = Objects.requireNonNull(logs, "logs");
    }

    void show() {
        CoreDialogs.onEdt(() -> {
            if (dialog == null) dialog = createDialog();
            refresh(true);
            refreshTimer.start();
            CoreDialogs.show(dialog);
        });
    }

    @Override
    public void close() {
        // Stop the one-second refresh on the caller thread first: javax.swing.Timer#stop is
        // thread-safe, and teardown can run while the host event queue is wedged, exiting, or
        // absent. Leaving the stop inside the posted task would keep the timer scheduled for
        // the rest of the host session whenever that task never runs.
        final Timer scheduled = refreshTimer;
        if (scheduled != null) scheduled.stop();
        CoreDialogs.onEdt(() -> {
            if (refreshTimer != null) refreshTimer.stop();
            if (dialog != null) dialog.dispose();
            dialog = null;
            output = null;
            scrollPane = null;
            keyword = null;
            minimumLevel = null;
            lastRenderedText = null;
            refreshTimer = null;
        });
    }

    /** Test seam: reports whether the one-second refresh timer is still scheduled. */
    boolean refreshTimerRunning() {
        final Timer timer = refreshTimer;
        return timer != null && timer.isRunning();
    }

    private JDialog createDialog() {
        final JDialog value = CoreDialogs.create(i18n.text("window.logs.title"), DIALOG_WIDTH, DIALOG_HEIGHT);
        value.setLayout(new BorderLayout(LAYOUT_GAP, LAYOUT_GAP));

        keyword = new JTextField(KEYWORD_COLUMNS);
        minimumLevel = new JComboBox<>(LEVEL_OPTIONS);
        minimumLevel.setSelectedItem("TRACE");
        output = new JTextPane();
        output.setEditable(false);
        output.setFont(new Font(Font.MONOSPACED, Font.PLAIN, MONO_FONT_SIZE));
        if (output.getCaret() instanceof DefaultCaret caret) {
            caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        }
        scrollPane = new JScrollPane(output);

        final JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, TOOLBAR_GAP, TOOLBAR_GAP));
        filters.add(new JLabel(i18n.text("logs.filter")));
        filters.add(keyword);
        filters.add(new JLabel(i18n.text("logs.minimum-level")));
        filters.add(minimumLevel);

        final JButton openDirectory = new JButton(i18n.text("logs.open-directory"));
        openDirectory.addActionListener(ignored -> openDirectory());
        final JButton copy = new JButton(i18n.text("logs.copy"));
        copy.addActionListener(ignored -> copy());
        final JButton refresh = new JButton(i18n.text("common.refresh"));
        refresh.addActionListener(ignored -> refresh(false));
        final JButton close = new JButton(i18n.text("common.close"));
        close.addActionListener(ignored -> hide());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, TOOLBAR_GAP, TOOLBAR_GAP));
        buttons.add(openDirectory);
        buttons.add(copy);
        buttons.add(refresh);
        buttons.add(close);

        keyword.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                refresh(false);
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                refresh(false);
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                refresh(false);
            }
        });
        minimumLevel.addActionListener(ignored -> refresh(false));
        refreshTimer = new Timer(REFRESH_INTERVAL_MS, ignored -> refresh(false));
        value.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                refreshTimer.stop();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                refreshTimer.stop();
            }
        });

        value.add(filters, BorderLayout.NORTH);
        value.add(scrollPane, BorderLayout.CENTER);
        value.add(buttons, BorderLayout.SOUTH);
        return value;
    }

    private void refresh(final boolean scrollToBottom) {
        if (output == null) return;
        final String filtered = filter(
                logs.snapshot().lines(), keyword.getText(), Objects.toString(minimumLevel.getSelectedItem(), "INFO"));
        if (!scrollToBottom && filtered.equals(lastRenderedText)) return;
        final boolean followBottom = scrollToBottom || lastRenderedText == null || isAtBottom(scrollPane);
        final Point savedPosition =
                scrollPane != null ? scrollPane.getViewport().getViewPosition() : null;
        render(output, filtered);
        lastRenderedText = filtered;
        if (scrollPane == null) return;
        SwingUtilities.invokeLater(() -> {
            if (output == null || scrollPane == null) return;
            if (followBottom) {
                final JScrollBar bar = scrollPane.getVerticalScrollBar();
                if (bar != null) bar.setValue(bar.getMaximum());
            } else if (savedPosition != null) {
                final int maxY = Math.max(
                        0, output.getHeight() - scrollPane.getViewport().getHeight());
                scrollPane.getViewport().setViewPosition(new Point(savedPosition.x, Math.min(savedPosition.y, maxY)));
            }
        });
    }

    /** Reports whether the vertical scrollbar is already at the bottom edge. */
    static boolean isAtBottom(final JScrollPane pane) {
        if (pane == null) return true;
        final JScrollBar bar = pane.getVerticalScrollBar();
        if (bar == null) return true;
        return bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - BOTTOM_SCROLL_TOLERANCE_PX;
    }

    private void hide() {
        refreshTimer.stop();
        dialog.setVisible(false);
    }

    private void openDirectory() {
        CoreDialogs.openDirectory(
                dialog,
                i18n.text("common.turboism"),
                logs.snapshot().directory().orElse(null),
                i18n.text("logs.open-failed"));
    }

    private void copy() {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(output.getText()), null);
    }

    static void render(final JTextPane target, final String content) {
        final JTextPane output = Objects.requireNonNull(target, "target");
        final String text = Objects.requireNonNull(content, "content");
        final StyledDocument document = output.getStyledDocument();
        final LogPalette palette = LogPalette.forPane(output);
        try {
            document.remove(0, document.getLength());
            if (text.isEmpty()) return;
            final String[] lines = text.split("\n", -1);
            int level = severity("INFO");
            for (int index = 0; index < lines.length; index++) {
                final String line = lines[index];
                final Matcher header = LOG_HEADER.matcher(line);
                if (header.matches()) {
                    level = severity(header.group(4));
                    document.insertString(document.getLength(), header.group(1), palette.timestamp);
                    document.insertString(document.getLength(), header.group(2), palette.body[level]);
                    document.insertString(document.getLength(), header.group(3), palette.badge[level]);
                    document.insertString(document.getLength(), header.group(5), palette.body[level]);
                    document.insertString(document.getLength(), header.group(6), palette.source);
                    document.insertString(document.getLength(), header.group(7), palette.body[level]);
                } else {
                    document.insertString(document.getLength(), line, palette.body[level]);
                }
                if (index + 1 < lines.length) {
                    document.insertString(document.getLength(), "\n", palette.body[level]);
                }
            }
        } catch (BadLocationException unreachable) {
            throw new IllegalStateException("Failed to render log document", unreachable);
        }
    }

    private static Color levelColor(final int level, final boolean dark, final Color foreground) {
        return switch (level) {
            case 0 -> new Color(dark ? TRACE_DARK_RGB : TRACE_LIGHT_RGB);
            case 1 -> new Color(dark ? DEBUG_DARK_RGB : DEBUG_LIGHT_RGB);
            case 3 -> new Color(dark ? WARN_DARK_RGB : WARN_LIGHT_RGB);
            case 4, 5 -> new Color(dark ? ERROR_DARK_RGB : ERROR_LIGHT_RGB);
            default -> foreground;
        };
    }

    private static Color badgeColor(final int level, final boolean dark, final Color foreground) {
        if (level == 2) {
            return new Color(dark ? INFO_BADGE_DARK_RGB : INFO_BADGE_LIGHT_RGB);
        }
        return levelColor(level, dark, foreground);
    }

    private static boolean isDark(final Color color) {
        if (color == null) return false;
        return (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1_000 < DARK_LUMA_THRESHOLD;
    }

    private static final class LogPalette {
        final SimpleAttributeSet timestamp;
        final SimpleAttributeSet source;
        final SimpleAttributeSet[] badge;
        final SimpleAttributeSet[] body;

        private LogPalette(
                final SimpleAttributeSet timestamp,
                final SimpleAttributeSet source,
                final SimpleAttributeSet[] badge,
                final SimpleAttributeSet[] body) {
            this.timestamp = timestamp;
            this.source = source;
            this.badge = badge;
            this.body = body;
        }

        static LogPalette forPane(final JTextPane output) {
            final boolean dark = isDark(output.getBackground());
            final Color foreground =
                    Objects.requireNonNullElse(output.getForeground(), dark ? Color.WHITE : Color.BLACK);
            final SimpleAttributeSet timestampStyle = new SimpleAttributeSet();
            StyleConstants.setForeground(timestampStyle, new Color(dark ? TIMESTAMP_DARK_RGB : TIMESTAMP_LIGHT_RGB));
            final SimpleAttributeSet sourceStyle = new SimpleAttributeSet();
            StyleConstants.setForeground(sourceStyle, new Color(dark ? SOURCE_DARK_RGB : SOURCE_LIGHT_RGB));
            final SimpleAttributeSet[] badgeStyles = new SimpleAttributeSet[LEVEL_COUNT];
            final SimpleAttributeSet[] bodyStyles = new SimpleAttributeSet[LEVEL_COUNT];
            for (int level = 0; level < LEVEL_COUNT; level++) {
                badgeStyles[level] = new SimpleAttributeSet();
                StyleConstants.setForeground(badgeStyles[level], badgeColor(level, dark, foreground));
                StyleConstants.setBold(badgeStyles[level], true);
                bodyStyles[level] = new SimpleAttributeSet();
                StyleConstants.setForeground(bodyStyles[level], levelColor(level, dark, foreground));
            }
            return new LogPalette(timestampStyle, sourceStyle, badgeStyles, bodyStyles);
        }
    }

    static String filter(final List<String> lines, final String keyword, final String minimumLevel) {
        final String query = Objects.toString(keyword, "").trim().toLowerCase(Locale.ROOT);
        final int minimum = severity(minimumLevel);
        final List<String> matches = new ArrayList<>();
        final List<String> entry = new ArrayList<>();
        int entryLevel = severity("INFO");
        for (String line : Objects.requireNonNull(lines, "lines")) {
            final Matcher matcher = LEVEL.matcher(line);
            if (matcher.find()) {
                appendIfMatching(matches, entry, entryLevel, minimum, query);
                entry.clear();
                entryLevel = severity(matcher.group(1));
            }
            entry.add(line);
        }
        appendIfMatching(matches, entry, entryLevel, minimum, query);
        return String.join("\n", matches);
    }

    private static void appendIfMatching(
            final List<String> matches,
            final List<String> entry,
            final int level,
            final int minimum,
            final String query) {
        if (entry.isEmpty() || level < minimum) return;
        if (!query.isEmpty()
                && entry.stream()
                        .noneMatch(line -> line.toLowerCase(Locale.ROOT).contains(query))) return;
        matches.addAll(entry);
    }

    private static int severity(final String level) {
        return switch (Objects.toString(level, "INFO")) {
            case "TRACE" -> 0;
            case "DEBUG" -> 1;
            case "WARN" -> 3;
            case "ERROR" -> 4;
            case "FATAL" -> 5;
            default -> 2;
        };
    }
}
