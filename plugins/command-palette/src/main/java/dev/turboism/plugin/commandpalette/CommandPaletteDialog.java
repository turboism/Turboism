package dev.turboism.plugin.commandpalette;

import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * The Ctrl+K command palette window: an undecorated launcher dialog holding one input
 * field, a result/empty-state body, and an optional dismissible inline status banner
 * when the host status bar is unavailable.
 *
 * <p>Interaction contract:
 *
 * <ul>
 *   <li>opening shows recently executed session commands first followed by the available
 *       {@link CommandCatalog#entries(PluginContext) Editor commands and registered
 *       plugin actions};
 *   <li>typing filters entries by subsequence over both the localized name and the entry
 *       id, or displays a localized empty-state message when nothing matches;
 *   <li>a gray in-field hint shows the remaining suffix of the top match, and
 *       {@code Tab} accepts that completion;
 *   <li>{@code Enter} executes the selected (or top) match and closes the palette;
 *       with no matches, an input equal to a command id still executes it;
 *   <li>{@code Esc} or focus loss closes the palette without executing.
 * </ul>
 *
 * <p>The result list lives inside the dialog (not a {@code JPopupMenu}) so the palette is
 * one focusable window and focus-loss dismissal stays reliable. All methods run on the
 * EDT; {@link CommandPalettePlugin} dispatches here through {@code invokeLater}.
 */
final class CommandPaletteDialog {

    static final int MAX_VISIBLE_ROWS = 10;
    private static final int ROW_HEIGHT = 24;
    private static final int DIALOG_WIDTH = 560;
    private static final int FIELD_FONT_INCREMENT = 2;
    private static final int LAYOUT_DEBOUNCE_MS = 80;
    private static final int MAX_RECENT_COMMANDS = 20;
    private static final double MIN_CONTRAST_RATIO = 4.5;
    private static final String CARD_LIST = "list";
    private static final String CARD_EMPTY = "empty";
    static final String STATUS_NOTIFICATION_ID = "command-palette.execution";

    private static final Color DARK_UNSELECTED_HIGHLIGHT = new Color(0x7BD0FF);
    private static final Color LIGHT_UNSELECTED_HIGHLIGHT = new Color(0x0052CC);
    private static final Color DARK_SELECTED_HIGHLIGHT = new Color(0xFFE083);
    private static final Color LIGHT_SELECTED_HIGHLIGHT = new Color(0x0B3D91);

    private final PluginContext context;
    private final PluginLogger logger;
    private final PluginLocalization localization;
    private final java.util.function.Supplier<String> hintText;
    private final JDialog dialog;
    private final HintField input;
    private final DefaultListModel<CommandMatcher.Match> model;
    private final JList<CommandMatcher.Match> list;
    private final JScrollPane listScroll;
    private final CardLayout bodyCards;
    private final JPanel bodyPanel;
    private final JPanel emptyStatePanel;
    private final JLabel emptyTitleLabel;
    private final JLabel emptyHintLabel;
    private final JPanel inlineStatusPanel;
    private final JLabel inlineStatusLabel;
    private final JButton inlineStatusDismiss;
    private final javax.swing.Timer layoutTimer;
    private final Deque<String> recentKeys = new ArrayDeque<>();
    private List<CommandMatcher.Entry> entries = List.of();
    private List<CommandMatcher.Match> matches = List.of();
    private String activeBodyCard;
    private int lastBodyHeight = -1;
    private boolean lastInlineStatusVisible;
    private String lastInlineStatusText = "";
    private boolean suppressDocumentRefresh;
    private boolean showing;

