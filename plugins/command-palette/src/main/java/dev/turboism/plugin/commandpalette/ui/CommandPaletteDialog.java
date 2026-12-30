package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandCatalog;
import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.plugin.commandpalette.domain.ModelEntityIndex;
import dev.turboism.plugin.commandpalette.domain.PinnedCommandStore;
import dev.turboism.plugin.commandpalette.domain.RecentCommandStore;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;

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
 * <p>All methods run on the EDT; the plugin dispatches here through
 * {@code UiScheduler}.
 */
public final class CommandPaletteDialog {

    /** Maximum number of visible result rows before scrolling. */
    public static final int MAX_VISIBLE_ROWS = 10;
    /** Fixed row height in pixels for each palette item. */
    public static final int ROW_HEIGHT = 28;

    private static final int DIALOG_WIDTH = 580;
    private static final int EMPTY_STATE_HEIGHT = 128;
    private static final int FIELD_FONT_INCREMENT = 1;
    private static final String CARD_LIST = "list";
    private static final String CARD_EMPTY = "empty";

    private final PluginContext context;
    private final RecentCommandStore recentStore;
    private final PinnedCommandStore pinnedStore;
    private final ModelEntityIndex entityIndex;
    private final PaletteCatalogLoader catalogLoader;
    private final PaletteEntryExecutor executor;
    private final java.util.function.Supplier<String> hintText;
    private final JDialog dialog;
    private final PaletteDialogWidgets.HintField input;
    private final JButton clearInputButton;
    private final JPanel errorBanner;
    private final JLabel errorLabel;
    private final JButton dismissErrorButton;
    private final CardLayout centerLayout;
    private final JPanel centerPanel;
    private final PaletteListModel model;
    private final JList<PaletteRow> list;
    private final JScrollPane listScroll;
    private final JPanel emptyStatePanel;
    private final JLabel emptyTitleLabel;
    private final JLabel emptyHintLabel;
    private final JButton clearQueryButton;
    private final JLabel footerSelectionLabel;
    private final JLabel footerHintsLabel;
    private final JPopupMenu rowContextMenu;
    private final JMenuItem configureShortcutMenuItem;
    private final PaletteRelayoutController relayoutController;
    private List<CommandMatcher.Entry> entries = List.of();
    private List<CommandMatcher.Entry> workspaceEntries = List.of();
    private long workspaceRefreshGeneration;
    private boolean showing;
    private boolean disposed;
    private boolean closeOnFocusLossArmed;
    private boolean contextMenuOpen;
    private CompletableFuture<Void> pendingExecution = CompletableFuture.completedFuture(null);

    /**
     * Creates a command palette dialog using default recent and pinned stores.
     *
     * @param context plugin context
     * @param hintText localized search field placeholder supplier
     */
    public CommandPaletteDialog(final PluginContext context, final java.util.function.Supplier<String> hintText) {
        this(
                context,
                new RecentCommandStore(context.storage(), context.logger()),
                new PinnedCommandStore(context.storage(), context.logger()),
                hintText);
    }

    /**
     * Creates a command palette dialog with a custom recent-command store.
     *
     * @param context plugin context
     * @param recentStore recent command history store
     * @param hintText localized search field placeholder supplier
     */
    public CommandPaletteDialog(
            final PluginContext context,
            final RecentCommandStore recentStore,
            final java.util.function.Supplier<String> hintText) {
        this(context, recentStore, new PinnedCommandStore(context.storage(), context.logger()), hintText);
    }

    /**
     * Creates a command palette dialog with custom recent and pinned stores.
     *
     * @param context plugin context
     * @param recentStore recent command history store
     * @param pinnedStore pinned command store
     * @param hintText localized search field placeholder supplier
     */
    public CommandPaletteDialog(
            final PluginContext context,
            final RecentCommandStore recentStore,
            final PinnedCommandStore pinnedStore,
            final java.util.function.Supplier<String> hintText) {
        this(context, recentStore, pinnedStore, new ModelEntityIndex(), hintText);
    }

