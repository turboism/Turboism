package dev.turboism.plugin.uitheme.ui;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.font.TextAttribute;
import java.io.IOException;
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
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;

/**
 * Plugin-owned Swing dialog for managing Turboism themes in a single workspace.
 *
 * <p>Constructed exclusively through {@link TurboismWindowFactory#dialog} so the Turboism window
 * icon and headless fail-closed behavior stay consistent. Every label, button, and list renderer
 * disables Swing HTML interpretation ({@code html.disable = Boolean.TRUE}) to prevent untrusted
 * theme metadata from injecting markup.</p>
 */
public final class ThemeManagerDialog {

    private static final String HTML_DISABLE = "html.disable";
    private static final int DEFAULT_WIDTH = 840;
    private static final int DEFAULT_HEIGHT = 540;
    private static final int MIN_WIDTH = 720;
    private static final int MIN_HEIGHT = 460;

    /** Category of a theme entry shown in the manager list. */
    public enum ThemeKind {
        /** Native. */
        NATIVE,
        /** Builtin. */
        BUILTIN,
        /** Custom. */
        CUSTOM
    }

    /**
     * Immutable presentation row for one theme entry in the manager list and detail table.
     *
     * @param id the id
     * @param name the name
     * @param kind the kind
     * @param version the version
     * @param baseLabel the base label
     * @param description the description
     * @param author the author
     * @param url the url
     * @param active whether active is enabled
     */
    public record ThemeItem(
            String id,
            String name,
            ThemeKind kind,
            String version,
            String baseLabel,
            String description,
            String author,
            String url,
            boolean active) {
        /**
         * Creates a new {@code ThemeItem} instance.
         *
         * @param id the id
         * @param name the name
         * @param kind the kind
         * @param version the version
         * @param baseLabel the base label
         * @param description the description
         * @param author the author
         * @param url the url
         * @param active whether active is enabled
         */
        public ThemeItem {
            id = Objects.requireNonNull(id, "id");
            name = Objects.requireNonNull(name, "name");
            kind = Objects.requireNonNull(kind, "kind");
            version = version == null || version.isBlank() ? "-" : version;
            baseLabel = baseLabel == null || baseLabel.isBlank() ? "-" : baseLabel;
            description = description == null || description.isBlank() ? "-" : description;
            author = author == null || author.isBlank() ? "-" : author;
            url = url == null ? "" : url.trim();
        }

        /**
         * Convenience constructor defaulting {@code active} to {@code false}.
         *
         * @param id the id
         * @param name the name
         * @param kind the kind
         * @param version the version
         * @param baseLabel the base label
         * @param description the description
         * @param author the author
         * @param url the url
         */
        public ThemeItem(
                final String id,
                final String name,
                final ThemeKind kind,
                final String version,
                final String baseLabel,
                final String description,
                final String author,
                final String url) {
            this(id, name, kind, version, baseLabel, description, author, url, false);
        }

        /**
         * Returns {@code true} if this theme can be exported as a package.
         *
         * @return {@code true} if can export
         */
        public boolean canExport() {
            return kind != ThemeKind.NATIVE;
        }

        /**
         * Returns {@code true} if this theme is a user custom theme that can be deleted.
         *
         * @return {@code true} if can delete
         */
        public boolean canDelete() {
            return kind == ThemeKind.CUSTOM;
        }
    }

    /** Callbacks invoked when the user triggers actions inside the dialog. */
    public interface Actions {
        /**
         * Applies the selected theme id.
         *
         * @param themeId the theme id
         */
        void onApply(String themeId);

        /** Opens the theme editor to create a new theme. */
        void onNewTheme();

        /**
         * Opens the theme editor for the selected theme id.
         *
         * @param themeId the theme id
         */
        void onEditTheme(String themeId);

        /** Starts importing a theme package from disk. */
        void onImportPackage();

        /**
         * Starts exporting the selected theme id to a package file.
         *
         * @param themeId the theme id
         */
        void onExportTheme(String themeId);

        /**
         * Starts deleting the selected custom theme id.
         *
         * @param themeId the theme id
         */
        void onDeleteTheme(String themeId);

        /** Opens the plugin's theme directory in the host file manager. */
        void onOpenDirectory();

        /** Reloads theme packages from disk. */
        void onReload();

