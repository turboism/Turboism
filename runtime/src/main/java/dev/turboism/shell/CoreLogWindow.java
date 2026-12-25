package dev.turboism.shell;

import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.SubscribableRuntimeLogReader;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.HeadlessException;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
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
import javax.swing.filechooser.FileNameExtensionFilter;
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
    private static final int COPY_FEEDBACK_DURATION_MS = 3_000;
    private static final int BOTTOM_SCROLL_TOLERANCE_PX = 8;
    private static final int LEVEL_COUNT = 6;
    private static final DateTimeFormatter EXPORT_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private static final String[] LEVEL_OPTIONS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"};

    record FilterResult(String text, int matchingEntries, int totalEntries) {}

    private final PluginLocalization i18n;
    private final RuntimeLogReader logs;
    private final ShellDiagnostics diagnostics;
    private final Consumer<String> clipboardWriter;
    private final Supplier<Optional<Path>> exportDestinationChooser;
    private final ExecutorService exportExecutor;
    private final boolean ownsExportExecutor;
    private JDialog dialog;
    private JTextPane output;
    private JScrollPane scrollPane;
    private TableEmptyState logEmptyState;
    private JTextField keyword;
    private JComboBox<String> minimumLevel;
    private JLabel matchCountLabel;
    private JButton copyButton;
    private JButton exportDiagnosticsButton;
    private JLabel copyStatusLabel;
    private String lastRenderedText;
    private int lastTotalEntries = -1;
    private final AtomicBoolean liveRefreshActive = new AtomicBoolean();
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final AtomicBoolean exportInFlight = new AtomicBoolean();
    private volatile Registration logSubscription;
    private volatile Timer copyFeedbackTimer;

    CoreLogWindow(final PluginLocalization i18n, final RuntimeLogReader logs) {
        this(i18n, logs, ShellDiagnostics.unavailable());
    }

    CoreLogWindow(final PluginLocalization i18n, final RuntimeLogReader logs, final ShellDiagnostics diagnostics) {
        this(
                i18n,
                logs,
                diagnostics,
                text -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null),
                null,
                null);
    }

    CoreLogWindow(final PluginLocalization i18n, final RuntimeLogReader logs, final Consumer<String> clipboardWriter) {
        this(i18n, logs, ShellDiagnostics.unavailable(), clipboardWriter, null, null);
    }

    CoreLogWindow(
            final PluginLocalization i18n,
            final RuntimeLogReader logs,
            final ShellDiagnostics diagnostics,
            final Consumer<String> clipboardWriter,
            final Supplier<Optional<Path>> exportDestinationChooser,
            final ExecutorService exportExecutor) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.logs = Objects.requireNonNull(logs, "logs");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.clipboardWriter = Objects.requireNonNull(clipboardWriter, "clipboardWriter");
        this.exportDestinationChooser =
                exportDestinationChooser != null ? exportDestinationChooser : this::chooseExportDestination;
        if (exportExecutor != null) {
            this.exportExecutor = exportExecutor;
            this.ownsExportExecutor = false;
        } else {
            this.exportExecutor =
                    RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-diagnostics-export"));
            this.ownsExportExecutor = true;
        }
    }

    void show() {
        CoreDialogs.onEdt(() -> {
            if (dialog == null) dialog = createDialog();
            refresh(true);
            startLiveRefresh();
            CoreDialogs.show(dialog);
        });
    }

    @Override
    public void close() {
        // Stop live refresh on the caller thread first: teardown can run while the host event
        // queue is wedged, exiting, or absent, so unsubscribing synchronously guarantees no
        // further log updates are queued even if the disposal task never runs.
        stopLiveRefresh();
        if (ownsExportExecutor) {
            exportExecutor.shutdownNow();
        }
        final Timer scheduledCopyFeedback = copyFeedbackTimer;
        if (scheduledCopyFeedback != null) scheduledCopyFeedback.stop();
        CoreDialogs.onEdt(() -> {
            stopLiveRefresh();
            if (copyFeedbackTimer != null) copyFeedbackTimer.stop();
            if (dialog != null) dialog.dispose();
            dialog = null;
            output = null;
            scrollPane = null;
            logEmptyState = null;
            keyword = null;
            minimumLevel = null;
            matchCountLabel = null;
            copyButton = null;
            exportDiagnosticsButton = null;
            copyStatusLabel = null;
            lastRenderedText = null;
            lastTotalEntries = -1;
            copyFeedbackTimer = null;
        });
    }

    /** Test seam: reports whether the event-driven live log refresh subscription is active. */
    boolean refreshTimerRunning() {
        return liveRefreshActive.get();
    }

    /** Test seam: reports whether the copy-feedback clear timer is still scheduled. */
    boolean copyFeedbackTimerRunning() {
        final Timer timer = copyFeedbackTimer;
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
        logEmptyState = new TableEmptyState(scrollPane);

        final JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, TOOLBAR_GAP, TOOLBAR_GAP));
        filters.add(new JLabel(i18n.text("logs.filter")));
        filters.add(keyword);
        filters.add(new JLabel(i18n.text("logs.minimum-level")));
        filters.add(minimumLevel);

        matchCountLabel = new JLabel(" ");
        matchCountLabel.setBorder(BorderFactory.createEmptyBorder(0, TOOLBAR_GAP, 0, LAYOUT_GAP));
        final JPanel topBar = new JPanel(new BorderLayout(LAYOUT_GAP, 0));
        topBar.add(filters, BorderLayout.WEST);
        topBar.add(matchCountLabel, BorderLayout.EAST);

        final JButton openDirectory = new JButton(i18n.text("logs.open-directory"));
        openDirectory.addActionListener(ignored -> openDirectory());
        final JButton copy = new JButton(i18n.text("logs.copy"));
        copyButton = copy;
        copy.setEnabled(false);
        copy.addActionListener(ignored -> copy());
        final JButton exportDiagnostics = new JButton(i18n.text("logs.export-diagnostics"));
        exportDiagnosticsButton = exportDiagnostics;
        exportDiagnostics.setToolTipText(i18n.text("logs.export-diagnostics.tooltip"));
        exportDiagnostics.addActionListener(ignored -> exportDiagnostics());
        final JButton refresh = new JButton(i18n.text("common.refresh"));
        refresh.addActionListener(ignored -> refresh(false));
        final JButton close = new JButton(i18n.text("common.close"));
        close.addActionListener(ignored -> hide());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, TOOLBAR_GAP, TOOLBAR_GAP));
        buttons.add(openDirectory);
        buttons.add(copy);
        buttons.add(exportDiagnostics);
        buttons.add(refresh);
        buttons.add(close);

        copyStatusLabel = new JLabel(" ");
        copyStatusLabel.setBorder(BorderFactory.createEmptyBorder(0, LAYOUT_GAP, 0, TOOLBAR_GAP));
        final JPanel footer = new JPanel(new BorderLayout(LAYOUT_GAP, 0));
        footer.add(copyStatusLabel, BorderLayout.WEST);
        footer.add(buttons, BorderLayout.EAST);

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
        value.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                stopTimers();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                stopTimers();
            }
        });

        value.add(topBar, BorderLayout.NORTH);
        value.add(logEmptyState, BorderLayout.CENTER);
        value.add(footer, BorderLayout.SOUTH);
        return value;
    }

    private void refresh(final boolean scrollToBottom) {
        if (output == null) return;
        final FilterResult result = filterEntries(
                logs.snapshot().lines(), keyword.getText(), Objects.toString(minimumLevel.getSelectedItem(), "INFO"));
        final String filtered = result.text();
        if (!scrollToBottom && filtered.equals(lastRenderedText) && result.totalEntries() == lastTotalEntries) return;
        final boolean followBottom = scrollToBottom || lastRenderedText == null || isAtBottom(scrollPane);
        final Point savedPosition =
                scrollPane != null ? scrollPane.getViewport().getViewPosition() : null;
        render(output, filtered);
        lastRenderedText = filtered;
        lastTotalEntries = result.totalEntries();
        updateMatchCount(result);
        if (copyButton != null) {
            copyButton.setEnabled(!filtered.isEmpty());
        }
        updateEmptyState(filtered);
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

    private void updateMatchCount(final FilterResult result) {
        if (matchCountLabel == null) return;
        if (hasActiveFilter()) {
            matchCountLabel.setText(
                    i18n.format("logs.count.filtered", result.matchingEntries(), result.totalEntries()));
        } else {
            matchCountLabel.setText(i18n.format("logs.count", result.totalEntries()));
        }
    }

    private boolean hasActiveFilter() {
        return (keyword != null && !keyword.getText().isBlank())
                || (minimumLevel != null && minimumLevel.getSelectedIndex() > 0);
    }

    private void startLiveRefresh() {
        liveRefreshActive.set(true);
        if (logSubscription == null && logs instanceof SubscribableRuntimeLogReader subscribable) {
            logSubscription = subscribable.subscribe(this::queueLiveRefresh);
        }
    }

    private void stopLiveRefresh() {
        liveRefreshActive.set(false);
        final Registration active = logSubscription;
        logSubscription = null;
        if (active != null) {
            active.close();
        }
    }

    private void queueLiveRefresh() {
        if (!liveRefreshActive.get() || !refreshQueued.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            refreshQueued.set(false);
            if (liveRefreshActive.get()) {
                refresh(false);
            }
        });
    }

    private void stopTimers() {
        stopLiveRefresh();
        final Timer copyFeedback = copyFeedbackTimer;
        if (copyFeedback != null) copyFeedback.stop();
    }

    /** Reports whether the vertical scrollbar is already at the bottom edge. */
    static boolean isAtBottom(final JScrollPane pane) {
        if (pane == null) return true;
        final JScrollBar bar = pane.getVerticalScrollBar();
        if (bar == null) return true;
        return bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - BOTTOM_SCROLL_TOLERANCE_PX;
    }

    private void hide() {
        stopTimers();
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
        if (output == null) return;
        final String content = output.getText();
        if (content == null || content.isEmpty()) return;
        try {
            clipboardWriter.accept(content);
            showCopyFeedback(i18n.text("logs.copy.success"), false);
        } catch (IllegalStateException | HeadlessException | SecurityException failure) {
            showCopyFeedback(i18n.text("logs.copy.failed"), true);
        }
    }

    private void exportDiagnostics() {
        if (!exportInFlight.compareAndSet(false, true)) {
            return;
        }
        final Optional<Path> chosen;
        try {
            chosen = exportDestinationChooser.get();
        } catch (RuntimeException failure) {
            exportInFlight.set(false);
            showPersistentStatus(i18n.text("logs.export-diagnostics.failed"), true, false);
            return;
        }
        if (chosen == null || chosen.isEmpty()) {
            exportInFlight.set(false);
            return;
        }
        final Path destination = chosen.orElseThrow();
        if (exportDiagnosticsButton != null) {
            exportDiagnosticsButton.setEnabled(false);
        }
        showPersistentStatus(i18n.text("logs.export-diagnostics.in-progress"), false, true);
        try {
            exportExecutor.execute(() -> runExportOnBackground(destination));
        } catch (RejectedExecutionException rejected) {
            exportInFlight.set(false);
            if (exportDiagnosticsButton != null) {
                exportDiagnosticsButton.setEnabled(true);
            }
            showPersistentStatus(i18n.text("logs.export-diagnostics.failed"), true, false);
        }
    }

    private void runExportOnBackground(final Path destination) {
        Path written = null;
        boolean failed = false;
        try {
            written = DiagnosticsBundleExporter.export(destination, diagnostics, logs);
        } catch (IOException | RuntimeException failure) {
            failed = true;
        } finally {
            exportInFlight.set(false);
        }
        final Path resultPath = written;
        final boolean isFailure = failed;
        SwingUtilities.invokeLater(() -> {
            if (exportDiagnosticsButton != null) {
                exportDiagnosticsButton.setEnabled(true);
            }
            if (isFailure || resultPath == null) {
                showPersistentStatus(i18n.text("logs.export-diagnostics.failed"), true, false);
            } else {
                final Path fileName = resultPath.getFileName();
                final String displayName = fileName != null ? fileName.toString() : resultPath.toString();
                showPersistentStatus(i18n.format("logs.export-diagnostics.success", displayName), false, false);
            }
        });
    }

    private Optional<Path> chooseExportDestination() {
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(i18n.text("logs.export-diagnostics.dialog-title"));
        chooser.setFileFilter(new FileNameExtensionFilter(i18n.text("logs.export-diagnostics.file-filter"), "zip"));
        final String suggestedName = "turboism-diagnostics-" + EXPORT_TIMESTAMP.format(Instant.now()) + ".zip";
        final File defaultDir = logs.snapshot()
                .directory()
                .map(Path::getParent)
                .map(Path::toFile)
                .filter(File::isDirectory)
                .orElseGet(() -> chooser.getCurrentDirectory());
        chooser.setSelectedFile(new File(defaultDir, suggestedName));
        final int result = chooser.showSaveDialog(dialog);
        if (result != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return Optional.empty();
        }
        return Optional.of(chooser.getSelectedFile().toPath());
    }

    private void showPersistentStatus(final String message, final boolean error, final boolean muted) {
        final Timer timer = copyFeedbackTimer;
        if (timer != null) {
            timer.stop();
        }
        if (copyStatusLabel == null) {
            return;
        }
        final boolean dark = ShellThemeTokens.isDark(copyStatusLabel);
        if (error) {
            copyStatusLabel.setForeground(ShellThemeTokens.errorForeground(dark));
        } else if (muted) {
            copyStatusLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
        } else {
            copyStatusLabel.setForeground(ShellThemeTokens.successForeground(dark));
        }
        copyStatusLabel.setText(message);
    }

    private void showCopyFeedback(final String message, final boolean error) {
        if (copyStatusLabel == null) return;
        final boolean dark = ShellThemeTokens.isDark(copyStatusLabel);
        copyStatusLabel.setForeground(
                error ? ShellThemeTokens.errorForeground(dark) : ShellThemeTokens.successForeground(dark));
        copyStatusLabel.setText(message);
        Timer timer = copyFeedbackTimer;
        if (timer == null) {
            timer = new Timer(COPY_FEEDBACK_DURATION_MS, ignored -> {
                if (copyStatusLabel != null) {
                    copyStatusLabel.setText(" ");
                }
            });
            timer.setRepeats(false);
            copyFeedbackTimer = timer;
        }
        timer.restart();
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

    private void updateEmptyState(final String filtered) {
        if (logEmptyState == null) return;
        if (!filtered.isEmpty()) {
            logEmptyState.showContent();
            return;
        }
        if (hasActiveFilter()) {
            logEmptyState.showEmpty(i18n.text("logs.empty.filtered"), i18n.text("common.clear-filters"), () -> {
                if (keyword != null) keyword.setText("");
                if (minimumLevel != null) minimumLevel.setSelectedIndex(0);
                refresh(true);
            });
        } else {
            logEmptyState.showEmpty(i18n.text("logs.empty"), i18n.text("common.refresh"), () -> refresh(true));
        }
    }

    private static Color levelColor(final int level, final boolean dark, final Color foreground) {
        return switch (level) {
            case 0 -> ShellThemeTokens.logTrace(dark);
            case 1 -> ShellThemeTokens.logDebug(dark);
            case 3 -> ShellThemeTokens.logWarn(dark);
            case 4, 5 -> ShellThemeTokens.logError(dark);
            default -> foreground;
        };
    }

    private static Color badgeColor(final int level, final boolean dark, final Color foreground) {
        if (level == 2) {
            return ShellThemeTokens.logInfoBadge(dark);
        }
        return levelColor(level, dark, foreground);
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
            final boolean dark = ShellThemeTokens.isDark(output.getBackground());
            final Color foreground =
                    Objects.requireNonNullElse(output.getForeground(), dark ? Color.WHITE : Color.BLACK);
            final SimpleAttributeSet timestampStyle = new SimpleAttributeSet();
            StyleConstants.setForeground(timestampStyle, ShellThemeTokens.logTimestamp(dark));
            final SimpleAttributeSet sourceStyle = new SimpleAttributeSet();
            StyleConstants.setForeground(sourceStyle, ShellThemeTokens.logSource(dark));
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
        return filterEntries(lines, keyword, minimumLevel).text();
    }

    static FilterResult filterEntries(final List<String> lines, final String keyword, final String minimumLevel) {
        final String query = Objects.toString(keyword, "").trim().toLowerCase(Locale.ROOT);
        final int minimum = severity(minimumLevel);
        final List<String> matches = new ArrayList<>();
        final List<String> entry = new ArrayList<>();
        int entryLevel = severity("INFO");
        int totalEntries = 0;
        int matchingEntries = 0;
        for (String line : Objects.requireNonNull(lines, "lines")) {
            final Matcher matcher = LEVEL.matcher(line);
            if (matcher.find()) {
                if (!entry.isEmpty()) {
                    totalEntries++;
                    if (appendIfMatching(matches, entry, entryLevel, minimum, query)) {
                        matchingEntries++;
                    }
                    entry.clear();
                }
                entryLevel = severity(matcher.group(1));
            }
            entry.add(line);
        }
        if (!entry.isEmpty()) {
            totalEntries++;
            if (appendIfMatching(matches, entry, entryLevel, minimum, query)) {
                matchingEntries++;
            }
        }
        return new FilterResult(String.join("\n", matches), matchingEntries, totalEntries);
    }

    private static boolean appendIfMatching(
            final List<String> matches,
            final List<String> entry,
            final int level,
            final int minimum,
            final String query) {
        if (entry.isEmpty() || level < minimum) return false;
        if (!query.isEmpty()
                && entry.stream()
                        .noneMatch(line -> line.toLowerCase(Locale.ROOT).contains(query))) return false;
        matches.addAll(entry);
        return true;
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