    /**
     * Creates a command palette dialog with explicit stores and model-entity index.
     *
     * @param context plugin context
     * @param recentStore recent command history store
     * @param pinnedStore pinned command store
     * @param entityIndex lazy model entity cache
     * @param hintText localized search field placeholder supplier
     */
    public CommandPaletteDialog(
            final PluginContext context,
            final RecentCommandStore recentStore,
            final PinnedCommandStore pinnedStore,
            final ModelEntityIndex entityIndex,
            final java.util.function.Supplier<String> hintText) {
        this.context = Objects.requireNonNull(context, "context");
        this.recentStore = Objects.requireNonNull(recentStore, "recentStore");
        this.pinnedStore = Objects.requireNonNull(pinnedStore, "pinnedStore");
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex");
        this.catalogLoader = new PaletteCatalogLoader(this.context, this.entityIndex);
        this.executor = new PaletteEntryExecutor(this.context, this.entityIndex);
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
            rowContextMenu = null;
            configureShortcutMenuItem = null;
            relayoutController = null;
            return;
        }
        dialog.setUndecorated(true);

        final Color listBg = PaletteDialogWidgets.color("List.background", Color.WHITE);
        final Color listFg = PaletteDialogWidgets.color("List.foreground", Color.BLACK);
        final Color divider = PaletteColors.dividerColor(listBg, listFg);
        final Color mutedFg = PaletteColors.secondaryForeground(listBg, listFg, false);
        final Color inputBg = PaletteColors.isDark(listBg)
                ? PaletteColors.blend(Color.BLACK, listBg, 0.25)
                : PaletteDialogWidgets.color("TextField.background", listBg);
        final Color footerBg = PaletteColors.isDark(listBg)
                ? PaletteColors.blend(Color.BLACK, listBg, 0.14)
                : PaletteColors.blend(listFg, listBg, 0.04);

        // Search bar
        input = new PaletteDialogWidgets.HintField(hintText);
        clearInputButton = PaletteDialogWidgets.createInlineIconButton("×", mutedFg, listFg);
        clearInputButton.setToolTipText(text("palette.action.clear-input.tooltip", "Clear search"));
        clearInputButton.setVisible(false);
        clearInputButton.addActionListener(event -> clearQuery());
        final JPanel searchBar = PaletteDialogWidgets.buildSearchBar(
                input, clearInputButton, inputBg, listFg, mutedFg, divider, FIELD_FONT_INCREMENT);

        // Inline error banner (hidden by default)
        errorLabel = new JLabel();
        final Color bannerBg = PaletteColors.bannerBackground(listBg);
        final Color bannerAccent = PaletteColors.bannerAccent(listBg);
        final Color bannerFg = PaletteColors.bannerForeground(bannerBg, listFg);
        dismissErrorButton = PaletteDialogWidgets.createInlineIconButton("×", bannerFg, bannerFg);
        dismissErrorButton.setToolTipText(text("palette.action.dismiss.tooltip", "Dismiss"));
        dismissErrorButton.addActionListener(event -> {
            hideErrorBanner();
            if (showing && dialog.isFocused()) {
                closeOnFocusLossArmed = true;
            }
            relayout();
            input.requestFocusInWindow();
        });
        errorBanner = PaletteDialogWidgets.buildErrorBanner(
                errorLabel, dismissErrorButton, bannerBg, bannerAccent, bannerFg, divider);

        final JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        topPanel.setOpaque(false);
        searchBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        errorBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
        topPanel.add(searchBar);
        topPanel.add(errorBanner);

        // Result list
        model = new PaletteListModel();
        list = createSectionedResultList(model, pinnedStore::isPinned);
        list.setBackground(listBg);
        listScroll = new JScrollPane(list);
        listScroll.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        listScroll.setBackground(listBg);
        listScroll.getViewport().setBackground(listBg);
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        // Zero-match empty state
        emptyTitleLabel = new JLabel(text("palette.empty.title", "No matching commands"));
        emptyHintLabel = new JLabel(text("palette.empty.hint", "Try a different keyword or clear the search."));
        clearQueryButton = new JButton(text("palette.action.clear", "Clear Query"));
        clearQueryButton.addActionListener(event -> clearQuery());
        emptyStatePanel = PaletteDialogWidgets.buildEmptyStatePanel(
                emptyTitleLabel, emptyHintLabel, clearQueryButton, listBg, listFg, mutedFg);