    CommandPaletteDialog(final PluginContext context, final java.util.function.Supplier<String> hintText) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.localization = context.localization();
        this.hintText = Objects.requireNonNull(hintText, "hintText");
        dialog = TurboismWindowFactory.dialog(null, "", false);
        if (dialog == null) {
            input = null;
            model = null;
            list = null;
            listScroll = null;
            bodyCards = null;
            bodyPanel = null;
            emptyStatePanel = null;
            emptyTitleLabel = null;
            emptyHintLabel = null;
            inlineStatusPanel = null;
            inlineStatusLabel = null;
            inlineStatusDismiss = null;
            layoutTimer = null;
            return;
        }
        dialog.setUndecorated(true);
        input = new HintField();
        model = new DefaultListModel<>();
        list = createResultList(model);
        listScroll = new JScrollPane(list);
        listScroll.setBorder(BorderFactory.createEmptyBorder());
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        emptyTitleLabel = new JLabel();
        emptyTitleLabel.setFont(emptyTitleLabel.getFont().deriveFont(Font.BOLD));
        emptyHintLabel = new JLabel();
        emptyHintLabel.setFont(emptyHintLabel
                .getFont()
                .deriveFont(Math.max(10f, emptyHintLabel.getFont().getSize2D() - 1f)));
        emptyStatePanel = new JPanel();
        emptyStatePanel.setLayout(new BoxLayout(emptyStatePanel, BoxLayout.Y_AXIS));
        emptyStatePanel.setOpaque(true);
        emptyStatePanel.setBorder(BorderFactory.createEmptyBorder(14, 10, 14, 10));
        emptyTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        emptyHintLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        emptyStatePanel.add(emptyTitleLabel);
        emptyStatePanel.add(Box.createVerticalStrut(4));
        emptyStatePanel.add(emptyHintLabel);

        bodyCards = new CardLayout();
        bodyPanel = new JPanel(bodyCards);
        bodyPanel.add(listScroll, CARD_LIST);
        bodyPanel.add(emptyStatePanel, CARD_EMPTY);

        inlineStatusLabel = new JLabel();
        inlineStatusDismiss = new JButton("\u00D7");
        inlineStatusDismiss.setFocusable(false);
        inlineStatusDismiss.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        inlineStatusDismiss.setContentAreaFilled(false);
        inlineStatusDismiss.setOpaque(false);
        inlineStatusDismiss.addActionListener(event -> {
            hideInlineStatus();
            relayout();
            input.requestFocusInWindow();
        });
        inlineStatusPanel = new JPanel(new BorderLayout(8, 0));
        inlineStatusPanel.setOpaque(true);
        inlineStatusPanel.add(inlineStatusLabel, BorderLayout.CENTER);
        inlineStatusPanel.add(inlineStatusDismiss, BorderLayout.EAST);
        inlineStatusPanel.setVisible(false);

