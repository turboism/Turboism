package dev.turboism.plugin.uitheme.ui;

import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.plugin.uitheme.service.ThemeManagerView;
import dev.turboism.plugin.uitheme.service.ThemeManagerView.Actions;
import dev.turboism.plugin.uitheme.service.ThemeManagerView.ThemeItem;
import dev.turboism.plugin.uitheme.service.ThemeManagerView.ThemeKind;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialogSupport.Palette;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialogSupport.ThemeCellRenderer;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.font.TextAttribute;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;

/**
 * Plugin-owned Swing dialog for managing Turboism themes in a single workspace.
 *
 * <p>Constructed exclusively through {@link TurboismWindowFactory#dialog} so the Turboism window
 * icon and headless fail-closed behavior stay consistent. Every label, button, and list renderer
 * disables Swing HTML interpretation ({@code html.disable = Boolean.TRUE}) to prevent untrusted
 * theme metadata from injecting markup.</p>
 */
public final class ThemeManagerDialog implements ThemeManagerView {

    private static final String HTML_DISABLE = "html.disable";
    private static final int DEFAULT_WIDTH = 840;
    private static final int DEFAULT_HEIGHT = 540;
    private static final int MIN_WIDTH = 720;
    private static final int MIN_HEIGHT = 460;

    /** Factory seam defaulting to {@link TurboismWindowFactory#dialog(Window, String, boolean)}. */
    @FunctionalInterface
    public interface DialogFactory {
        /**
         * Creates a Swing {@link JDialog} or returns {@code null} in headless environments.
         *
         * @param owner the owner
         * @param title the title
         * @param modal whether modal is enabled
         * @return the create
         */
        JDialog create(Window owner, String title, boolean modal);
    }

    /** Opener seam for launching HTTP/HTTPS theme URLs, defaulting to {@link Desktop#browse(URI)}. */
    @FunctionalInterface
    public interface UrlOpener {
        /**
         * Attempts to open {@code uri} in an external browser.
         *
         * @return {@code true} if launching succeeded; {@code false} to trigger the clipboard fallback
         * @param uri the uri
         */
        boolean open(URI uri);
    }

    private final JDialog dialog;
    private final PluginLocalization localization;
    private final Palette palette;
    private final UrlOpener urlOpener;
    private final Predicate<String> clipboardCopier;
    private final DefaultListModel<ThemeItem> listModel = new DefaultListModel<>();
    private final JList<ThemeItem> themeList;
    private final JPanel statusBanner;
    private final JLabel statusIconLabel;
    private final JTextArea statusMessageArea;
    private final JButton dismissBannerButton;
    private final JLabel detailActiveBadgeLabel;
    private final JLabel detailBadgeLabel;
    private final JLabel nameValueLabel;
    private final JLabel idValueLabel;
    private final JLabel versionValueLabel;
    private final JLabel baseValueLabel;
    private final JTextArea descriptionValueArea;
    private final JLabel authorValueLabel;
    private final JLabel urlValueLabel;
    private final Font urlPlainFont;
    private final Font urlLinkFont;
    private final JButton reloadButton;
    private final JButton newThemeButton;
    private final JButton editThemeButton;
    private final JButton importButton;
    private final JButton exportButton;
    private final JButton deleteButton;
    private final JButton openDirButton;
    private final JLabel busyStatusLabel;
    private final JButton closeButton;
    private final JButton applyButton;
    private URI activeUrl;
    private boolean busy;