        centerLayout = new CardLayout();
        centerPanel = new JPanel(centerLayout);
        centerPanel.setOpaque(true);
        centerPanel.setBackground(listBg);
        centerPanel.add(listScroll, CARD_LIST);
        centerPanel.add(emptyStatePanel, CARD_EMPTY);

        // Compact preview footer
        footerSelectionLabel = new JLabel();
        footerHintsLabel = new JLabel(text(
                "palette.footer.hints",
                "Enter run · Tab complete · @ entities · Alt+P pin · Alt+K shortcut · Esc close"));
        final JPanel footerBar =
                PaletteDialogWidgets.buildFooterBar(footerSelectionLabel, footerHintsLabel, footerBg, mutedFg, divider);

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

        relayoutController = new PaletteRelayoutController(
                dialog,
                errorBanner,
                centerLayout,
                centerPanel,
                model,
                list,
                listScroll,
                CARD_LIST,
                CARD_EMPTY,
                DIALOG_WIDTH,
                EMPTY_STATE_HEIGHT,
                MAX_VISIBLE_ROWS,
                ROW_HEIGHT);

        rowContextMenu = new JPopupMenu();
        configureShortcutMenuItem = new JMenuItem(text("palette.context.configure-shortcut", "Configure Shortcut..."));
        configureShortcutMenuItem.addActionListener(event -> configureShortcutSelection());
        rowContextMenu.add(configureShortcutMenuItem);
        PaletteDialogWidgets.onPopupVisibilityChange(rowContextMenu, visible -> contextMenuOpen = visible);