        /** Invoked when the dialog is closed. */
        void onClose();
    }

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
        this.themeList.setCellRenderer(new ThemeCellRenderer());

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
                ThemeManagerDialog::defaultOpenUrl);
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
        return create(dialogFactory, owner, localization, colorMode, actions, ThemeManagerDialog::defaultOpenUrl);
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
                ThemeManagerDialog::defaultCopyToClipboard);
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

    /** Shows the dialog and brings it to front. Must be called on the EDT. */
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

    /**
     * Replaces the list items and selects {@code preferredSelectionId} if present.
     *
     * @param items the items
     * @param preferredSelectionId the preferred selection id
     */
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
        final JPanel noticePanel = new JPanel(new BorderLayout(8, 0));
        noticePanel.setOpaque(false);
        final JTextArea noticeArea = readOnlyTextArea(localization.text("theme.notice"), palette.onSurfaceVariant);
        noticeArea.setFont(noticeArea.getFont().deriveFont(11.5f));
        noticePanel.add(noticeArea, BorderLayout.CENTER);
        return noticePanel;
    }

    private JPanel buildStatusBanner() {
        final JPanel banner = new JPanel(new BorderLayout(8, 0));
        banner.setOpaque(true);

        statusIconLabel.setFont(statusIconLabel.getFont().deriveFont(Font.BOLD, 12f));
        statusIconLabel.setVerticalAlignment(SwingConstants.TOP);

        statusMessageArea.setFont(statusMessageArea.getFont().deriveFont(Font.PLAIN, 12f));

        final JPanel dismissWrapper = new JPanel(new BorderLayout());
        dismissWrapper.setOpaque(false);
        dismissWrapper.add(dismissBannerButton, BorderLayout.NORTH);

        banner.add(statusIconLabel, BorderLayout.WEST);
        banner.add(statusMessageArea, BorderLayout.CENTER);
        banner.add(dismissWrapper, BorderLayout.EAST);
        return banner;
    }

    private JPanel buildLeftPane() {
        final JPanel leftPane = new JPanel(new BorderLayout());
        leftPane.setPreferredSize(new Dimension(270, 340));
        leftPane.setBackground(palette.surfaceContainerLow);
        leftPane.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, palette.outlineVariant));

        final JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBackground(palette.surfaceContainerLow);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(8, 12, 8, 10)));
        final JLabel title = plainLabel(localization.text("theme.manager.listTitle"));
        title.setForeground(palette.onSurface);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12.5f));
        header.add(title, BorderLayout.WEST);
        header.add(reloadButton, BorderLayout.EAST);
        leftPane.add(header, BorderLayout.NORTH);

        final JScrollPane scrollPane = new JScrollPane(themeList);
        scrollPane.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        scrollPane.getViewport().setBackground(palette.surfaceContainerLow);
        scrollPane.setBackground(palette.surfaceContainerLow);
        leftPane.add(scrollPane, BorderLayout.CENTER);
        return leftPane;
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
        final int bottomBorder = lastRow ? 0 : 1;

        final JPanel keyCell = new JPanel(new BorderLayout());
        keyCell.setBackground(palette.tableKeyBg);
        keyCell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, bottomBorder, 1, palette.outlineVariant),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        keyCell.setPreferredSize(new Dimension(115, 28));
        final JLabel keyLabel = plainLabel(labelText);
        keyLabel.setForeground(palette.onSurfaceVariant);
        keyLabel.setFont(keyLabel.getFont().deriveFont(Font.BOLD, 11.5f));
        keyCell.add(keyLabel, BorderLayout.NORTH);

        final JPanel valueCell = new JPanel(new BorderLayout());
        valueCell.setBackground(palette.surfaceContainerLow);
        valueCell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, bottomBorder, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        if (valueComponent instanceof JLabel label) {
            label.setForeground(palette.onSurface);
            label.setFont(label.getFont().deriveFont(12f));
        }
        valueCell.add(valueComponent, BorderLayout.CENTER);

        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = rowIndex;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        table.add(keyCell, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        table.add(valueCell, gbc);
    }

    private JPanel buildFooterBar() {
        final JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(palette.surfaceContainerLow);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));

        footer.add(openDirButton, BorderLayout.WEST);
        footer.add(busyStatusLabel, BorderLayout.CENTER);

        final JPanel rightButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightButtons.setOpaque(false);
        rightButtons.add(closeButton);
        rightButtons.add(applyButton);
        footer.add(rightButtons, BorderLayout.EAST);
        return footer;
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

        dialog.getRootPane()
                .registerKeyboardAction(
                        ignored -> dialog.dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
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

        final Optional<URI> parsedUrl = parseHttpUri(item.url());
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

    private static Optional<URI> parseHttpUri(final String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        final String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return Optional.empty();
        }
        try {
            final URI uri = URI.create(value);
            final String scheme = uri.getScheme();
            if (scheme == null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null
                    || uri.getHost().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(uri);
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static boolean defaultOpenUrl(final URI uri) {
        if (!Desktop.isDesktopSupported()) {
            return false;
        }
        final Desktop desktop = Desktop.getDesktop();
        if (!desktop.isSupported(Desktop.Action.BROWSE)) {
            return false;
        }
        try {
            desktop.browse(uri);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private static boolean defaultCopyToClipboard(final String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            return true;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private String badgeText(final ThemeKind kind) {
        return switch (kind) {
            case NATIVE -> localization.text("theme.badge.preset");
            case BUILTIN -> localization.text("theme.badge.builtin");
            case CUSTOM -> localization.text("theme.badge.custom");
        };
    }

    private JButton createPrimaryButton(final String text) {
        final JButton button = new JButton(text);
        button.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setBackground(palette.primaryContainer);
        button.setForeground(palette.onPrimaryButton);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 12f));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.primaryContainer, 1),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
        return button;
    }

    private JButton createSecondaryButton(final String text) {
        final JButton button = new JButton(text);
        button.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setBackground(palette.surfaceContainerHigh);
        button.setForeground(palette.onSurface);
        button.setFont(button.getFont().deriveFont(Font.PLAIN, 12f));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.outlineVariant, 1),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        return button;
    }

    private JButton createDangerButton(final String text) {
        final JButton button = createSecondaryButton(text);
        updateDangerButtonStyle(button, false);
        return button;
    }

    private void updateDangerButtonStyle(final boolean enabled) {
        updateDangerButtonStyle(deleteButton, enabled);
    }

    private void updateDangerButtonStyle(final JButton button, final boolean enabled) {
        if (enabled) {
            button.setForeground(palette.dangerText);
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.dangerBorder, 1),
                    BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        } else {
            button.setForeground(palette.disabledText);
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.outlineVariant, 1),
                    BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        }
    }

    private JButton createIconButton(final String text, final String accessibleLabel) {
        final JButton button = new JButton(text);
        button.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        button.setToolTipText(accessibleLabel);
        button.getAccessibleContext().setAccessibleName(accessibleLabel);
        button.setFocusPainted(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setForeground(palette.onSurfaceVariant);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 13f));
        button.setMargin(new Insets(0, 4, 0, 4));
        return button;
    }

    private static JLabel plainLabel(final String text) {
        final JLabel label = new JLabel(text);
        label.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        return label;
    }

    private static JTextArea readOnlyTextArea(final String text, final Color foreground) {
        final JTextArea area = new JTextArea(text);
        area.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFocusable(false);
        area.setForeground(foreground);
        area.setFont(new JLabel().getFont().deriveFont(12f));
        area.setBorder(BorderFactory.createEmptyBorder());
        return area;
    }

    /**
     * Executes {@code task} immediately on the EDT if already on it, otherwise schedules via {@code invokeLater}.
     *
     * @param task the task
     */
    public static void runOnEdt(final Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    private final class ThemeCellRenderer implements ListCellRenderer<ThemeItem> {
        private final JPanel panel = new JPanel(new BorderLayout(8, 0));
        private final JLabel nameLabel = plainLabel("");
        private final JPanel rightBadges = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        private final JLabel activeLabel = plainLabel(localization.text("theme.badge.active"));
        private final JLabel kindLabel = plainLabel("");
        private final Border selectedBorder = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 0, 0, palette.primaryContainer),
                BorderFactory.createEmptyBorder(4, 7, 4, 8));
        private final Border normalBorder = BorderFactory.createEmptyBorder(4, 10, 4, 8);

        ThemeCellRenderer() {
            panel.setOpaque(true);
            rightBadges.setOpaque(false);
            activeLabel.setOpaque(true);
            activeLabel.setBackground(palette.infoBannerBg);
            activeLabel.setForeground(palette.primaryText);
            activeLabel.setFont(activeLabel.getFont().deriveFont(Font.BOLD, 10f));
            activeLabel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.infoBannerBorder, 1),
                    BorderFactory.createEmptyBorder(1, 5, 1, 5)));
            activeLabel.setVisible(false);
            kindLabel.setFont(kindLabel.getFont().deriveFont(Font.PLAIN, 10.5f));
            rightBadges.add(activeLabel);
            rightBadges.add(kindLabel);
            panel.add(nameLabel, BorderLayout.CENTER);
            panel.add(rightBadges, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends ThemeItem> list,
                final ThemeItem value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            if (value == null) {
                nameLabel.setText("");
                kindLabel.setText("");
                activeLabel.setVisible(false);
                panel.setBackground(palette.surfaceContainerLow);
                panel.setBorder(normalBorder);
                return panel;
            }
            nameLabel.setText(value.name());
            activeLabel.setVisible(value.active());
            kindLabel.setText(badgeText(value.kind()));
            if (isSelected) {
                panel.setBackground(palette.selectionBg);
                panel.setBorder(selectedBorder);
                nameLabel.setForeground(palette.onSurface);
                nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 12f));
                kindLabel.setForeground(palette.primaryText);
            } else {
                panel.setBackground(palette.surfaceContainerLow);
                panel.setBorder(normalBorder);
                nameLabel.setForeground(palette.onSurfaceVariant);
                nameLabel.setFont(nameLabel.getFont().deriveFont(Font.PLAIN, 12f));
                kindLabel.setForeground(palette.outline);
            }
            return panel;
        }
    }

    private record Palette(
            Color surfaceContainerLow,
            Color surfaceContainer,
            Color surfaceContainerHigh,
            Color tableKeyBg,
            Color outlineVariant,
            Color outline,
            Color onSurface,
            Color onSurfaceVariant,
            Color disabledText,
            Color primaryContainer,
            Color primaryText,
            Color onPrimaryButton,
            Color selectionBg,
            Color dangerText,
            Color dangerBorder,
            Color infoBannerBg,
            Color infoBannerBorder,
            Color infoAccent,
            Color warningBannerBg,
            Color warningBannerBorder,
            Color warningAccent,
            Color errorBannerBg,
            Color errorBannerBorder,
            Color errorAccent) {

        static Palette forMode(final UiHostColorMode mode) {
            if (mode == UiHostColorMode.LIGHT) {
                return new Palette(
                        new Color(0xF5F6F8),
                        new Color(0xFFFFFF),
                        new Color(0xEBEEF3),
                        new Color(0xF0F2F6),
                        new Color(0xD0D5DD),
                        new Color(0x667085),
                        new Color(0x181B22),
                        new Color(0x475467),
                        new Color(0x98A2B3),
                        new Color(0x2563EB),
                        new Color(0x1D4ED8),
                        new Color(0xFFFFFF),
                        new Color(0xDBEAFE),
                        new Color(0xB91C1C),
                        new Color(0xDC2626),
                        new Color(0xEFF6FF),
                        new Color(0x3B82F6),
                        new Color(0x2563EB),
                        new Color(0xFFFBEB),
                        new Color(0xD97706),
                        new Color(0xB45309),
                        new Color(0xFEF2F2),
                        new Color(0xEF4444),
                        new Color(0xDC2626));
            }
            // Dark palette aligned with approved Stitch mockup (a4296074d2d84bc3b3dd96f1dfc9e550)
            return new Palette(
                    new Color(0x1A1B1E),
                    new Color(0x1F1F23),
                    new Color(0x292A2D),
                    new Color(0x222327),
                    new Color(0x424654),
                    new Color(0x8C90A0),
                    new Color(0xE3E2E6),
                    new Color(0xC2C6D6),
                    new Color(0x6E7282),
                    new Color(0x598CFF),
                    new Color(0xB1C5FF),
                    new Color(0xFFFFFF),
                    new Color(0x273452),
                    new Color(0xFFB3AF),
                    new Color(0xB84A4A),
                    new Color(0x1D2940),
                    new Color(0x598CFF),
                    new Color(0xB1C5FF),
                    new Color(0x332415),
                    new Color(0xA66114),
                    new Color(0xFFB77D),
                    new Color(0x3B1B1F),
                    new Color(0xC94C4C),
                    new Color(0xFFB4AB));
        }
    }
}