    private ThemeManagerDialog(
            final JDialog dialog,
            final PluginLocalization localization,
            final UiHostColorMode colorMode,
            final Actions actions,
            final UrlOpener urlOpener,
            final Predicate<String> clipboardCopier) {
        this.dialog = Objects.requireNonNull(dialog, "dialog");
        this.localization = Objects.requireNonNull(localization, "localization");
        this.palette = Palette.forMode(colorMode == null ? UiHostColorMode.DARK : colorMode);
        this.urlOpener = Objects.requireNonNull(urlOpener, "urlOpener");
        this.clipboardCopier = Objects.requireNonNull(clipboardCopier, "clipboardCopier");

        final JPanel root = new JPanel(new BorderLayout());
        root.setBackground(palette.surfaceContainer);

        // Top stack: experimental notice + dismissible inline status banner
        final JPanel topStack = new JPanel(new GridBagLayout());
        topStack.setBackground(palette.surfaceContainerLow);
        topStack.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));

        final GridBagConstraints topGbc = new GridBagConstraints();
        topGbc.gridx = 0;
        topGbc.gridy = 0;
        topGbc.weightx = 1.0;
        topGbc.fill = GridBagConstraints.HORIZONTAL;
        topStack.add(buildNoticePanel(), topGbc);

        this.statusIconLabel = plainLabel("");
        this.statusMessageArea = readOnlyTextArea("", palette.onSurface);
        this.dismissBannerButton = createIconButton("×", localization.text("theme.banner.dismiss"));
        this.statusBanner = buildStatusBanner();
        this.statusBanner.setVisible(false);

        topGbc.gridy = 1;
        topGbc.insets = new Insets(8, 0, 0, 0);
        topStack.add(statusBanner, topGbc);

        root.add(topStack, BorderLayout.NORTH);

        // Left pane: theme list
        this.reloadButton = createSecondaryButton(localization.text("theme.button.reload"));
        this.themeList = new JList<>(listModel);
        this.themeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        this.themeList.setBackground(palette.surfaceContainerLow);
        this.themeList.setForeground(palette.onSurface);
        this.themeList.setFixedCellHeight(30);
        this.themeList.setCellRenderer(new ThemeCellRenderer(localization, palette));

        final JPanel leftPane = buildLeftPane();

        // Right pane: metadata detail table + inline package action toolbar
        this.detailActiveBadgeLabel = plainLabel(localization.text("theme.badge.active"));
        this.detailActiveBadgeLabel.setVisible(false);
        this.detailBadgeLabel = plainLabel("");
        this.nameValueLabel = plainLabel("-");
        this.idValueLabel = plainLabel("-");
        this.idValueLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        this.versionValueLabel = plainLabel("-");
        this.baseValueLabel = plainLabel("-");
        this.descriptionValueArea = readOnlyTextArea("-", palette.onSurface);
        this.authorValueLabel = plainLabel("-");
        this.urlValueLabel = plainLabel("-");
        this.urlPlainFont = urlValueLabel.getFont().deriveFont(Font.PLAIN, 12f);
        this.urlLinkFont = urlPlainFont.deriveFont(Map.of(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON));

        this.newThemeButton = createSecondaryButton(localization.text("theme.button.newTheme"));
        this.editThemeButton = createSecondaryButton(localization.text("theme.button.editTheme"));
        this.importButton = createSecondaryButton(localization.text("theme.button.import"));
        this.exportButton = createSecondaryButton(localization.text("theme.button.export"));
        this.deleteButton = createDangerButton(localization.text("theme.button.delete"));

        final JPanel rightPane = buildRightPane();

        final JPanel body = new JPanel(new BorderLayout());
        body.setBackground(palette.surfaceContainer);
        body.add(leftPane, BorderLayout.WEST);
        body.add(rightPane, BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);

        // Footer bar
        this.openDirButton = createSecondaryButton(localization.text("theme.button.openDir"));
        this.busyStatusLabel = plainLabel("");
        this.busyStatusLabel.setForeground(palette.primaryText);
        this.busyStatusLabel.setFont(this.busyStatusLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
        this.busyStatusLabel.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 8));
        this.busyStatusLabel.setVisible(false);
        this.closeButton = createSecondaryButton(localization.text("theme.button.close"));
        this.applyButton = createPrimaryButton(localization.text("theme.button.apply"));
        root.add(buildFooterBar(), BorderLayout.SOUTH);

        wireEvents(actions);

        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setContentPane(root);
        dialog.setMinimumSize(new Dimension(MIN_WIDTH, MIN_HEIGHT));
        dialog.setPreferredSize(new Dimension(DEFAULT_WIDTH, DEFAULT_HEIGHT));
        dialog.pack();
        dialog.setLocationRelativeTo(dialog.getOwner());
    }

    /**
     * Creates a new {@link ThemeManagerDialog} via {@link TurboismWindowFactory#dialog}, returning
     * empty when running in a headless JVM.
     *
     * @param owner the owner
     * @param localization the localization
     * @param colorMode the color mode
     * @param actions the actions
     * @return the create
     */
    public static Optional<ThemeManagerDialog> create(
            final Window owner,
            final PluginLocalization localization,
            final UiHostColorMode colorMode,
            final Actions actions) {
        return create(
                TurboismWindowFactory::dialog,
                owner,
                localization,
                colorMode,
                actions,
                ThemeManagerDialogSupport::defaultOpenUrl);
    }

    /**
     * Package/test seam allowing injection of a custom {@link DialogFactory}.
     *
     * @param dialogFactory the dialog factory
     * @param owner the owner
     * @param localization the localization
     * @param colorMode the color mode
     * @param actions the actions
     * @return the create
     */
    public static Optional<ThemeManagerDialog> create(
            final DialogFactory dialogFactory,
            final Window owner,
            final PluginLocalization localization,
            final UiHostColorMode colorMode,
            final Actions actions) {
        return create(
                dialogFactory, owner, localization, colorMode, actions, ThemeManagerDialogSupport::defaultOpenUrl);
    }

    /**
     * Package/test seam allowing injection of a custom {@link DialogFactory} and {@link UrlOpener}.
     *
     * @param dialogFactory the dialog factory
     * @param owner the owner
     * @param localization the localization
     * @param colorMode the color mode
     * @param actions the actions
     * @param urlOpener the url opener
     * @return the create
     */
    public static Optional<ThemeManagerDialog> create(
            final DialogFactory dialogFactory,
            final Window owner,
            final PluginLocalization localization,
            final UiHostColorMode colorMode,
            final Actions actions,
            final UrlOpener urlOpener) {
        return create(
                dialogFactory,
                owner,
                localization,
                colorMode,
                actions,
                urlOpener,
                ThemeManagerDialogSupport::defaultCopyToClipboard);
    }

    static Optional<ThemeManagerDialog> create(
            final DialogFactory dialogFactory,
            final Window owner,
            final PluginLocalization localization,
            final UiHostColorMode colorMode,
            final Actions actions,
            final UrlOpener urlOpener,
            final Predicate<String> clipboardCopier) {
        Objects.requireNonNull(dialogFactory, "dialogFactory");
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(actions, "actions");
        Objects.requireNonNull(urlOpener, "urlOpener");
        Objects.requireNonNull(clipboardCopier, "clipboardCopier");
        final JDialog created = dialogFactory.create(owner, localization.text("theme.manager.title"), false);
        if (created == null) {
            return Optional.empty();
        }
        return Optional.of(
                new ThemeManagerDialog(created, localization, colorMode, actions, urlOpener, clipboardCopier));
    }

    @Override
    public void showDialog() {
        if (!dialog.isVisible()) {
            dialog.setVisible(true);
        }
        dialog.toFront();
        dialog.requestFocus();
    }

    /** Disposes the underlying Swing dialog. */
    public void dispose() {
        dialog.dispose();
    }

    @Override
    public void updateItems(final List<ThemeItem> items, final String preferredSelectionId) {
        final String currentId = selectedItem().map(ThemeItem::id).orElse(null);
        final String targetId = preferredSelectionId != null ? preferredSelectionId : currentId;
        listModel.clear();
        for (ThemeItem item : items) {
            listModel.addElement(item);
        }
        int selectedIndex = -1;
        if (targetId != null) {
            for (int i = 0; i < listModel.size(); i++) {
                if (listModel.getElementAt(i).id().equals(targetId)) {
                    selectedIndex = i;
                    break;
                }
            }
        }
        if (selectedIndex < 0 && !listModel.isEmpty()) {
            selectedIndex = 0;
        }
        if (selectedIndex >= 0) {
            themeList.setSelectedIndex(selectedIndex);
            themeList.ensureIndexIsVisible(selectedIndex);
        } else {
            themeList.clearSelection();
        }
        updateSelectionDetails();
    }

    /**
     * Updates the dismissible inline status banner with the given severity and localized message.
     *
     * @param level the level
     * @param message the message
     */
    @Override
    public void showStatus(final String level, final String message) {
        final String normalized = level == null ? "INFO" : level.toUpperCase(Locale.ROOT);
        final Color bg;
        final Color border;
        final Color accent;
        final String iconText;
        switch (normalized) {
            case "ERROR" -> {
                bg = palette.errorBannerBg;
                border = palette.errorBannerBorder;
                accent = palette.errorAccent;
                iconText = "✕";
            }
            case "WARNING" -> {
                bg = palette.warningBannerBg;
                border = palette.warningBannerBorder;
                accent = palette.warningAccent;
                iconText = "▲";
            }
            default -> {
                bg = palette.infoBannerBg;
                border = palette.infoBannerBorder;
                accent = palette.infoAccent;
                iconText = "●";
            }
        }
        statusBanner.setBackground(bg);
        statusBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border, 1), BorderFactory.createEmptyBorder(6, 10, 6, 8)));
        statusIconLabel.setText(iconText);
        statusIconLabel.setForeground(accent);
        statusMessageArea.setText(message == null ? "" : message);
        statusMessageArea.setForeground(palette.onSurface);
        statusBanner.setVisible(true);
        statusBanner.revalidate();
        dialog.getContentPane().revalidate();
        statusBanner.repaint();
    }

    /** Hides the inline status banner. */
    public void dismissStatus() {
        statusBanner.setVisible(false);
        statusBanner.revalidate();
        dialog.getContentPane().revalidate();
        statusBanner.repaint();
    }

    /**
     * Toggles the busy state while a background theme action is running, disabling conflicting
     * controls and showing a localized progress message in the footer bar.
     *
     * @param busy whether busy is enabled
     * @param busyMessage the busy message
     */
    @Override
    public void setBusy(final boolean busy, final String busyMessage) {
        this.busy = busy;
        themeList.setEnabled(!busy);
        reloadButton.setEnabled(!busy);
        newThemeButton.setEnabled(!busy);
        importButton.setEnabled(!busy);
        openDirButton.setEnabled(!busy);
        if (busy) {
            editThemeButton.setEnabled(false);
            exportButton.setEnabled(false);
            deleteButton.setEnabled(false);
            applyButton.setEnabled(false);
            updateDangerButtonStyle(false);
            final String text = busyMessage == null ? "" : busyMessage.trim();
            busyStatusLabel.setText(text);
            busyStatusLabel.setVisible(!text.isEmpty());
        } else {
            busyStatusLabel.setText("");
            busyStatusLabel.setVisible(false);
            updateSelectionDetails();
        }
        busyStatusLabel.revalidate();
        busyStatusLabel.repaint();
    }

    /**
     * Returns {@code true} while a background theme action is in progress.
     *
     * @return {@code true} if is busy
     */
    public boolean isBusy() {
        return busy;
    }

    /**
     * Returns the localized busy progress message currently shown in the footer bar.
     *
     * @return the busy message
     */
    public String busyMessage() {
        return busyStatusLabel.isVisible() ? busyStatusLabel.getText() : "";
    }

    /**
     * Returns the currently selected theme item, if any.
     *
     * @return the selected item
     */
    public Optional<ThemeItem> selectedItem() {
        return Optional.ofNullable(themeList.getSelectedValue());
    }

    /**
     * Selects the item matching {@code themeId}, if present.
     *
     * @param themeId the theme id
     */
    public void selectTheme(final String themeId) {
        for (int i = 0; i < listModel.size(); i++) {
            if (listModel.getElementAt(i).id().equals(themeId)) {
                themeList.setSelectedIndex(i);
                themeList.ensureIndexIsVisible(i);
                updateSelectionDetails();
                return;
            }
        }
    }

    /**
     * Returns the underlying Swing {@link JDialog}.
     *
     * @return the swing dialog
     */
    public JDialog swingDialog() {
        return dialog;
    }

    /**
     * Returns {@code true} when the inline status banner is currently visible.
     *
     * @return {@code true} if is status banner visible
     */
    public boolean isStatusBannerVisible() {
        return statusBanner.isVisible();
    }

    /**
     * Returns the current message text displayed in the inline status banner.
     *
     * @return the status banner message
     */
    public String statusBannerMessage() {
        return statusMessageArea.getText();
    }

    JTextArea statusMessageArea() {
        return statusMessageArea;
    }

    /**
     * Returns {@code true} when the Delete Selected Theme button is enabled.
     *
     * @return {@code true} if is delete button enabled
     */
    public boolean isDeleteButtonEnabled() {
        return deleteButton.isEnabled();
    }

    /**
     * Returns {@code true} when the Export Selected Theme button is enabled.
     *
     * @return {@code true} if is export button enabled
     */
    public boolean isExportButtonEnabled() {
        return exportButton.isEnabled();
    }

    /**
     * Returns {@code true} when the Edit Theme button is enabled.
     *
     * @return {@code true} if is edit button enabled
     */
    public boolean isEditButtonEnabled() {
        return editThemeButton.isEnabled();
    }

    /**
     * Returns {@code true} when the Apply button is enabled.
     *
     * @return {@code true} if is apply button enabled
     */
    public boolean isApplyButtonEnabled() {
        return applyButton.isEnabled();
    }

    /**
     * Returns the Name detail value text.
     *
     * @return the detail name text
     */
    public String detailNameText() {
        return nameValueLabel.getText();
    }

    /**
     * Returns the ID detail value text.
     *
     * @return the detail id text
     */
    public String detailIdText() {
        return idValueLabel.getText();
    }

    /**
     * Returns the category badge text displayed in the detail header.
     *
     * @return the detail badge text
     */
    public String detailBadgeText() {
        return detailBadgeLabel.getText();
    }

    /**
     * Returns {@code true} when the active-theme badge is visible in the detail header.
     *
     * @return {@code true} if is detail active badge visible
     */
    public boolean isDetailActiveBadgeVisible() {
        return detailActiveBadgeLabel.isVisible();
    }

    /**
     * Returns the active-theme badge text displayed in the detail header.
     *
     * @return the detail active badge text
     */
    public String detailActiveBadgeText() {
        return detailActiveBadgeLabel.getText();
    }

    /**
     * Returns the URL value label in the detail metadata table.
     *
     * @return the url value label
     */
    public JLabel urlValueLabel() {
        return urlValueLabel;
    }

    /**
     * Returns the Open Theme Directory button.
     *
     * @return the open dir button
     */
    public JButton openDirButton() {
        return openDirButton;
    }

    /**
     * Returns the New Theme button.
     *
     * @return the new theme button
     */
    public JButton newThemeButton() {
        return newThemeButton;
    }

    /**
     * Returns the theme list component.
     *
     * @return the theme list
     */
    public JList<ThemeItem> themeList() {
        return themeList;
    }

    /**
     * Returns the Delete Selected Theme button.
     *
     * @return the delete button
     */
    public JButton deleteButton() {
        return deleteButton;
    }

    /**
     * Returns the Export Selected Theme button.
     *
     * @return the export button
     */
    public JButton exportButton() {
        return exportButton;
    }

    /**
     * Returns the Import Theme Package button.
     *
     * @return the import button
     */
    public JButton importButton() {
        return importButton;
    }

    /**
     * Returns the Edit Theme button.
     *
     * @return the edit theme button
     */
    public JButton editThemeButton() {
        return editThemeButton;
    }

    /**
     * Returns the Apply button.
     *
     * @return the apply button
     */
    public JButton applyButton() {
        return applyButton;
    }

    /**
     * Returns the Reload Themes button.
     *
     * @return the reload button
     */
    public JButton reloadButton() {
        return reloadButton;
    }

    /**
     * Returns the inline status banner dismiss button.
     *
     * @return the dismiss banner button
     */
    public JButton dismissBannerButton() {
        return dismissBannerButton;
    }

    private JPanel buildNoticePanel() {
        return ThemeManagerDialogSupport.buildNoticePanel(localization, palette);
    }

    private JPanel buildStatusBanner() {
        return ThemeManagerDialogSupport.buildStatusBanner(statusIconLabel, statusMessageArea, dismissBannerButton);
    }

    private JPanel buildLeftPane() {
        return ThemeManagerDialogSupport.buildLeftPane(localization, palette, reloadButton, themeList);
    }

    private JPanel buildRightPane() {
        final JPanel rightPane = new JPanel(new BorderLayout(0, 12));
        rightPane.setBackground(palette.surfaceContainer);
        rightPane.setBorder(BorderFactory.createEmptyBorder(10, 14, 12, 14));

        // Details header
        final JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(0, 0, 8, 0)));
        final JLabel detailsTitle = plainLabel(localization.text("theme.manager.detailsTitle"));
        detailsTitle.setForeground(palette.onSurface);
        detailsTitle.setFont(detailsTitle.getFont().deriveFont(Font.BOLD, 12.5f));
        header.add(detailsTitle, BorderLayout.WEST);

        detailActiveBadgeLabel.setOpaque(true);
        detailActiveBadgeLabel.setBackground(palette.infoBannerBg);
        detailActiveBadgeLabel.setForeground(palette.primaryText);
        detailActiveBadgeLabel.setFont(detailActiveBadgeLabel.getFont().deriveFont(Font.BOLD, 11f));
        detailActiveBadgeLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.infoBannerBorder, 1),
                BorderFactory.createEmptyBorder(2, 7, 2, 7)));

        detailBadgeLabel.setOpaque(true);
        detailBadgeLabel.setBackground(palette.surfaceContainerHigh);
        detailBadgeLabel.setForeground(palette.primaryText);
        detailBadgeLabel.setFont(detailBadgeLabel.getFont().deriveFont(Font.BOLD, 11f));
        detailBadgeLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.outlineVariant, 1),
                BorderFactory.createEmptyBorder(2, 7, 2, 7)));

        final JPanel badgePanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        badgePanel.setOpaque(false);
        badgePanel.add(detailActiveBadgeLabel);
        badgePanel.add(detailBadgeLabel);
        header.add(badgePanel, BorderLayout.EAST);

        // Two-column metadata table
        final JPanel metaTable = new JPanel(new GridBagLayout());
        metaTable.setBackground(palette.surfaceContainerLow);
        metaTable.setBorder(BorderFactory.createLineBorder(palette.outlineVariant, 1));

        addMetaRow(metaTable, 0, localization.text("theme.detail.name"), nameValueLabel, false);
        addMetaRow(metaTable, 1, localization.text("theme.detail.id"), idValueLabel, false);
        addMetaRow(metaTable, 2, localization.text("theme.detail.version"), versionValueLabel, false);
        addMetaRow(metaTable, 3, localization.text("theme.detail.base"), baseValueLabel, false);
        addMetaRow(metaTable, 4, localization.text("theme.detail.description"), descriptionValueArea, false);
        addMetaRow(metaTable, 5, localization.text("theme.detail.author"), authorValueLabel, false);
        addMetaRow(metaTable, 6, localization.text("theme.detail.url"), urlValueLabel, true);

        // Inline package actions toolbar (two neat rows so labels never clip)
        final JPanel actionsPanel = new JPanel(new GridBagLayout());
        actionsPanel.setOpaque(false);
        final JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row1.setOpaque(false);
        row1.add(newThemeButton);
        row1.add(editThemeButton);
        row1.add(importButton);

        final JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row2.setOpaque(false);
        row2.add(exportButton);
        row2.add(deleteButton);

        final GridBagConstraints actionGbc = new GridBagConstraints();
        actionGbc.gridx = 0;
        actionGbc.gridy = 0;
        actionGbc.weightx = 1.0;
        actionGbc.anchor = GridBagConstraints.WEST;
        actionGbc.fill = GridBagConstraints.HORIZONTAL;
        actionsPanel.add(row1, actionGbc);
        actionGbc.gridy = 1;
        actionGbc.insets = new Insets(6, 0, 0, 0);
        actionsPanel.add(row2, actionGbc);

        final JPanel centerStack = new JPanel(new BorderLayout(0, 12));
        centerStack.setOpaque(false);
        centerStack.add(metaTable, BorderLayout.NORTH);
        centerStack.add(actionsPanel, BorderLayout.CENTER);

        rightPane.add(header, BorderLayout.NORTH);
        rightPane.add(centerStack, BorderLayout.CENTER);
        return rightPane;
    }

    private void addMetaRow(
            final JPanel table,
            final int rowIndex,
            final String labelText,
            final JComponent valueComponent,
            final boolean lastRow) {
        ThemeManagerDialogSupport.addMetaRow(table, palette, rowIndex, labelText, valueComponent, lastRow);
    }

    private JPanel buildFooterBar() {
        return ThemeManagerDialogSupport.buildFooterBar(
                palette, openDirButton, busyStatusLabel, closeButton, applyButton);
    }

    private void wireEvents(final Actions actions) {
        themeList.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateSelectionDetails();
            }
        });
        dismissBannerButton.addActionListener(ignored -> dismissStatus());
        reloadButton.addActionListener(ignored -> actions.onReload());
        newThemeButton.addActionListener(ignored -> actions.onNewTheme());
        editThemeButton.addActionListener(ignored -> selectedItem().ifPresent(item -> actions.onEditTheme(item.id())));
        importButton.addActionListener(ignored -> actions.onImportPackage());
        exportButton.addActionListener(ignored -> selectedItem().ifPresent(item -> actions.onExportTheme(item.id())));
        deleteButton.addActionListener(ignored -> selectedItem().ifPresent(item -> actions.onDeleteTheme(item.id())));
        openDirButton.addActionListener(ignored -> actions.onOpenDirectory());
        applyButton.addActionListener(ignored -> selectedItem().ifPresent(item -> actions.onApply(item.id())));
        closeButton.addActionListener(ignored -> dialog.dispose());
        urlValueLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) {
                    activateUrl();
                }
            }
        });

        SwingDialogShortcuts.installEscapeToDispose(dialog);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                actions.onClose();
            }
        });
    }

    private void updateSelectionDetails() {
        final Optional<ThemeItem> selected = selectedItem();
        if (selected.isEmpty()) {
            detailActiveBadgeLabel.setVisible(false);
            detailBadgeLabel.setText("-");
            nameValueLabel.setText("-");
            idValueLabel.setText("-");
            versionValueLabel.setText("-");
            baseValueLabel.setText("-");
            descriptionValueArea.setText("-");
            authorValueLabel.setText("-");
            resetUrlLabel("-");
            applyButton.setEnabled(false);
            editThemeButton.setEnabled(false);
            exportButton.setEnabled(false);
            deleteButton.setEnabled(false);
            updateDangerButtonStyle(false);
            return;
        }
        final ThemeItem item = selected.orElseThrow();
        detailActiveBadgeLabel.setVisible(item.active());
        detailBadgeLabel.setText(badgeText(item.kind()));
        detailBadgeLabel.setForeground(
                item.kind() == ThemeKind.CUSTOM ? palette.primaryText : palette.onSurfaceVariant);
        nameValueLabel.setText(item.name());
        idValueLabel.setText(item.id());
        versionValueLabel.setText(item.version());
        baseValueLabel.setText(item.baseLabel());
        descriptionValueArea.setText(item.description());
        authorValueLabel.setText(item.author());

        final Optional<URI> parsedUrl = ThemeManagerDialogSupport.parseHttpUri(item.url());
        if (parsedUrl.isPresent()) {
            activeUrl = parsedUrl.orElseThrow();
            final String tooltip = localization.format("theme.url.openTooltip", item.url());
            urlValueLabel.setText(item.url());
            urlValueLabel.setForeground(palette.primaryText);
            urlValueLabel.setFont(urlLinkFont);
            urlValueLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            urlValueLabel.setToolTipText(tooltip);
            urlValueLabel.getAccessibleContext().setAccessibleDescription(tooltip);
        } else {
            resetUrlLabel(item.url().isEmpty() ? "-" : item.url());
        }

        final boolean interactive = !busy;
        applyButton.setEnabled(interactive);
        editThemeButton.setEnabled(interactive);
        exportButton.setEnabled(interactive && item.canExport());
        final boolean deleteEnabled = interactive && item.canDelete();
        deleteButton.setEnabled(deleteEnabled);
        updateDangerButtonStyle(deleteEnabled);
    }

    private void resetUrlLabel(final String displayText) {
        activeUrl = null;
        urlValueLabel.setText(displayText);
        urlValueLabel.setForeground(palette.onSurfaceVariant);
        urlValueLabel.setFont(urlPlainFont);
        urlValueLabel.setCursor(Cursor.getDefaultCursor());
        urlValueLabel.setToolTipText(null);
        urlValueLabel.getAccessibleContext().setAccessibleDescription(null);
    }

    private void activateUrl() {
        final URI target = activeUrl;
        if (target == null) {
            return;
        }
        boolean opened = false;
        try {
            opened = urlOpener.open(target);
        } catch (RuntimeException ignored) {
            opened = false;
        }
        if (opened) {
            return;
        }
        final String raw = target.toString();
        if (clipboardCopier.test(raw)) {
            showStatus("INFO", localization.format("theme.url.copied", raw));
        } else {
            showStatus("WARNING", localization.format("theme.url.openFailed", raw));
        }
    }

    private String badgeText(final ThemeKind kind) {
        return ThemeManagerDialogSupport.badgeText(localization, kind);
    }

    private JButton createPrimaryButton(final String text) {
        return ThemeManagerDialogSupport.createPrimaryButton(palette, text);
    }

    private JButton createSecondaryButton(final String text) {
        return ThemeManagerDialogSupport.createSecondaryButton(palette, text);
    }

    private JButton createDangerButton(final String text) {
        return ThemeManagerDialogSupport.createDangerButton(palette, text);
    }

    private void updateDangerButtonStyle(final boolean enabled) {
        ThemeManagerDialogSupport.updateDangerButtonStyle(palette, deleteButton, enabled);
    }

    private JButton createIconButton(final String text, final String accessibleLabel) {
        return ThemeManagerDialogSupport.createIconButton(palette, text, accessibleLabel);
    }

    private static JLabel plainLabel(final String text) {
        return ThemeManagerDialogSupport.plainLabel(text);
    }

    private static JTextArea readOnlyTextArea(final String text, final Color foreground) {
        return ThemeManagerDialogSupport.readOnlyTextArea(text, foreground);
    }

    /**
     * Executes {@code task} immediately on the EDT if already on it, otherwise schedules via {@code invokeLater}.
     *
     * @param task the task
     */
    public static void runOnEdt(final Runnable task) {
        ThemeManagerView.runOnEdt(task);
    }
}
