package dev.turboism.plugin.commandpalette;

import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListSelectionModel;
import javax.swing.Icon;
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
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * The Ctrl+K command palette window: an undecorated launcher dialog holding a search bar,
 * an optional dismissible inline error banner, a categorized result list (or zero-match empty
 * state with a Clear Query action), and a compact metadata/shortcut footer.
 *
 * <p>Interaction contract:
 *
 * <ul>
 *   <li>opening shows persisted recent commands above all available Editor commands and
 *       plugin actions, with the first executable row preselected;
 *   <li>typing filters {@link CommandCatalog#entries(PluginContext)} by subsequence over both
 *       the localized name and entry id; zero matches display an empty state with a Clear
 *       Query button;
 *   <li>a gray in-field hint shows the remaining suffix of the top match, and {@code Tab}
 *       accepts that completion;
 *   <li>{@code Up}, {@code Down}, and {@code Shift+Tab} wrap across executable rows while
 *       skipping non-selectable section headers;
 *   <li>{@code Enter} executes the selected (or top) match; on failure, the palette remains
 *       open (or reopens after modal-safe dispatch) with an inline error banner;
 *   <li>{@code Esc} clears a non-empty query or closes the palette when already empty; focus
 *       loss closes the palette without executing.
 * </ul>
 *
 * <p>All methods run on the EDT; {@link CommandPalettePlugin} dispatches here through
 * {@code UiScheduler}.
 */
final class CommandPaletteDialog {

    static final int MAX_VISIBLE_ROWS = 10;
    static final int ROW_HEIGHT = 28;
    private static final int DIALOG_WIDTH = 580;
    private static final int EMPTY_STATE_HEIGHT = 128;
    private static final int FIELD_FONT_INCREMENT = 1;
    private static final int LAYOUT_DEBOUNCE_MS = 80;
    private static final String CARD_LIST = "list";
    private static final String CARD_EMPTY = "empty";

    private final PluginContext context;
    private final PluginLogger logger;
    private final RecentCommandStore recentStore;
    private final PinnedCommandStore pinnedStore;
    private final ModelEntityIndex entityIndex;
    private final java.util.function.Supplier<String> hintText;
    private final JDialog dialog;
    private final HintField input;
    private final JButton clearInputButton;
    private final JPanel errorBanner;
    private final JLabel errorLabel;
    private final JButton dismissErrorButton;
    private final CardLayout centerLayout;
    private final JPanel centerPanel;
    private final DefaultListModel<PaletteRow> model;
    private final JList<PaletteRow> list;
    private final JScrollPane listScroll;
    private final JPanel emptyStatePanel;
    private final JLabel emptyTitleLabel;
    private final JLabel emptyHintLabel;
    private final JButton clearQueryButton;
    private final JLabel footerSelectionLabel;
    private final JLabel footerHintsLabel;
    private final javax.swing.Timer layoutTimer;
    private List<CommandMatcher.Entry> entries = List.of();
    private boolean showing;
    private boolean disposed;
    private boolean closeOnFocusLossArmed;
    private CompletableFuture<Void> pendingExecution = CompletableFuture.completedFuture(null);

    CommandPaletteDialog(final PluginContext context, final java.util.function.Supplier<String> hintText) {
        this(
                context,
                new RecentCommandStore(context.storage(), context.logger()),
                new PinnedCommandStore(context.storage(), context.logger()),
                hintText);
    }

    CommandPaletteDialog(
            final PluginContext context,
            final RecentCommandStore recentStore,
            final java.util.function.Supplier<String> hintText) {
        this(context, recentStore, new PinnedCommandStore(context.storage(), context.logger()), hintText);
    }

    CommandPaletteDialog(
            final PluginContext context,
            final RecentCommandStore recentStore,
            final PinnedCommandStore pinnedStore,
            final java.util.function.Supplier<String> hintText) {
        this(context, recentStore, pinnedStore, new ModelEntityIndex(), hintText);
    }

    CommandPaletteDialog(
            final PluginContext context,
            final RecentCommandStore recentStore,
            final PinnedCommandStore pinnedStore,
            final ModelEntityIndex entityIndex,
            final java.util.function.Supplier<String> hintText) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.recentStore = Objects.requireNonNull(recentStore, "recentStore");
        this.pinnedStore = Objects.requireNonNull(pinnedStore, "pinnedStore");
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex");
        this.hintText = Objects.requireNonNull(hintText, "hintText");
        dialog = TurboismWindowFactory.dialog(null, "", false);
        if (dialog == null) {
            input = null;
            clearInputButton = null;
            errorBanner = null;
            errorLabel = null;
            dismissErrorButton = null;
            centerLayout = null;
            centerPanel = null;
            model = null;
            list = null;
            listScroll = null;
            emptyStatePanel = null;
            emptyTitleLabel = null;
            emptyHintLabel = null;
            clearQueryButton = null;
            footerSelectionLabel = null;
            footerHintsLabel = null;
            layoutTimer = null;
            return;
        }
        dialog.setUndecorated(true);

        final Color listBg = color("List.background", Color.WHITE);
        final Color listFg = color("List.foreground", Color.BLACK);
        final Color divider = PaletteColors.dividerColor(listBg, listFg);
        final Color mutedFg = PaletteColors.secondaryForeground(listBg, listFg, false);
        final Color inputBg = PaletteColors.isDark(listBg)
                ? PaletteColors.blend(Color.BLACK, listBg, 0.25)
                : color("TextField.background", listBg);
        final Color footerBg = PaletteColors.isDark(listBg)
                ? PaletteColors.blend(Color.BLACK, listBg, 0.14)
                : PaletteColors.blend(listFg, listBg, 0.04);

        // Search bar
        input = new HintField();
        input.setOpaque(false);
        input.setForeground(listFg);
        input.setCaretColor(listFg);
        input.setBorder(BorderFactory.createEmptyBorder(8, 6, 8, 4));
        input.setFont(input.getFont().deriveFont(input.getFont().getSize() + (float) FIELD_FONT_INCREMENT));
        input.setColumns(36);

        final JLabel searchIcon = new JLabel(new SearchIcon(mutedFg));
        searchIcon.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 4));

        clearInputButton = createInlineIconButton("×", mutedFg, listFg);
        clearInputButton.setToolTipText(text("palette.action.clear-input.tooltip", "Clear search"));
        clearInputButton.setVisible(false);
        clearInputButton.addActionListener(event -> clearQuery());

        final JPanel searchBar = new JPanel(new BorderLayout());
        searchBar.setOpaque(true);
        searchBar.setBackground(inputBg);
        searchBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, divider));
        searchBar.add(searchIcon, BorderLayout.WEST);
        searchBar.add(input, BorderLayout.CENTER);
        final JPanel clearWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        clearWrap.setOpaque(false);
        clearWrap.add(clearInputButton);
        searchBar.add(clearWrap, BorderLayout.EAST);

        // Inline error banner (hidden by default)
        final Color bannerBg = PaletteColors.bannerBackground(listBg);
        final Color bannerAccent = PaletteColors.bannerAccent(listBg);
        final Color bannerFg = PaletteColors.bannerForeground(bannerBg, listFg);
        errorBanner = new JPanel(new BorderLayout(8, 0));
        errorBanner.setOpaque(true);
        errorBanner.setBackground(bannerBg);
        errorBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, divider),
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 3, 0, 0, bannerAccent),
                        BorderFactory.createEmptyBorder(6, 10, 6, 8))));
        final JLabel warningIcon = new JLabel(new WarningIcon(bannerAccent));
        errorLabel = new JLabel();
        errorLabel.setForeground(bannerFg);
        errorLabel.setFont(errorLabel
                .getFont()
                .deriveFont(Math.max(11f, errorLabel.getFont().getSize() - 1f)));
        dismissErrorButton = createInlineIconButton("×", bannerFg, bannerFg);
        dismissErrorButton.setToolTipText(text("palette.action.dismiss.tooltip", "Dismiss"));
        dismissErrorButton.addActionListener(event -> {
            hideErrorBanner();
            if (showing && dialog.isFocused()) {
                closeOnFocusLossArmed = true;
            }
            relayout();
            input.requestFocusInWindow();
        });
        errorBanner.add(warningIcon, BorderLayout.WEST);
        errorBanner.add(errorLabel, BorderLayout.CENTER);
        errorBanner.add(dismissErrorButton, BorderLayout.EAST);
        errorBanner.setVisible(false);

        final JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        topPanel.setOpaque(false);
        searchBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        errorBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
        topPanel.add(searchBar);
        topPanel.add(errorBanner);

        // Result list
        model = new DefaultListModel<>();
        list = createSectionedResultList(model, pinnedStore::isPinned);
        list.setBackground(listBg);
        listScroll = new JScrollPane(list);
        listScroll.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        listScroll.setBackground(listBg);
        listScroll.getViewport().setBackground(listBg);
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        // Zero-match empty state
        emptyStatePanel = new JPanel();
        emptyStatePanel.setLayout(new BoxLayout(emptyStatePanel, BoxLayout.Y_AXIS));
        emptyStatePanel.setOpaque(true);
        emptyStatePanel.setBackground(listBg);
        emptyStatePanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        emptyTitleLabel = new JLabel(text("palette.empty.title", "No matching commands"));
        emptyTitleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyTitleLabel.setForeground(listFg);
        emptyTitleLabel.setFont(emptyTitleLabel.getFont().deriveFont(Font.BOLD));

        emptyHintLabel = new JLabel(text("palette.empty.hint", "Try a different keyword or clear the search."));
        emptyHintLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyHintLabel.setForeground(mutedFg);
        emptyHintLabel.setFont(emptyHintLabel
                .getFont()
                .deriveFont(Math.max(11f, emptyHintLabel.getFont().getSize() - 1f)));

        clearQueryButton = new JButton(text("palette.action.clear", "Clear Query"));
        clearQueryButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        clearQueryButton.setFocusable(false);
        clearQueryButton.addActionListener(event -> clearQuery());

        emptyStatePanel.add(Box.createVerticalGlue());
        emptyStatePanel.add(emptyTitleLabel);
        emptyStatePanel.add(Box.createVerticalStrut(4));
        emptyStatePanel.add(emptyHintLabel);
        emptyStatePanel.add(Box.createVerticalStrut(12));
        emptyStatePanel.add(clearQueryButton);
        emptyStatePanel.add(Box.createVerticalGlue());

        centerLayout = new CardLayout();
        centerPanel = new JPanel(centerLayout);
        centerPanel.setOpaque(true);
        centerPanel.setBackground(listBg);
        centerPanel.add(listScroll, CARD_LIST);
        centerPanel.add(emptyStatePanel, CARD_EMPTY);

        // Compact preview footer
        final JPanel footerBar = new JPanel(new BorderLayout(12, 0));
        footerBar.setOpaque(true);
        footerBar.setBackground(footerBg);
        footerBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, divider), BorderFactory.createEmptyBorder(5, 12, 5, 12)));
        footerSelectionLabel = new JLabel();
        footerSelectionLabel.setForeground(mutedFg);
        footerSelectionLabel.setFont(footerSelectionLabel
                .getFont()
                .deriveFont(Math.max(10f, footerSelectionLabel.getFont().getSize() - 2f)));
        footerHintsLabel = new JLabel(
                text("palette.footer.hints", "Enter to run · Tab to complete · Alt+P to pin · Esc to close"));
        footerHintsLabel.setForeground(mutedFg);
        footerHintsLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        footerHintsLabel.setFont(footerSelectionLabel.getFont());
        footerBar.add(footerSelectionLabel, BorderLayout.CENTER);
        footerBar.add(footerHintsLabel, BorderLayout.EAST);

        // Root content panel
        final JPanel content = new JPanel(new BorderLayout());
        content.setOpaque(true);
        content.setBackground(listBg);
        content.setBorder(BorderFactory.createLineBorder(divider, 1));
        content.add(topPanel, BorderLayout.NORTH);
        content.add(centerPanel, BorderLayout.CENTER);
        content.add(footerBar, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.setSize(DIALOG_WIDTH, 200);
        dialog.setLocationRelativeTo(null);
        dialog.setAutoRequestFocus(true);

        layoutTimer = new javax.swing.Timer(LAYOUT_DEBOUNCE_MS, event -> relayout());
        layoutTimer.setRepeats(false);

        installKeys();
        input.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                onQueryChanged();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                onQueryChanged();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                onQueryChanged();
            }
        });
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateFooter();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                final int index = list.locationToIndex(event.getPoint());
                if (index >= 0
                        && index < model.getSize()
                        && model.getElementAt(index).isSelectable()) {
                    list.setSelectedIndex(index);
                    executeSelection();
                }
            }
        });
        dialog.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(final WindowEvent event) {
                if (showing && !errorBanner.isVisible()) {
                    closeOnFocusLossArmed = true;
                }
            }

            @Override
            public void windowLostFocus(final WindowEvent event) {
                if (showing && closeOnFocusLossArmed && !errorBanner.isVisible()) {
                    close();
                }
            }
        });
    }

    /**
     * Creates a flat result list independently of the native dialog. Preserved for
     * {@code CommandPaletteResultsTest} regression coverage.
     */
    static JList<CommandMatcher.Match> createResultList(final DefaultListModel<CommandMatcher.Match> model) {
        final JList<CommandMatcher.Match> result = new JList<>(model);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        result.setCellRenderer(new MatchRenderer());
        result.setFocusable(false);
        result.setFixedCellHeight(ROW_HEIGHT);
        // The scroll viewport supplies the actual row width. Without a fixed width,
        // BasicListUI HTML-renders every result to measure it after each model change,
        // including rows outside the visible slots, blocking input on the EDT.
        result.setFixedCellWidth(1);
        return result;
    }

    /** Creates the sectioned result list with non-selectable headers and fixed cell metrics. */
    static JList<PaletteRow> createSectionedResultList(final DefaultListModel<PaletteRow> model) {
        return createSectionedResultList(model, id -> false);
    }

    /** Creates the sectioned result list with non-selectable headers, pin state, and fixed cell metrics. */
    static JList<PaletteRow> createSectionedResultList(
            final DefaultListModel<PaletteRow> model, final Predicate<String> isPinned) {
        final JList<PaletteRow> result = new JList<>(model);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        result.setSelectionModel(new SelectableRowSelectionModel(model));
        result.setCellRenderer(new SectionedRowRenderer(isPinned));
        result.setFocusable(false);
        result.setFixedCellHeight(ROW_HEIGHT);
        // Preserve the fixed-width invariant so BasicListUI never measures offscreen HTML cells.
        result.setFixedCellWidth(1);
        return result;
    }

    /** Shows the palette, or brings it to the front when already open. No-op headless. */
    void show() {
        if (dialog == null || disposed) {
            return;
        }
        entries = CommandCatalog.entries(context, entityIndex);
        refreshLocalizedChrome();
        if (!showing) {
            hideErrorBanner();
            closeOnFocusLossArmed = false;
            input.setText("");
            clearInputButton.setVisible(false);
            populateRows(null);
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

    /** Refreshes the categorized list when asynchronous history finishes loading while open. */
    void refreshFromHistory() {
        if (!showing || dialog == null || disposed) {
            return;
        }
        if (CommandMatcher.normalize(input.getText()).isEmpty()) {
            final CommandMatcher.Entry current = selectedEntry();
            populateRows(current != null ? current.id() : null);
            relayout();
        }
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
        closeOnFocusLossArmed = false;
        if (layoutTimer != null) {
            layoutTimer.stop();
        }
        if (dialog != null) {
            dialog.setVisible(false);
        }
    }

    /** Disposes the window for good; called on plugin disable/shutdown. */
    void dispose() {
        disposed = true;
        showing = false;
        closeOnFocusLossArmed = false;
        if (layoutTimer != null) {
            layoutTimer.stop();
        }
        if (dialog != null) {
            dialog.dispose();
        }
        pendingExecution.complete(null);
    }

    /** Clears the search input, restores focus to {@link HintField}, and shows categorized rows. */
    void clearQuery() {
        if (input == null) {
            return;
        }
        input.setText("");
        input.requestFocusInWindow();
        // Relayout immediately on explicit clear so there is no debounce lag.
        if (layoutTimer != null) {
            layoutTimer.stop();
        }
        relayout();
    }

    /** Displays the inline error banner with {@code message} and updates layout. */
    void showErrorBanner(final String message) {
        if (errorBanner == null || errorLabel == null) {
            return;
        }
        closeOnFocusLossArmed = false;
        errorLabel.setText(message);
        errorLabel.setToolTipText(message);
        errorBanner.setVisible(true);
        if (showing) {
            relayout();
        }
    }

    void hideErrorBanner() {
        if (errorBanner == null || errorLabel == null) {
            return;
        }
        errorLabel.setText("");
        errorLabel.setToolTipText(null);
        errorBanner.setVisible(false);
    }

    private void refreshLocalizedChrome() {
        emptyTitleLabel.setText(text("palette.empty.title", "No matching commands"));
        emptyHintLabel.setText(text("palette.empty.hint", "Try a different keyword or clear the search."));
        clearQueryButton.setText(text("palette.action.clear", "Clear Query"));
        clearInputButton.setToolTipText(text("palette.action.clear-input.tooltip", "Clear search"));
        dismissErrorButton.setToolTipText(text("palette.action.dismiss.tooltip", "Dismiss"));
        footerHintsLabel.setText(
                text("palette.footer.hints", "Enter to run · Tab to complete · Alt+P to pin · Esc to close"));
    }

    private void installKeys() {
        final JComponent component = input;
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "escape");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "execute");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0), "complete");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "selectNext");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "selectPrevious");
        component
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK), "selectPrevious");
        component
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_P, InputEvent.ALT_DOWN_MASK), "togglePin");

        component.getActionMap().put("escape", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!input.getText().isEmpty()) {
                    clearQuery();
                } else {
                    close();
                }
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
        component.getActionMap().put("togglePin", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                togglePinSelection();
            }
        });
    }

    private void onQueryChanged() {
        clearInputButton.setVisible(!input.getText().isEmpty());
        populateRows(null);
        updateGhost();
        // pack() resizes the native window, which under Wine/Proton costs a
        // synchronous X11 round trip; debounce so typing never pays it per key.
        if (layoutTimer != null) {
            layoutTimer.restart();
        }
    }

    private void populateRows(final String preferredEntryId) {
        final String query = input.getText();
        final List<PaletteRow> rows = PaletteRow.buildRows(
                query,
                entries,
                pinnedStore.snapshot(),
                recentStore.snapshot(),
                text("palette.section.pinned", "Pinned"),
                text("palette.section.recent", "Recent"),
                text("palette.section.all", "All Commands"));
        model.clear();
        model.addAll(rows);

        int selection = -1;
        if (preferredEntryId != null) {
            for (int i = 0; i < model.getSize(); i++) {
                final PaletteRow row = model.getElementAt(i);
                if (row instanceof PaletteRow.Item item
                        && item.match().entry().id().equals(preferredEntryId)) {
                    selection = i;
                    break;
                }
            }
        }
        if (selection < 0) {
            selection = PaletteRow.firstSelectableIndex(model);
        }
        if (selection >= 0) {
            list.setSelectedIndex(selection);
            // If selecting the first item right under a top section header, keep the header visible.
            list.ensureIndexIsVisible(selection == 1 && !model.getElementAt(0).isSelectable() ? 0 : selection);
        } else {
            list.clearSelection();
        }
        clearQueryButton.setVisible(!query.isEmpty());
        centerLayout.show(centerPanel, model.isEmpty() ? CARD_EMPTY : CARD_LIST);
        updateFooter();
    }

    private void relayout() {
        if (!showing || dialog == null || disposed) {
            return;
        }
        final int centerHeight;
        if (model.isEmpty()) {
            centerLayout.show(centerPanel, CARD_EMPTY);
            centerHeight = EMPTY_STATE_HEIGHT;
            centerPanel.setPreferredSize(new Dimension(DIALOG_WIDTH - 2, centerHeight));
        } else {
            centerLayout.show(centerPanel, CARD_LIST);
            final int visibleRows = Math.min(model.getSize(), MAX_VISIBLE_ROWS);
            list.setVisibleRowCount(visibleRows);
            centerHeight = visibleRows * ROW_HEIGHT + listScroll.getInsets().top + listScroll.getInsets().bottom;
            listScroll.setPreferredSize(new Dimension(DIALOG_WIDTH - 2, centerHeight));
            centerPanel.setPreferredSize(new Dimension(DIALOG_WIDTH - 2, centerHeight));
        }
        dialog.pack();
        dialog.setSize(Math.max(dialog.getWidth(), DIALOG_WIDTH), dialog.getHeight());
    }

    void moveSelection(final int delta) {
        final int next = PaletteRow.nextSelectableIndex(model, list.getSelectedIndex(), delta);
        if (next < 0) {
            return;
        }
        list.setSelectedIndex(next);
        if (next == 1 && !model.getElementAt(0).isSelectable()) {
            list.ensureIndexIsVisible(0);
        } else {
            list.ensureIndexIsVisible(next);
        }
        updateFooter();
    }

    /** Toggles the pinned favorite state of the currently selected row. */
    void togglePinSelection() {
        final CommandMatcher.Entry entry = selectedEntry();
        if (entry == null) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        pinnedStore.toggle(entry.id());
        populateRows(entry.id());
        updateGhost();
        relayout();
        list.repaint();
    }

    /** Accepts the ghost suffix (or the top match's name) as the new query. */
    private void acceptCompletion() {
        final CommandMatcher.Match top = topMatch();
        if (top == null) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        final String query = input.getText();
        final String completion = CommandMatcher.completion(query, top);
        input.setText(completion != null ? completion : top.entry().name());
        input.setCaretPosition(input.getText().length());
    }

    CompletableFuture<Void> executeSelection() {
        CommandMatcher.Entry entry = selectedEntry();
        if (entry == null) {
            entry = exactIdMatch(input.getText());
        }
        if (entry == null) {
            Toolkit.getDefaultToolkit().beep();
            return CompletableFuture.completedFuture(null);
        }
        // Verify service availability before closing the palette so unavailable services
        // never cause a silent close.
        if (entry.kind() == CommandMatcher.Kind.COMMAND) {
            if (availableCommandService() == null) {
                logger.warn("Command Palette cannot run " + entry.id() + ": Editor commands unavailable");
                showErrorBanner(format(
                        "palette.error.command-service-unavailable",
                        "Could not run {0}: Editor command service is unavailable.",
                        entry.name()));
                return CompletableFuture.completedFuture(null);
            }
        } else if (entry.kind() == CommandMatcher.Kind.ACTION) {
            if (availableActionCatalog() == null) {
                logger.warn("Command Palette cannot run action " + entry.id() + ": action catalog unavailable");
                showErrorBanner(format(
                        "palette.error.action-service-unavailable",
                        "Could not run {0}: action catalog service is unavailable.",
                        entry.name()));
                return CompletableFuture.completedFuture(null);
            }
        } else if (entry.kind() == CommandMatcher.Kind.MODEL_ENTITY) {
            if (availableModelSelectionService() == null) {
                logger.warn(
                        "Command Palette cannot select entity " + entry.id() + ": model selection service unavailable");
                showErrorBanner(format(
                        "palette.error.selection-service-unavailable",
                        "Could not select {0}: model selection service is unavailable.",
                        entry.name()));
                return CompletableFuture.completedFuture(null);
            }
        } else {
            if (availableRecentFileService() == null) {
                logger.warn("Command Palette cannot open project " + entry.id() + ": recent file service unavailable");
                showErrorBanner(format(
                        "palette.error.project-service-unavailable",
                        "Could not open {0}: recent file service is unavailable.",
                        entry.name()));
                return CompletableFuture.completedFuture(null);
            }
        }

        final CommandMatcher.Entry chosen = entry;
        final String savedQuery = input.getText();
        hideErrorBanner();
        close();
        final CompletableFuture<Void> completion = new CompletableFuture<>();
        pendingExecution = completion;
        // Fire after the palette is hidden so a modal native dialog raised by the command
        // never races with the closing window's focus-loss listener.
        SwingUtilities.invokeLater(() -> executeAfterHide(chosen, savedQuery, completion));
        return completion;
    }

    private void executeAfterHide(
            final CommandMatcher.Entry entry, final String savedQuery, final CompletableFuture<Void> completion) {
        try {
            if (disposed) {
                return;
            }
            final String error =
                    switch (entry.kind()) {
                        case COMMAND -> executeCommand(entry);
                        case ACTION -> invokeAction(entry);
                        case PROJECT -> openProject(entry);
                        case MODEL_ENTITY -> selectModelEntity(entry);
                    };
            if (error == null) {
                recentStore.record(entry.id());
            } else {
                reopenWithError(savedQuery, entry.id(), error);
            }
        } finally {
            completion.complete(null);
        }
    }

    private String executeCommand(final CommandMatcher.Entry entry) {
        final EditorCommand command = entry.command();
        final EditorCommandService service = availableCommandService();
        if (service == null) {
            logger.warn("Command Palette cannot run " + command.id() + ": Editor commands unavailable");
            return format(
                    "palette.error.command-service-unavailable",
                    "Could not run {0}: Editor command service is unavailable.",
                    entry.name());
        }
        final EditorCommandResult result;
        try {
            result = service.execute(command);
        } catch (RuntimeException failure) {
            logger.warn("Command Palette command " + command.id() + " threw: " + failure.getMessage());
            return format(
                    "palette.error.command-failed",
                    "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                    entry.name());
        }
        if (result == null) {
            logger.warn("Command Palette command " + command.id() + " returned null result");
            return format(
                    "palette.error.command-failed",
                    "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                    entry.name());
        }
        if (result.executed()) {
            return null;
        }
        logger.warn("Command Palette command " + command.id() + " was not executed: " + result.status());
        return formatCommandError(entry.name(), result.status());
    }

    private String invokeAction(final CommandMatcher.Entry entry) {
        final ActionCatalogService catalog = availableActionCatalog();
        if (catalog == null) {
            logger.warn("Command Palette cannot run action " + entry.id() + ": action catalog unavailable");
            return format(
                    "palette.error.action-service-unavailable",
                    "Could not run {0}: action catalog service is unavailable.",
                    entry.name());
        }
        try {
            catalog.invoke(entry.pluginId(), entry.id());
            return null;
        } catch (RuntimeException failure) {
            final String detail = failure.getMessage();
            logger.warn("Command Palette action " + entry.id() + " was not invoked: " + detail);
            if (detail == null || detail.isBlank()) {
                return format(
                        "palette.error.action-failed-generic",
                        "Could not run {0}: the action failed unexpectedly.",
                        entry.name());
            }
            return format("palette.error.action-failed", "Could not run {0}: {1}", entry.name(), detail);
        }
    }

    private String openProject(final CommandMatcher.Entry entry) {
        final RecentFileService service = availableRecentFileService();
        if (service == null) {
            logger.warn("Command Palette cannot open project " + entry.id() + ": recent file service unavailable");
            return format(
                    "palette.error.project-service-unavailable",
                    "Could not open {0}: recent file service is unavailable.",
                    entry.name());
        }
        try {
            if (service.open(entry.recentFileId())) {
                return null;
            }
            logger.warn("Command Palette could not open recent project " + entry.id());
            return format(
                    "palette.error.project-open-failed",
                    "Could not open {0}: the project is no longer available.",
                    entry.name());
        } catch (RuntimeException failure) {
            logger.warn("Command Palette open project " + entry.id() + " threw: " + failure.getMessage());
            return format(
                    "palette.error.project-open-failed",
                    "Could not open {0}: the project is no longer available.",
                    entry.name());
        }
    }

    private String selectModelEntity(final CommandMatcher.Entry entry) {
        final ModelSelectionService service = availableModelSelectionService();
        if (service == null) {
            logger.warn("Command Palette cannot select entity " + entry.id() + ": model selection service unavailable");
            return format(
                    "palette.error.selection-service-unavailable",
                    "Could not select {0}: model selection service is unavailable.",
                    entry.name());
        }
        final ModelSelectionResult result;
        try {
            if (entry.entityKind() == CommandMatcher.EntityKind.PARAMETER) {
                result = service.selectParameter(entry.parameterId());
            } else {
                result = service.selectObject(entry.objectReference(), true);
            }
        } catch (RuntimeException failure) {
            logger.warn("Command Palette select entity " + entry.id() + " threw: " + failure.getMessage());
            return format(
                    "palette.error.entity-unavailable",
                    "Could not select {0}: selection is currently unavailable.",
                    entry.name());
        }
        if (result == null || result.status() == null) {
            logger.warn("Command Palette select entity " + entry.id() + " returned null result");
            return format(
                    "palette.error.entity-unavailable",
                    "Could not select {0}: selection is currently unavailable.",
                    entry.name());
        }
        return switch (result.status()) {
            case SELECTED, SELECTED_AND_FOCUSED, DEGRADED_PALETTE_SHOWN -> null;
            case NOT_FOUND -> {
                entityIndex.invalidate();
                logger.warn("Command Palette entity not found: " + entry.id());
                yield format(
                        "palette.error.entity-not-found",
                        "Could not select {0}: the entity no longer exists in the active model.",
                        entry.name());
            }
            case DENIED -> {
                logger.warn("Command Palette entity selection denied: " + entry.id());
                yield format(
                        "palette.error.entity-permission-denied",
                        "Could not select {0}: permission was denied.",
                        entry.name());
            }
            case UNAVAILABLE -> {
                logger.warn("Command Palette entity selection unavailable: " + entry.id());
                yield format(
                        "palette.error.entity-unavailable",
                        "Could not select {0}: selection is currently unavailable.",
                        entry.name());
            }
        };
    }

    private void reopenWithError(final String savedQuery, final String preferredEntryId, final String errorMessage) {
        if (dialog == null || disposed) {
            return;
        }
        entries = CommandCatalog.entries(context, entityIndex);
        refreshLocalizedChrome();
        input.setText(savedQuery != null ? savedQuery : "");
        clearInputButton.setVisible(!input.getText().isEmpty());
        populateRows(preferredEntryId);
        showErrorBanner(errorMessage);
        closeOnFocusLossArmed = false;
        showing = true;
        relayout();
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);
        dialog.toFront();
        input.requestFocusInWindow();
        updateGhost();
    }

    private String formatCommandError(final String name, final EditorCommandResult.Status status) {
        return switch (status) {
            case UNAVAILABLE ->
                format(
                        "palette.error.command-unavailable",
                        "Could not run {0}: the command is currently unavailable.",
                        name);
            case INVALID_STATE ->
                format(
                        "palette.error.command-invalid-state",
                        "Could not run {0}: the current editor state does not allow this command.",
                        name);
            case UNSUPPORTED_VERSION ->
                format(
                        "palette.error.command-unsupported-version",
                        "Could not run {0}: not supported by this Cubism Editor version.",
                        name);
            case PERMISSION_DENIED ->
                format("palette.error.command-permission-denied", "Could not run {0}: permission was denied.", name);
            case REJECTED ->
                format("palette.error.command-rejected", "Could not run {0}: the command request was rejected.", name);
            case FAILED, EXECUTED ->
                format(
                        "palette.error.command-failed",
                        "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                        name);
        };
    }

    private EditorCommandService availableCommandService() {
        return context.services()
                .find(EditorCommandService.class)
                .filter(EditorCommandService::isAvailable)
                .orElse(null);
    }

    private ActionCatalogService availableActionCatalog() {
        return context.services()
                .find(ActionCatalogService.class)
                .filter(ActionCatalogService::isAvailable)
                .orElse(null);
    }

    private RecentFileService availableRecentFileService() {
        return context.services()
                .find(RecentFileService.class)
                .filter(RecentFileService::isAvailable)
                .orElse(null);
    }

    private ModelSelectionService availableModelSelectionService() {
        return context.services()
                .find(ModelSelectionService.class)
                .filter(ModelSelectionService::isAvailable)
                .orElse(null);
    }

    CommandMatcher.Entry selectedEntry() {
        final int index = list.getSelectedIndex();
        if (index >= 0 && index < model.getSize()) {
            final PaletteRow row = model.getElementAt(index);
            if (row instanceof PaletteRow.Item item) {
                return item.match().entry();
            }
        }
        final CommandMatcher.Match top = topMatch();
        return top != null ? top.entry() : null;
    }

    private CommandMatcher.Match topMatch() {
        final int first = PaletteRow.firstSelectableIndex(model);
        if (first >= 0 && model.getElementAt(first) instanceof PaletteRow.Item item) {
            return item.match();
        }
        return null;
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

    private void updateGhost() {
        final String query = input.getText();
        String ghost = null;
        final CommandMatcher.Match top = topMatch();
        if (!query.isEmpty() && top != null) {
            final String completion = CommandMatcher.completion(query, top);
            if (completion != null && completion.length() > query.length()) {
                ghost = completion.substring(query.length());
            }
        }
        input.setGhost(ghost);
    }

    private void updateFooter() {
        if (footerSelectionLabel == null) {
            return;
        }
        final CommandMatcher.Entry entry = selectedEntry();
        if (entry == null) {
            footerSelectionLabel.setText(" ");
            return;
        }
        final String source;
        if (entry.kind() == CommandMatcher.Kind.COMMAND) {
            source = text("palette.source.command", "Editor Command");
        } else if (entry.kind() == CommandMatcher.Kind.PROJECT) {
            source = CommandCatalog.isAnimationProject(entry)
                    ? text("palette.source.project.animation", "Recent Animation")
                    : text("palette.source.project.model", "Recent Model");
        } else if (entry.kind() == CommandMatcher.Kind.MODEL_ENTITY) {
            source = entitySourceLabel(entry.entityKind());
        } else if (CommandCatalog.SHELL_PLUGIN_ID.equals(entry.pluginId())) {
            source = text("palette.source.shell", "Core Shell");
        } else {
            source = text("palette.source.action", "Plugin Action");
        }
        footerSelectionLabel.setText(source + " · " + entry.secondaryText());
    }

    private String entitySourceLabel(final CommandMatcher.EntityKind kind) {
        if (kind == null) {
            return text("palette.source.entity.art-mesh", "ArtMesh");
        }
        return switch (kind) {
            case ART_MESH -> text("palette.source.entity.art-mesh", "ArtMesh");
            case WARP_DEFORMER -> text("palette.source.entity.warp-deformer", "Warp Deformer");
            case ROTATION_DEFORMER -> text("palette.source.entity.rotation-deformer", "Rotation Deformer");
            case PART -> text("palette.source.entity.part", "Part");
            case PARAMETER -> text("palette.source.entity.parameter", "Parameter");
        };
    }

    private String text(final String key, final String fallback) {
        return context.localization().text(key, fallback);
    }

    private String format(final String key, final String fallbackPattern, final Object... arguments) {
        final PluginLocalization loc = context.localization();
        if (loc.isAvailable() && loc.contains(key)) {
            try {
                return loc.format(key, arguments);
            } catch (RuntimeException ignored) {
                // Fall back to MessageFormat with the English pattern.
            }
        }
        return MessageFormat.format(fallbackPattern, arguments);
    }

    private static JButton createInlineIconButton(final String glyph, final Color normalFg, final Color hoverFg) {
        final JButton button = new JButton(glyph);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setFocusable(false);
        button.setOpaque(false);
        button.setForeground(normalFg);
        button.setMargin(new Insets(0, 4, 0, 4));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(final MouseEvent event) {
                button.setForeground(hoverFg);
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                button.setForeground(normalFg);
            }
        });
        return button;
    }

    private static Color color(final String key, final Color fallback) {
        final Color value = UIManager.getColor(key);
        return value != null ? value : fallback;
    }

    // Package-private accessors for tests and visual verification
    JDialog dialog() {
        return dialog;
    }

    JTextField inputField() {
        return input;
    }

    JList<PaletteRow> resultList() {
        return list;
    }

    DefaultListModel<PaletteRow> listModel() {
        return model;
    }

    JPanel errorBanner() {
        return errorBanner;
    }

    String errorMessage() {
        return errorLabel != null ? errorLabel.getText() : "";
    }

    JButton dismissErrorButton() {
        return dismissErrorButton;
    }

    JPanel emptyStatePanel() {
        return emptyStatePanel;
    }

    JButton clearQueryButton() {
        return clearQueryButton;
    }

    JButton clearInputButton() {
        return clearInputButton;
    }

    String footerSelectionText() {
        return footerSelectionLabel != null ? footerSelectionLabel.getText() : "";
    }

    String footerHintsText() {
        return footerHintsLabel != null ? footerHintsLabel.getText() : "";
    }

    /** Prevents mouse presses or programmatic selection intervals from landing on section headers. */
    private static final class SelectableRowSelectionModel extends DefaultListSelectionModel {

        private final DefaultListModel<PaletteRow> model;

        SelectableRowSelectionModel(final DefaultListModel<PaletteRow> model) {
            this.model = model;
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        }

        @Override
        public void setSelectionInterval(final int index0, final int index1) {
            if (index1 >= 0
                    && index1 < model.getSize()
                    && !model.getElementAt(index1).isSelectable()) {
                return;
            }
            super.setSelectionInterval(index0, index1);
        }

        @Override
        public void addSelectionInterval(final int index0, final int index1) {
            if (index1 >= 0
                    && index1 < model.getSize()
                    && !model.getElementAt(index1).isSelectable()) {
                return;
            }
            super.addSelectionInterval(index0, index1);
        }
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
            final Color listBg = color("List.background", Color.WHITE);
            final Color listFg = color("List.foreground", Color.BLACK);
            graphics.setColor(PaletteColors.secondaryForeground(listBg, listFg, false));
            graphics.setFont(getFont());
            graphics.drawString(hint, x, y);
        }
    }

    /**
     * Row renderer for flat {@link CommandMatcher.Match} lists: localized name on the left,
     * command id right-aligned, using {@code List.selectionForeground} on selected rows and
     * contrast-verified highlight tokens across dark and light themes.
     */
    static final class MatchRenderer extends JPanel implements ListCellRenderer<CommandMatcher.Match> {

        private final JLabel pinIndicator = new JLabel();
        private final JLabel name = new JLabel();
        private final JLabel id = new JLabel();
        private final Component shortcutSpacer = Box.createHorizontalStrut(8);
        private final JLabel shortcutBadge = new JLabel();

        MatchRenderer() {
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            setOpaque(true);
            pinIndicator.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
            pinIndicator.setVisible(false);
            id.setHorizontalAlignment(JLabel.RIGHT);
            final Font idFont =
                    id.getFont().deriveFont(Math.max(10f, id.getFont().getSize() - 1f));
            id.setFont(idFont);
            shortcutBadge.setHorizontalAlignment(SwingConstants.CENTER);
            shortcutBadge.setOpaque(true);
            shortcutBadge.setFont(idFont.deriveFont(Font.BOLD, Math.max(10f, idFont.getSize() - 1f)));
            shortcutBadge.setVisible(false);
            shortcutSpacer.setVisible(false);
            add(pinIndicator);
            add(name);
            add(Box.createHorizontalGlue());
            add(Box.createHorizontalStrut(12));
            add(id);
            add(shortcutSpacer);
            add(shortcutBadge);
            setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends CommandMatcher.Match> list,
                final CommandMatcher.Match value,
                final int index,
                final boolean selected,
                final boolean focused) {
            applyMatch(value, selected, false);
            return this;
        }

        void applyMatch(final CommandMatcher.Match value, final boolean selected) {
            applyMatch(value, selected, false);
        }

        void applyMatch(final CommandMatcher.Match value, final boolean selected, final boolean pinned) {
            final Color background = selected
                    ? color("List.selectionBackground", new Color(0x2563EB))
                    : color("List.background", Color.WHITE);
            final Color foreground =
                    selected ? color("List.selectionForeground", Color.WHITE) : color("List.foreground", Color.BLACK);
            final Color secondary = PaletteColors.secondaryForeground(background, foreground, selected);
            final Color highlight = PaletteColors.highlightColor(background, foreground, selected);
            final String highlightHex = PaletteColors.toHex(highlight);

            setBackground(background);
            pinIndicator.setVisible(pinned);
            pinIndicator.setIcon(pinned ? new PinIcon(highlight) : null);
            name.setForeground(foreground);
            id.setForeground(secondary);
            name.setText(markup(value.entry().name(), value.nameHits(), highlightHex));
            id.setText(markup(value.entry().secondaryText(), value.idHits(), highlightHex));

            final String shortcut = value.entry().shortcut();
            final boolean hasShortcut = shortcut != null && !shortcut.isBlank();
            shortcutSpacer.setVisible(hasShortcut);
            shortcutBadge.setVisible(hasShortcut);
            if (hasShortcut) {
                final Color badgeBg = PaletteColors.badgeBackground(background, foreground, selected);
                final Color badgeBorder = PaletteColors.badgeBorder(background, foreground, selected);
                final Color badgeFg = PaletteColors.badgeForeground(badgeBg, foreground, selected);
                shortcutBadge.setBackground(badgeBg);
                shortcutBadge.setForeground(badgeFg);
                shortcutBadge.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(badgeBorder, 1), BorderFactory.createEmptyBorder(1, 5, 1, 5)));
                shortcutBadge.setText(shortcut);
            } else {
                shortcutBadge.setText("");
            }
        }

        Color renderedNameForeground() {
            return name.getForeground();
        }

        Color renderedBackground() {
            return getBackground();
        }

        String renderedNameText() {
            return name.getText();
        }

        boolean isPinIndicatorVisible() {
            return pinIndicator.isVisible();
        }

        boolean isShortcutBadgeVisible() {
            return shortcutBadge.isVisible();
        }

        String renderedShortcutText() {
            return shortcutBadge.getText();
        }

        Color renderedShortcutForeground() {
            return shortcutBadge.getForeground();
        }

        Color renderedShortcutBackground() {
            return shortcutBadge.getBackground();
        }

        /**
         * Wraps matched characters in a bold, contrast-verified font tag. Normal text carries
         * no color tag so it keeps the label foreground.
         */
        static String markup(final String text, final int[] hits, final String highlightHex) {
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

    /** Renders both non-selectable section headers and selectable command/action rows. */
    private static final class SectionedRowRenderer implements ListCellRenderer<PaletteRow> {

        private final MatchRenderer itemRenderer = new MatchRenderer();
        private final JPanel headerPanel = new JPanel(new BorderLayout());
        private final JLabel headerLabel = new JLabel();
        private final Predicate<String> isPinned;

        SectionedRowRenderer(final Predicate<String> isPinned) {
            this.isPinned = isPinned != null ? isPinned : id -> false;
            headerPanel.setOpaque(true);
            headerPanel.setBorder(BorderFactory.createEmptyBorder(6, 12, 2, 12));
            headerLabel.setFont(headerLabel
                    .getFont()
                    .deriveFont(Font.BOLD, Math.max(10f, headerLabel.getFont().getSize() - 2f)));
            headerPanel.add(headerLabel, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends PaletteRow> list,
                final PaletteRow value,
                final int index,
                final boolean selected,
                final boolean focused) {
            if (value instanceof PaletteRow.Header header) {
                final Color background = color("List.background", Color.WHITE);
                final Color foreground = color("List.foreground", Color.BLACK);
                headerPanel.setBackground(background);
                headerLabel.setForeground(PaletteColors.sectionHeaderForeground(background, foreground));
                headerLabel.setText(header.title().toUpperCase(Locale.ROOT));
                return headerPanel;
            }
            if (value instanceof PaletteRow.Item item) {
                itemRenderer.applyMatch(
                        item.match(),
                        selected,
                        isPinned.test(item.match().entry().id()));
                return itemRenderer;
            }
            return headerPanel;
        }
    }

    /** Crisp 12x12 vector pin icon for pinned command rows. */
    private static final class PinIcon implements Icon {
        private final Color color;

        PinIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                // Pin head
                g2.fillRoundRect(x + 3, y + 1, 6, 3, 2, 2);
                // Pin collar
                g2.fillRect(x + 4, y + 4, 4, 2);
                g2.drawLine(x + 2, y + 6, x + 10, y + 6);
                // Pin needle
                g2.drawLine(x + 6, y + 6, x + 6, y + 11);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 12;
        }

        @Override
        public int getIconHeight() {
            return 12;
        }
    }

    /** Crisp 14x14 vector magnifying glass icon (avoids platform emoji font inconsistencies). */
    private static final class SearchIcon implements Icon {
        private final Color color;

        SearchIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawOval(x + 1, y + 1, 8, 8);
                g2.drawLine(x + 8, y + 8, x + 12, y + 12);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }

    /** Crisp 14x14 vector warning triangle icon for the inline error banner. */
    private static final class WarningIcon implements Icon {
        private final Color color;

        WarningIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                final int[] xs = {x + 7, x + 13, x + 1};
                final int[] ys = {y + 1, y + 12, y + 12};
                g2.drawPolygon(xs, ys, 3);
                g2.drawLine(x + 7, y + 5, x + 7, y + 8);
                g2.fillOval(x + 6, y + 9, 2, 2);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }
}