        installKeys();
        PaletteDialogWidgets.onDocumentChange(input.getDocument(), this::onQueryChanged);
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateFooter();
            }
        });
        PaletteDialogWidgets.installListMouseHandler(list, model, this::showRowContextMenu, this::executeSelection);
        dialog.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(final WindowEvent event) {
                if (showing && !errorBanner.isVisible()) {
                    closeOnFocusLossArmed = true;
                }
            }

            @Override
            public void windowLostFocus(final WindowEvent event) {
                if (showing && closeOnFocusLossArmed && !errorBanner.isVisible() && !contextMenuOpen) {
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
        return PaletteDialogWidgets.createResultList(model, ROW_HEIGHT);
    }

    /**
     * Creates the sectioned result list with non-selectable headers and fixed cell metrics.
     *
     * @param model sectioned palette row list model
     * @return configured result list component
     */
    public static JList<PaletteRow> createSectionedResultList(final ListModel<PaletteRow> model) {
        return createSectionedResultList(model, id -> false);
    }

    /**
     * Creates the sectioned result list with non-selectable headers, pin state, and fixed cell metrics.
     *
     * @param model sectioned palette row list model
     * @param isPinned predicate reporting whether an entry id is pinned
     * @return configured result list component
     */
    public static JList<PaletteRow> createSectionedResultList(
            final ListModel<PaletteRow> model, final Predicate<String> isPinned) {
        return PaletteDialogWidgets.createSectionedResultList(model, isPinned, ROW_HEIGHT);
    }

    /** Shows the palette, or brings it to the front when already open. No-op headless. */
    public void show() {
        if (dialog == null || disposed) {
            return;
        }
        loadInitialEntries();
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
        refreshWorkspacesAsync();
        input.requestFocusInWindow();
        updateGhost();
        scheduleEntityRefreshIfDirty();
    }

    /** Refreshes the categorized list when asynchronous history finishes loading while open. */
    public void refreshFromHistory() {
        if (!showing || dialog == null || disposed) {
            return;
        }
        if (CommandMatcher.normalize(input.getText()).isEmpty()) {
            final CommandMatcher.Entry current = selectedEntry();
            populateRows(current != null ? current.id() : null);
            relayout();
        }
    }

    /** Refreshes displayed shortcut badges when keybindings change while the palette is open. */
    public void refreshFromShortcuts() {
        if (!showing || dialog == null || disposed) {
            return;
        }
        loadInitialEntries();
        final CommandMatcher.Entry current = selectedEntry();
        populateRows(current != null ? current.id() : null);
        updateGhost();
        list.repaint();
        scheduleEntityRefreshIfDirty();
    }

    /** Refreshes workspace entries when the active workspace changes while the palette is open. */
    public void refreshFromWorkspace() {
        if (!showing || dialog == null || disposed) {
            return;
        }
        refreshWorkspacesAsync();
    }

    private void refreshWorkspacesAsync() {
        final long generation = ++workspaceRefreshGeneration;
        CommandCatalog.workspacesAsync(context).whenComplete((loaded, failure) -> {
            final List<CommandMatcher.Entry> resolved =
                    failure == null && loaded != null ? List.copyOf(loaded) : List.of();
            PaletteDialogWidgets.runOnEdt(() -> applyWorkspaceEntries(generation, resolved));
        });
    }

    private void applyWorkspaceEntries(final long generation, final List<CommandMatcher.Entry> loaded) {
        if (disposed || generation != workspaceRefreshGeneration) {
            return;
        }
        if (workspaceEntries.equals(loaded)) {
            return;
        }
        workspaceEntries = loaded;
        loadInitialEntries();
        if (showing) {
            final CommandMatcher.Entry current = selectedEntry();
            populateRows(current != null ? current.id() : null);
            updateGhost();
            relayout();
            list.repaint();
            scheduleEntityRefreshIfDirty();
        }
    }

    /**
     * Reports whether the palette window is currently on screen.
     *
     * @return {@code true} if visible
     */
    public boolean isShowing() {
        return showing && dialog != null && dialog.isShowing();
    }

    /** Toggles the palette: hides when showing, shows when hidden. */
    public void toggle() {
        if (isShowing()) {
            close();
        } else {
            show();
        }
    }

    /** Hides and releases the dialog; safe to call repeatedly. */
    public void close() {
        showing = false;
        closeOnFocusLossArmed = false;
        if (relayoutController != null) {
            relayoutController.reset();
        }
        if (dialog != null) {
            dialog.setVisible(false);
        }
    }

    /** Disposes the window for good; called on plugin disable/shutdown. */
    public void dispose() {
        disposed = true;
        showing = false;
        closeOnFocusLossArmed = false;
        if (relayoutController != null) {
            relayoutController.reset();
        }
        if (dialog != null) {
            dialog.dispose();
        }
        pendingExecution.complete(null);
    }

    /** Clears the search input, restores focus to {@code HintField}, and shows categorized rows. */
    public void clearQuery() {
        if (input == null) {
            return;
        }
        input.setText("");
        input.requestFocusInWindow();
        if (relayoutController != null) {
            relayoutController.cancelPending();
        }
        relayout();
    }

    /**
     * Displays the inline error banner with {@code message} and updates layout.
     *
     * @param message localized error message to display
     */
    public void showErrorBanner(final String message) {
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

    /** Hides and clears the inline error banner. */
    public void hideErrorBanner() {
        if (errorBanner == null || errorLabel == null) {
            return;
        }
        errorLabel.setText("");
        errorLabel.setToolTipText(null);
        errorBanner.setVisible(false);
    }

    private void refreshLocalizedChrome() {
        updateEmptyState(input.getText());
        clearQueryButton.setText(text("palette.action.clear", "Clear Query"));
        clearInputButton.setToolTipText(text("palette.action.clear-input.tooltip", "Clear search"));
        dismissErrorButton.setToolTipText(text("palette.action.dismiss.tooltip", "Dismiss"));
        footerHintsLabel.setText(text(
                "palette.footer.hints",
                "Enter run · Tab complete · @ entities · Alt+P pin · Alt+K shortcut · Esc close"));
        configureShortcutMenuItem.setText(text("palette.context.configure-shortcut", "Configure Shortcut..."));
    }

    private void updateEmptyState(final String query) {
        PaletteDialogWidgets.updateEmptyState(
                query, entityIndex.hasActiveModel(), emptyTitleLabel, emptyHintLabel, this::text);
    }

    private void installKeys() {
        PaletteDialogWidgets.installInputKeys(
                input,
                () -> {
                    if (!input.getText().isEmpty()) {
                        clearQuery();
                    } else {
                        close();
                    }
                },
                this::executeSelection,
                this::acceptCompletion,
                this::moveSelection,
                this::togglePinSelection,
                this::configureShortcutSelection);
    }

    private void loadInitialEntries() {
        entries = catalogLoader.loadInitialEntries(workspaceEntries);
    }

    private void scheduleEntityRefreshIfDirty() {
        catalogLoader.scheduleRefreshIfDirty(() -> showing && dialog != null && !disposed, merged -> {
            entries = merged;
            final CommandMatcher.Entry current = selectedEntry();
            populateRows(current != null ? current.id() : null);
            updateGhost();
            relayout();
            list.repaint();
        });
    }

    private void onQueryChanged() {
        clearInputButton.setVisible(!input.getText().isEmpty());
        populateRows(null);
        updateGhost();
        if (relayoutController != null) {
            relayoutController.requestRelayout(() -> showing && dialog != null && !disposed);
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
        model.replaceAll(rows);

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
        if (model.isEmpty()) {
            updateEmptyState(query);
        }
        centerLayout.show(centerPanel, model.isEmpty() ? CARD_EMPTY : CARD_LIST);
        updateFooter();
    }

    private void relayout() {
        if (relayoutController != null) {
            relayoutController.relayout(showing && dialog != null && !disposed);
        }
    }

    int packCountForTest() {
        return relayoutController != null ? relayoutController.packCountForTest() : 0;
    }

    /**
     * Moves the list selection by {@code delta} selectable rows, wrapping across section headers.
     *
     * @param delta signed row offset ({@code +1} or {@code -1})
     */
    public void moveSelection(final int delta) {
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
    public void togglePinSelection() {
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

    /**
     * Opens the Keybindings window targeting the currently selected command or plugin action.
     *
     * @return {@code true} if the Keybindings window opened
     */
    public boolean configureShortcutSelection() {
        return configureShortcut(selectedEntry());
    }

    /**
     * Opens the Keybindings window targeting {@code entry}.
     *
     * @param entry target palette entry
     * @return {@code true} if the Keybindings window opened
     */
    public boolean configureShortcut(final CommandMatcher.Entry entry) {
        if (!CommandCatalog.supportsKeybindingConfig(entry)) {
            Toolkit.getDefaultToolkit().beep();
            return false;
        }
        final ActionCatalogService catalog = context.services()
                .find(ActionCatalogService.class)
                .filter(ActionCatalogService::isAvailable)
                .orElse(null);
        if (catalog == null) {
            Toolkit.getDefaultToolkit().beep();
            return false;
        }
        final ActionCatalogService.ShortcutSnapshot snapshot = CommandCatalog.shortcuts(context);
        final String rowId = CommandCatalog.keybindingRowId(snapshot, entry).orElse(null);
        final String fallbackQuery = entry.name();
        hideErrorBanner();
        close();
        return catalog.openKeybindings(rowId, fallbackQuery);
    }

    private void showRowContextMenu(final MouseEvent event) {
        final int index = list.locationToIndex(event.getPoint());
        if (index < 0 || index >= model.getSize()) {
            return;
        }
        final PaletteRow row = model.getElementAt(index);
        if (!(row instanceof PaletteRow.Item item)) {
            return;
        }
        list.setSelectedIndex(index);
        final CommandMatcher.Entry entry = item.match().entry();
        configureShortcutMenuItem.setText(text("palette.context.configure-shortcut", "Configure Shortcut..."));
        configureShortcutMenuItem.setEnabled(CommandCatalog.supportsKeybindingConfig(entry));
        rowContextMenu.show(list, event.getX(), event.getY());
    }

    /**
     * Test seam exposing the row context menu.
     *
     * @return row context popup menu
     */
    public JPopupMenu rowContextMenuForTest() {
        return rowContextMenu;
    }

    /**
     * Test seam exposing the Configure Shortcut menu item.
     *
     * @return configure shortcut menu item
     */
    public JMenuItem configureShortcutMenuItemForTest() {
        return configureShortcutMenuItem;
    }

    /** Accepts the ghost suffix (or the top match's name) as the new query. */
    private void acceptCompletion() {
        final String query = input.getText();
        final CommandMatcher.Match top = topMatch();
        final String completion = CommandMatcher.completion(query, top);
        if (completion != null) {
            input.setText(completion);
            input.setCaretPosition(input.getText().length());
            return;
        }
        if (top == null) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        input.setText(top.entry().name());
        input.setCaretPosition(input.getText().length());
    }

    /**
     * Executes the currently selected palette entry (or exact-id match) asynchronously after hiding the dialog.
     *
     * @return future completing once execution finishes
     */
    public CompletableFuture<Void> executeSelection() {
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
        final String availabilityError = executor.checkAvailability(entry);
        if (availabilityError != null) {
            showErrorBanner(availabilityError);
            return CompletableFuture.completedFuture(null);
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
        if (disposed) {
            completion.complete(null);
            return;
        }
        executor.executeAsync(entry).whenComplete((outcome, failure) -> {
            final Runnable finishOnEdt = () -> {
                try {
                    if (disposed) {
                        return;
                    }
                    if (outcome != null && outcome.updatedWorkspaceStatus() != null) {
                        workspaceEntries = CommandCatalog.workspaceEntries(
                                outcome.updatedWorkspaceStatus(), context.localization());
                    }
                    final String error = failure != null
                            ? executor.formatUnexpectedFailure(entry)
                            : (outcome != null ? outcome.errorMessage() : null);
                    if (error == null) {
                        if (outcome == null || outcome.recordRecent()) {
                            recentStore.record(entry.id());
                        }
                    } else {
                        reopenWithError(savedQuery, entry.id(), error);
                    }
                } finally {
                    completion.complete(null);
                }
            };
            PaletteDialogWidgets.runOnEdt(finishOnEdt);
        });
    }

    private void reopenWithError(final String savedQuery, final String preferredEntryId, final String errorMessage) {
        if (dialog == null || disposed) {
            return;
        }
        loadInitialEntries();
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
        refreshWorkspacesAsync();
        input.requestFocusInWindow();
        updateGhost();
        scheduleEntityRefreshIfDirty();
    }

    /**
     * Returns the currently selected palette entry, or the top match when no row is selected.
     *
     * @return selected entry, or {@code null} when the list has no selectable items
     */
    public CommandMatcher.Entry selectedEntry() {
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
        if (!query.isEmpty()) {
            final CommandMatcher.Match top = topMatch();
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
        footerSelectionLabel.setText(PaletteDialogWidgets.formatFooterSelection(selectedEntry(), this::text));
    }

    private String text(final String key, final String fallback) {
        return context.localization().text(key, fallback);
    }

    /** @return backing Swing dialog, or {@code null} in headless environments */
    public JDialog dialog() {
        return dialog;
    }

    /** @return search input field */
    public JTextField inputField() {
        return input;
    }

    /** @return result list component */
    public JList<PaletteRow> resultList() {
        return list;
    }

    /** @return sectioned result list model */
    public ListModel<PaletteRow> listModel() {
        return model;
    }

    /** @return inline error banner panel */
    public JPanel errorBanner() {
        return errorBanner;
    }

    /** @return current error banner text, or empty string */
    public String errorMessage() {
        return errorLabel != null ? errorLabel.getText() : "";
    }

    /** @return dismiss button inside the error banner */
    public JButton dismissErrorButton() {
        return dismissErrorButton;
    }

    /** @return empty-state panel shown when no rows match */
    public JPanel emptyStatePanel() {
        return emptyStatePanel;
    }

    /** @return empty-state heading text */
    public String emptyTitleText() {
        return emptyTitleLabel != null ? emptyTitleLabel.getText() : "";
    }

    /** @return empty-state hint text */
    public String emptyHintText() {
        return emptyHintLabel != null ? emptyHintLabel.getText() : "";
    }

    /** @return current inline ghost completion suffix, or {@code null} */
    public String ghostText() {
        return input != null ? input.ghost() : null;
    }

    /** @return clear-query button inside the empty state panel */
    public JButton clearQueryButton() {
        return clearQueryButton;
    }

    /** @return clear-input button inside the search field */
    public JButton clearInputButton() {
        return clearInputButton;
    }

    /** @return current footer selection summary text */
    public String footerSelectionText() {
        return footerSelectionLabel != null ? footerSelectionLabel.getText() : "";
    }

    /** @return localized keyboard shortcut hints shown in the footer */
    public String footerHintsText() {
        return footerHintsLabel != null ? footerHintsLabel.getText() : "";
    }

    static Color color(final String key, final Color fallback) {
        return PaletteDialogWidgets.color(key, fallback);
    }
}