        final JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(color("controlShadow", new Color(0x7A7A7A)), 1),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        input.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        input.setFont(input.getFont().deriveFont(input.getFont().getSize() + (float) FIELD_FONT_INCREMENT));
        content.add(input, BorderLayout.NORTH);
        content.add(bodyPanel, BorderLayout.CENTER);
        content.add(inlineStatusPanel, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        input.setColumns(36);
        dialog.setSize(DIALOG_WIDTH, input.getPreferredSize().height + 32);
        dialog.setLocationRelativeTo(null);
        dialog.setAutoRequestFocus(true);

        layoutTimer = new javax.swing.Timer(LAYOUT_DEBOUNCE_MS, event -> relayout());
        layoutTimer.setRepeats(false);

        installKeys();
        input.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                refreshMatches();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                refreshMatches();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                refreshMatches();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                final int index = list.locationToIndex(event.getPoint());
                if (index >= 0) {
                    list.setSelectedIndex(index);
                    executeSelection();
                }
            }
        });
        dialog.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(final WindowEvent event) {
                close();
            }
        });
    }

    /** Creates the result view independently of the native dialog. */
    static JList<CommandMatcher.Match> createResultList(final DefaultListModel<CommandMatcher.Match> model) {
        final JList<CommandMatcher.Match> result = new JList<>(model);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        result.setCellRenderer(new MatchRenderer());
        result.setFocusable(false);
        result.setFixedCellHeight(ROW_HEIGHT);
        // The scroll viewport supplies the actual row width. Without a fixed width,
        // BasicListUI HTML-renders every result to measure it after each model change,
        // including rows outside the ten visible slots, blocking input on the EDT.
        result.setFixedCellWidth(1);
        return result;
    }

    /** Shows the palette, or brings it to the front when already open. No-op headless. */
    void show() {
        if (dialog == null) {
            return;
        }
        entries = CommandCatalog.entries(context);
        if (!showing) {
            hideInlineStatus();
            suppressDocumentRefresh = true;
            try {
                input.setText("");
            } finally {
                suppressDocumentRefresh = false;
            }
            populateMatches();
            showing = true;
            relayout();
            dialog.setLocationRelativeTo(null);
            dialog.setVisible(true);
        } else {
            dialog.toFront();
        }
        input.requestFocusInWindow();
        updateGhost();
    }

    /** Whether the palette window is currently on screen. */
    boolean isShowing() {
        return showing && dialog != null && dialog.isShowing();
    }

    /** Toggles the palette: hides when showing, shows when hidden. */
    void toggle() {
        if (isShowing()) {
            close();
        } else {
            show();
        }
    }

    /** Hides and releases the dialog; safe to call repeatedly. */
    void close() {
        showing = false;
        matches = List.of();
        if (layoutTimer != null) {
            layoutTimer.stop();
        }
        if (dialog != null) {
            dialog.setVisible(false);
        }
    }

    /** Disposes the window for good; called on plugin disable/shutdown. */
    void dispose() {
        showing = false;
        recentKeys.clear();
        if (layoutTimer != null) {
            layoutTimer.stop();
        }
        if (dialog != null) {
            dialog.dispose();
        }
    }

    private void installKeys() {
        final JComponent component = input;
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "execute");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0), "complete");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "selectNext");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "selectPrevious");
        component.getActionMap().put("close", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                close();
            }
        });
        component.getActionMap().put("execute", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                executeSelection();
            }
        });
        component.getActionMap().put("complete", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                acceptCompletion();
            }
        });
        component.getActionMap().put("selectNext", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                moveSelection(1);
            }
        });
        component.getActionMap().put("selectPrevious", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                moveSelection(-1);
            }
        });
        component
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK), "selectPrevious");
    }

    private void refreshMatches() {
        if (suppressDocumentRefresh) {
            return;
        }
        populateMatches();
        updateGhost();
        // pack() resizes the native window, which under Wine/Proton costs a
        // synchronous X11 round trip; debounce so typing never pays it per key.
        if (layoutTimer != null) {
            layoutTimer.restart();
        }
    }

    private void populateMatches() {
        final String query = input.getText();
        matches = CommandMatcher.normalize(query).isEmpty()
                ? CommandMatcher.initialMatches(entries, List.copyOf(recentKeys))
                : CommandMatcher.match(query, entries);
        model.clear();
        model.addAll(matches);
        if (!matches.isEmpty()) {
            list.setSelectedIndex(0);
            list.ensureIndexIsVisible(0);
        }
    }

    private void relayout() {
        if (layoutTimer != null) {
            layoutTimer.stop();
        }
        if (!showing || dialog == null) {
            return;
        }
        final String targetCard;
        final int bodyHeight;
        if (matches.isEmpty()) {
            updateEmptyState();
            targetCard = CARD_EMPTY;
            bodyHeight = Math.max(emptyStatePanel.getPreferredSize().height, ROW_HEIGHT * 3);
        } else {
            targetCard = CARD_LIST;
            final int visibleRows = Math.min(matches.size(), MAX_VISIBLE_ROWS);
            bodyHeight = visibleRows * ROW_HEIGHT + listScroll.getInsets().top + listScroll.getInsets().bottom;
            list.setVisibleRowCount(visibleRows);
            listScroll.setPreferredSize(new Dimension(DIALOG_WIDTH - 20, bodyHeight));
        }
        final boolean statusVisible = inlineStatusPanel.isVisible();
        final String statusText = statusVisible ? Objects.toString(inlineStatusLabel.getText(), "") : "";
        if (targetCard.equals(activeBodyCard)
                && lastBodyHeight == bodyHeight
                && lastInlineStatusVisible == statusVisible
                && lastInlineStatusText.equals(statusText)) {
            return;
        }
        activeBodyCard = targetCard;
        lastBodyHeight = bodyHeight;
        lastInlineStatusVisible = statusVisible;
        lastInlineStatusText = statusText;
        bodyCards.show(bodyPanel, targetCard);
        bodyPanel.setPreferredSize(new Dimension(DIALOG_WIDTH - 20, bodyHeight));
        dialog.pack();
        dialog.setSize(Math.max(dialog.getWidth(), DIALOG_WIDTH), dialog.getHeight());
    }

    private void updateEmptyState() {
        final Color background = color("List.background", Color.WHITE);
        final Color foreground = color("List.foreground", Color.BLACK);
        final Color muted = ensureContrast(
                color("TextField.inactiveForeground", new Color(0x888888)), background, MIN_CONTRAST_RATIO);
        emptyStatePanel.setBackground(background);
        emptyTitleLabel.setForeground(foreground);
        emptyHintLabel.setForeground(muted);
        if (entries.isEmpty()) {
            emptyTitleLabel.setText(text("palette.empty.catalog.title", "No commands available"));
            emptyHintLabel.setText(text(
                    "palette.empty.catalog.hint",
                    "Open a model or enable plugins to see commands, or press Esc to close."));
        } else {
            emptyTitleLabel.setText(text("palette.empty.no-matches.title", "No matching commands"));
            emptyHintLabel.setText(
                    text("palette.empty.no-matches.hint", "Try a different search term or press Esc to close."));
        }
    }

    private void moveSelection(final int delta) {
        if (model.isEmpty()) {
            return;
        }
        final int size = model.getSize();
        final int current = list.getSelectedIndex();
        final int next = Math.floorMod(current + delta, size);
        list.setSelectedIndex(next);
        list.ensureIndexIsVisible(next);
    }

    /** Accepts the ghost suffix (or the top match's name) as the new query. */
    private void acceptCompletion() {
        if (matches.isEmpty()) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        final String query = input.getText();
        final String completion = CommandMatcher.completion(query, matches.get(0));
        input.setText(completion != null ? completion : matches.get(0).entry().name());
        input.setCaretPosition(input.getText().length());
    }

    private void executeSelection() {
        CommandMatcher.Entry entry = selectedEntry();
        if (entry == null) {
            entry = exactIdMatch(input.getText());
        }
        if (entry == null) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        final CommandMatcher.Entry chosen = entry;
        close();
        // Fire after the palette is fully hidden so a modal native dialog raised by the
        // command never reactivates the closing window.
        SwingUtilities.invokeLater(() -> execute(chosen));
    }

    private CommandMatcher.Entry selectedEntry() {
        if (matches.isEmpty()) {
            return null;
        }
        final int index = list.getSelectedIndex();
        final CommandMatcher.Match match = index >= 0 ? matches.get(index) : matches.get(0);
        return match.entry();
    }

    /** Executes even when the list is empty but the input text is exactly an entry id. */
    private CommandMatcher.Entry exactIdMatch(final String query) {
        final String normalized = CommandMatcher.normalize(query);
        if (normalized.isEmpty()) {
            return null;
        }
        for (final CommandMatcher.Entry entry : entries) {
            if (CommandMatcher.normalize(entry.id()).equals(normalized)) {
                return entry;
            }
        }
        return null;
    }

    void execute(final CommandMatcher.Entry entry) {
        switch (entry.kind()) {
            case COMMAND -> executeCommand(entry);
            case ACTION -> invokeAction(entry);
        }
    }

    private void executeCommand(final CommandMatcher.Entry entry) {
        final EditorCommandService service = context.services()
                .find(EditorCommandService.class)
                .filter(EditorCommandService::isAvailable)
                .orElse(null);
        if (service == null) {
            logger.warn("Command Palette cannot run " + entry.id() + ": Editor commands unavailable");
            reportWarning(formatText(
                    "palette.status.command-service-unavailable",
                    "Could not run {0}: editor commands are currently unavailable.",
                    entry.name()));
            return;
        }
        final EditorCommandResult result = service.execute(entry.command());
        if (result.executed()) {
            recordRecent(entry);
        } else {
            logger.warn("Command Palette command " + entry.id() + " was not executed: " + result.status());
            reportWarning(formatText(
                    "palette.status.command-failed",
                    "Could not run {0}: {1}.",
                    entry.name(),
                    statusReason(result.status())));
        }
    }

    private void invokeAction(final CommandMatcher.Entry entry) {
        final ActionCatalogService catalog = context.services()
                .find(ActionCatalogService.class)
                .filter(ActionCatalogService::isAvailable)
                .orElse(null);
        if (catalog == null) {
            logger.warn("Command Palette cannot run action " + entry.id() + ": action catalog unavailable");
            reportWarning(formatText(
                    "palette.status.action-service-unavailable",
                    "Could not run {0}: plugin actions are currently unavailable.",
                    entry.name()));
            return;
        }
        try {
            catalog.invoke(entry.pluginId(), entry.id());
            recordRecent(entry);
        } catch (RuntimeException failure) {
            logger.warn("Command Palette action " + entry.id() + " was not invoked: " + failure.getMessage());
            reportWarning(formatText(
                    "palette.status.action-failed",
                    "Could not run {0}: the plugin action could not be completed.",
                    entry.name()));
        }
    }

    private void recordRecent(final CommandMatcher.Entry entry) {
        final String key = CommandMatcher.entryKey(entry);
        recentKeys.remove(key);
        recentKeys.addFirst(key);
        while (recentKeys.size() > MAX_RECENT_COMMANDS) {
            recentKeys.removeLast();
        }
    }

    private String statusReason(final EditorCommandResult.Status status) {
        return switch (status) {
            case UNAVAILABLE -> text("palette.status.reason.unavailable", "not available right now");
            case INVALID_STATE ->
                text("palette.status.reason.invalid-state", "not available in the current editor state");
            case UNSUPPORTED_VERSION ->
                text("palette.status.reason.unsupported-version", "not supported in this editor version");
            case PERMISSION_DENIED -> text("palette.status.reason.permission-denied", "permission was not granted");
            case REJECTED -> text("palette.status.reason.rejected", "request was rejected by the editor");
            case FAILED, EXECUTED -> text("palette.status.reason.failed", "the editor could not complete it");
        };
    }

    private void reportWarning(final String message) {
        final UiHostCapabilityService uiHost = context.services()
                .find(UiHostCapabilityService.class)
                .filter(UiHostCapabilityService::isAvailable)
                .orElse(null);
        if (uiHost != null) {
            try {
                uiHost.notifyStatus(new StatusNotification(STATUS_NOTIFICATION_ID, "WARNING", message));
                return;
            } catch (RuntimeException failure) {
                logger.warn("Command Palette status notification unavailable: " + failure.getMessage());
            }
        }
        showInlineStatus(message);
    }

    private void showInlineStatus(final String message) {
        if (dialog == null) {
            return;
        }
        final Color listBg = color("List.background", Color.WHITE);
        final boolean dark = isDark(listBg);
        final Color bannerBg = dark ? new Color(0x3B2F0E) : new Color(0xFFF4D6);
        final Color bannerFg =
                ensureContrast(dark ? new Color(0xFFE083) : new Color(0x6B4500), bannerBg, MIN_CONTRAST_RATIO);
        final Color borderColor = dark ? new Color(0x735B1A) : new Color(0xD9A938);
        inlineStatusPanel.setBackground(bannerBg);
        inlineStatusPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, borderColor), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        inlineStatusLabel.setForeground(bannerFg);
        inlineStatusLabel.setText(message);
        inlineStatusDismiss.setForeground(bannerFg);
        inlineStatusDismiss.setToolTipText(text("palette.status.dismiss", "Dismiss"));
        inlineStatusDismiss.getAccessibleContext().setAccessibleName(text("palette.status.dismiss", "Dismiss"));
        inlineStatusPanel.setVisible(true);
        if (!showing) {
            showing = true;
            if (matches.isEmpty() && !entries.isEmpty()) {
                populateMatches();
            }
            relayout();
            dialog.setLocationRelativeTo(null);
            dialog.setVisible(true);
            input.requestFocusInWindow();
        } else {
            relayout();
        }
    }

    private void hideInlineStatus() {
        if (inlineStatusPanel != null) {
            inlineStatusPanel.setVisible(false);
            inlineStatusLabel.setText("");
        }
    }

    private String text(final String key, final String fallback) {
        return localization == null ? fallback : localization.text(key, fallback);
    }

    private String formatText(final String key, final String fallbackPattern, final Object... arguments) {
        if (localization != null && localization.isAvailable() && localization.contains(key)) {
            final String formatted = localization.format(key, arguments);
            if (formatted != null && !formatted.isBlank()) {
                return formatted;
            }
        }
        return MessageFormat.format(fallbackPattern, arguments);
    }

    private void updateGhost() {
        final String query = input.getText();
        String ghost = null;
        if (!query.isEmpty() && !matches.isEmpty()) {
            final String completion = CommandMatcher.completion(query, matches.get(0));
            if (completion != null && completion.length() > query.length()) {
                ghost = completion.substring(query.length());
            }
        }
        input.setGhost(ghost);
    }

    private static Color color(final String key, final Color fallback) {
        final Color value = UIManager.getColor(key);
        return value != null ? value : fallback;
    }

    /**
     * Computes a theme-aware highlight color for matched characters that achieves at
     * least {@value #MIN_CONTRAST_RATIO}:1 WCAG contrast against {@code background}.
     */
    static Color highlightColor(final Color background, final Color foreground, final boolean selected) {
        final Color bg = background != null ? background : Color.WHITE;
        final Color fg = foreground != null ? foreground : (isDark(bg) ? Color.WHITE : Color.BLACK);
        final boolean darkBg = isDark(bg);
        if (selected) {
            final Color preferred = darkBg ? DARK_SELECTED_HIGHLIGHT : LIGHT_SELECTED_HIGHLIGHT;
            return ensureContrast(preferred, bg, MIN_CONTRAST_RATIO);
        }
        final Color themeAccent = themeAccentColor();
        if (themeAccent != null && isChromatic(themeAccent)) {
            return ensureContrast(themeAccent, bg, MIN_CONTRAST_RATIO);
        }
        final Color preferred = darkBg ? DARK_UNSELECTED_HIGHLIGHT : LIGHT_UNSELECTED_HIGHLIGHT;
        final Color adjusted = ensureContrast(preferred, bg, MIN_CONTRAST_RATIO);
        if (contrastRatio(adjusted, bg) >= MIN_CONTRAST_RATIO) {
            return adjusted;
        }
        if (contrastRatio(fg, bg) >= MIN_CONTRAST_RATIO) {
            return fg;
        }
        return darkBg ? Color.WHITE : Color.BLACK;
    }

    private static Color themeAccentColor() {
        for (final String key : new String[] {
            "Component.accentColor",
            "Hyperlink.foreground",
            "Link.foreground",
            "Component.focusColor",
            "List.selectionBackground"
        }) {
            final Color candidate = UIManager.getColor(key);
            if (candidate != null && isChromatic(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean isChromatic(final Color color) {
        final int max = Math.max(color.getRed(), Math.max(color.getGreen(), color.getBlue()));
        final int min = Math.min(color.getRed(), Math.min(color.getGreen(), color.getBlue()));
        return (max - min) >= 24;
    }

    private static boolean isDark(final Color color) {
        return relativeLuminance(color) < 0.35;
    }

    private static Color ensureContrast(final Color candidate, final Color background, final double minRatio) {
        if (contrastRatio(candidate, background) >= minRatio) {
            return candidate;
        }
        final Color target = relativeLuminance(background) < 0.5 ? Color.WHITE : Color.BLACK;
        double low = 0.0;
        double high = 1.0;
        Color best = target;
        for (int step = 0; step < 10; step++) {
            final double mid = (low + high) / 2.0;
            final Color blended = blend(candidate, target, mid);
            if (contrastRatio(blended, background) >= minRatio) {
                best = blended;
                high = mid;
            } else {
                low = mid;
            }
        }
        return best;
    }

    private static Color blend(final Color from, final Color to, final double factor) {
        final int r = clampChannel(Math.round(from.getRed() + (to.getRed() - from.getRed()) * factor));
        final int g = clampChannel(Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * factor));
        final int b = clampChannel(Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * factor));
        return new Color(r, g, b);
    }

    private static int clampChannel(final long value) {
        return (int) Math.max(0, Math.min(255, value));
    }

    /** Computes the WCAG 2.1 contrast ratio between two opaque colors (range [1.0, 21.0]). */
    static double contrastRatio(final Color first, final Color second) {
        final double l1 = relativeLuminance(first);
        final double l2 = relativeLuminance(second);
        final double lighter = Math.max(l1, l2);
        final double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    private static double relativeLuminance(final Color color) {
        final double r = linearizeChannel(color.getRed() / 255.0);
        final double g = linearizeChannel(color.getGreen() / 255.0);
        final double b = linearizeChannel(color.getBlue() / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearizeChannel(final double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static String toHex(final Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
    }

    /**
     * Input field painting two kinds of gray hint text after the user text: the
     * localized placeholder while the field is empty, and the remaining completion
     * suffix of the top match while a completion exists (accepted with {@code Tab}).
     */
    private final class HintField extends JTextField {

        private String ghost;

        void setGhost(final String value) {
            ghost = value;
            repaint();
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            final String text = getText();
            final String hint;
            if (text.isEmpty()) {
                hint = hintText.get();
            } else if (ghost != null) {
                hint = ghost;
            } else {
                return;
            }
            final FontMetrics metrics = graphics.getFontMetrics(getFont());
            final Insets insets = getInsets();
            final int x = insets.left + metrics.stringWidth(text) + (text.isEmpty() ? 0 : 2);
            final int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            graphics.setColor(color("TextField.inactiveForeground", new Color(0x888888)));
            graphics.setFont(getFont());
            graphics.drawString(hint, x, y);
        }
    }

    /**
     * Row renderer: localized name on the left, command id right-aligned. Selected rows
     * follow {@code List.selectionForeground}, and matched characters render in a
     * theme-derived highlight color that maintains readable contrast against the active
     * row background.
     */
    private static final class MatchRenderer extends JPanel implements ListCellRenderer<CommandMatcher.Match> {

        private final JLabel name = new JLabel();
        private final JLabel id = new JLabel();

        MatchRenderer() {
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            setOpaque(true);
            id.setHorizontalAlignment(JLabel.RIGHT);
            final Font idFont = id.getFont().deriveFont(id.getFont().getSize() - 1f);
            id.setFont(idFont);
            add(name);
            add(Box.createHorizontalGlue());
            add(Box.createHorizontalStrut(16));
            add(id);
            setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends CommandMatcher.Match> list,
                final CommandMatcher.Match value,
                final int index,
                final boolean selected,
                final boolean focused) {
            final Color background = selected
                    ? color("List.selectionBackground", new Color(0x2563EB))
                    : color("List.background", Color.WHITE);
            final Color foreground =
                    selected ? color("List.selectionForeground", Color.WHITE) : color("List.foreground", Color.BLACK);
            final String highlightHex = toHex(highlightColor(background, foreground, selected));
            setBackground(background);
            name.setForeground(foreground);
            id.setForeground(foreground);
            name.setText(markup(value.entry().name(), value.nameHits(), highlightHex));
            id.setText(markup(value.entry().id(), value.idHits(), highlightHex));
            return this;
        }

        /**
         * Wraps the hit characters in a bold theme-aware font tag. Normal text carries
         * no color tag so it keeps the label foreground.
         */
        private static String markup(final String text, final int[] hits, final String highlightHex) {
            if (hits.length == 0) {
                return "<html>" + escape(text) + "</html>";
            }
            final boolean[] marked = new boolean[text.length()];
            for (final int hit : hits) {
                if (hit >= 0 && hit < marked.length) {
                    marked[hit] = true;
                }
            }
            final StringBuilder html = new StringBuilder("<html>");
            boolean open = false;
            for (int index = 0; index < text.length(); index++) {
                if (marked[index] && !open) {
                    html.append("<b><font color='").append(highlightHex).append("'>");
                    open = true;
                } else if (!marked[index] && open) {
                    html.append("</font></b>");
                    open = false;
                }
                html.append(escape(text.charAt(index)));
            }
            if (open) {
                html.append("</font></b>");
            }
            return html.append("</html>").toString();
        }

        private static String escape(final String text) {
            final StringBuilder out = new StringBuilder(text.length() + 8);
            for (int index = 0; index < text.length(); index++) {
                out.append(escape(text.charAt(index)));
            }
            return out.toString();
        }

        private static String escape(final char character) {
            return switch (character) {
                case '&' -> "&amp;";
                case '<' -> "&lt;";
                case '>' -> "&gt;";
                default -> String.valueOf(character);
            };
        }
    }
}
