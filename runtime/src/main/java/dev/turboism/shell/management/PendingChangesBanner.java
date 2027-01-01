package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.shell.shared.UpdateFailureFormatter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.border.Border;

/**
 * Collapsible top banner in Plugin Management that displays pending plugin operations, rollback
 * recovery guidance, and the guarded discard action without polling.
 */
public final class PendingChangesBanner extends JPanel {

    static final String CODE_EMPTY = "PLUGIN_PENDING_EMPTY";
    static final String CODE_READY = "PLUGIN_PENDING_READY";
    static final String CODE_FAILED = "PLUGIN_PENDING_FAILED";
    static final String CODE_UNAVAILABLE = "PLUGIN_PENDING_UNAVAILABLE";
    static final String CODE_FRAMEWORK_RECOVERY = "PLUGIN_FRAMEWORK_RECOVERY_PENDING";
    static final String CODE_RECOVERY_REQUIRED = "PLUGIN_PENDING_RECOVERY_REQUIRED";

    static final String BANNER_NAME = "plugins.pending.banner";
    static final String TOGGLE_BUTTON_NAME = "plugins.pending.banner.toggle-details";
    static final String DISCARD_BUTTON_NAME = "plugins.pending.banner.discard";
    static final String DETAILS_AREA_NAME = "plugins.pending.banner.details";

    private static final int PADDING_H = 10;
    private static final int PADDING_V = 8;
    private static final int MAX_VISIBLE_ROWS = 5;

    /** Localization bundle used for banner copy and status messages. */
    private final PluginLocalization i18n;
    /** Bold header label summarizing the pending change state. */
    private final JLabel titleLabel;
    /** Wrapped description area explaining the pending changes or recovery guidance. */
    private final JTextArea descriptionArea;
    /** Toggle button that expands or collapses the pending-change detail list. */
    private final JButton toggleDetailsButton;
    /** Action button that discards discardable pending plugin changes. */
    private final JButton discardButton;
    /** Monospaced detail text area listing individual pending operations. */
    private final JTextArea detailsArea;
    /** Scroll pane wrapping the collapsible pending-change details area. */
    private final JScrollPane detailsScrollPane;
    /** Container holding the banner title and description components. */
    private final JPanel textPanel;
    /** Container holding the banner action buttons. */
    private final JPanel actionsPanel;

    /** Latest pending-changes snapshot rendered by this banner. */
    private CorePluginManagement.PendingChanges currentPending;
    /** Whether a plugin operation is currently running and controls should be disabled. */
    private boolean busy;
    /** Whether the banner is currently rendered in highlighted recovery emphasis. */
    private boolean highlighted;
    /** Whether the collapsible pending-change details pane is currently expanded. */
    private boolean detailsExpanded;

    PendingChangesBanner(final PluginLocalization i18n, final Runnable onDiscard) {
        super(new BorderLayout(8, 6));
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(onDiscard, "onDiscard");
        setName(BANNER_NAME);
        setOpaque(true);
        setVisible(false);

        this.titleLabel = new JLabel();
        this.titleLabel.setFont(this.titleLabel.getFont().deriveFont(Font.BOLD));

        this.descriptionArea = new JTextArea();
        this.descriptionArea.setEditable(false);
        this.descriptionArea.setFocusable(false);
        this.descriptionArea.setOpaque(false);
        this.descriptionArea.setLineWrap(true);
        this.descriptionArea.setWrapStyleWord(true);
        this.descriptionArea.setBorder(null);
        final Font labelFont = UIManager.getFont("Label.font");
        if (labelFont != null) {
            this.descriptionArea.setFont(labelFont);
        }

        this.textPanel = new JPanel(new BorderLayout(0, 2));
        this.textPanel.setOpaque(false);
        this.textPanel.add(this.titleLabel, BorderLayout.NORTH);
        this.textPanel.add(this.descriptionArea, BorderLayout.CENTER);

        this.toggleDetailsButton = new JButton(i18n.text("plugins.pending.banner.show-details"));
        this.toggleDetailsButton.setName(TOGGLE_BUTTON_NAME);
        this.toggleDetailsButton.addActionListener(ignored -> setDetailsExpanded(!detailsExpanded));

        this.discardButton = new JButton(i18n.text("plugins.pending.banner.discard"));
        this.discardButton.setName(DISCARD_BUTTON_NAME);
        this.discardButton.addActionListener(ignored -> onDiscard.run());

        this.actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        this.actionsPanel.setOpaque(false);
        this.actionsPanel.add(this.toggleDetailsButton);
        this.actionsPanel.add(this.discardButton);

        final JPanel headerRow = new JPanel(new BorderLayout(8, 0));
        headerRow.setOpaque(false);
        headerRow.add(this.textPanel, BorderLayout.CENTER);
        headerRow.add(this.actionsPanel, BorderLayout.EAST);

        this.detailsArea = new JTextArea();
        this.detailsArea.setName(DETAILS_AREA_NAME);
        this.detailsArea.setEditable(false);
        this.detailsArea.setLineWrap(true);
        this.detailsArea.setWrapStyleWord(true);
        this.detailsArea.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        this.detailsScrollPane = new JScrollPane(this.detailsArea);
        this.detailsScrollPane.setVisible(false);

        add(headerRow, BorderLayout.NORTH);
        add(this.detailsScrollPane, BorderLayout.CENTER);
    }

    static boolean shouldShow(final CorePluginManagement.PendingChanges pending) {
        if (pending == null) {
            return false;
        }
        final String code = pending.code();
        return !CODE_EMPTY.equals(code) && !CODE_UNAVAILABLE.equals(code);
    }

    static boolean canDiscard(final CorePluginManagement.PendingChanges pending) {
        if (pending == null || pending.snapshot().isBlank() || pending.changes().isEmpty()) {
            return false;
        }
        final String code = pending.code();
        return CODE_READY.equals(code) || CODE_FAILED.equals(code);
    }

    static String formatPendingChange(final PluginLocalization i18n, final CorePluginManagement.PendingChange change) {
        final String version = change.version() == null ? "" : change.version().trim();
        final String rawOp =
                change.operation() == null ? "" : change.operation().trim();
        if ("UPDATE".equalsIgnoreCase(rawOp) && !version.isEmpty() && i18n.contains("plugins.pending.update")) {
            final String updateLabel = i18n.format("plugins.pending.update", version);
            return i18n.format("plugins.pending.banner.item-no-version", change.pluginId(), updateLabel);
        }
        final String op = PluginManagementWindows.localizePendingOperation(i18n, rawOp);
        if (version.isEmpty()) {
            return i18n.format("plugins.pending.banner.item-no-version", change.pluginId(), op);
        }
        return i18n.format("plugins.pending.banner.item", change.pluginId(), op, version);
    }

    /**
     * Handles update.
     *
     * @param pending the pending
     * @param isBusy the is busy
     * @param highlight the highlight
     */
    public void update(
            final CorePluginManagement.PendingChanges pending, final boolean isBusy, final boolean highlight) {
        this.currentPending = pending;
        this.busy = isBusy;
        this.highlighted = highlight;
        if (!shouldShow(pending)) {
            this.highlighted = false;
            this.detailsExpanded = false;
            this.detailsScrollPane.setVisible(false);
            setVisible(false);
            revalidateParent();
            return;
        }

        final String code = pending.code();
        final List<CorePluginManagement.PendingChange> changes = pending.changes();
        final int count = changes.size();

        final String title;
        final String description;
        switch (code) {
            case CODE_READY -> {
                title = i18n.format("plugins.pending.banner.ready.title", count);
                description = i18n.text("plugins.pending.banner.ready.description");
            }
            case CODE_FAILED -> {
                title = i18n.format("plugins.pending.banner.failed.title", count);
                description = i18n.text("plugins.pending.banner.failed.description");
            }
            case CODE_FRAMEWORK_RECOVERY -> {
                title = i18n.text("plugins.pending.banner.framework-recovery.title");
                description = i18n.text("plugins.pending.banner.framework-recovery.description");
            }
            case CODE_RECOVERY_REQUIRED -> {
                title = i18n.text("plugins.pending.banner.recovery-required.title");
                description = i18n.text("plugins.pending.banner.recovery-required.description");
            }
            default -> {
                title = UpdateFailureFormatter.formatCode(i18n, code, code);
                description = "";
            }
        }

        titleLabel.setText(title);
        descriptionArea.setText(description);
        descriptionArea.setVisible(!description.isEmpty());

        final boolean hasItems = !changes.isEmpty();
        toggleDetailsButton.setVisible(hasItems);
        if (hasItems) {
            final StringBuilder body = new StringBuilder();
            for (int i = 0; i < changes.size(); i++) {
                if (i > 0) {
                    body.append('\n');
                }
                body.append("• ").append(formatPendingChange(i18n, changes.get(i)));
            }
            detailsArea.setText(body.toString());
            detailsArea.setRows(Math.min(MAX_VISIBLE_ROWS, Math.max(1, changes.size())));
            detailsArea.setCaretPosition(0);
            if (highlight || CODE_FAILED.equals(code)) {
                detailsExpanded = true;
            }
        } else {
            detailsArea.setText("");
            detailsExpanded = false;
        }

        updateDetailsVisibility();
        updateDiscardButtonState();
        applyThemeColors();
        setVisible(true);
        revalidateParent();
    }

    /**
     * Sets busy.
     *
     * @param isBusy the is busy
     */
    public void setBusy(final boolean isBusy) {
        this.busy = isBusy;
        updateDiscardButtonState();
    }

    CorePluginManagement.PendingChanges currentPendingChanges() {
        return currentPending;
    }

    /**
     * Returns whether details expanded.
     *
     * @return the result
     */
    public boolean isDetailsExpanded() {
        return detailsExpanded;
    }

    /**
     * Sets details expanded.
     *
     * @param expanded the expanded
     */
    public void setDetailsExpanded(final boolean expanded) {
        final boolean hasItems =
                currentPending != null && !currentPending.changes().isEmpty();
        this.detailsExpanded = expanded && hasItems;
        updateDetailsVisibility();
        revalidateParent();
    }

    /**
     * Returns whether highlighted.
     *
     * @return the result
     */
    public boolean isHighlighted() {
        return highlighted;
    }

    /**
     * Handles title label.
     *
     * @return the result
     */
    public JLabel titleLabel() {
        return titleLabel;
    }

    /**
     * Handles description area.
     *
     * @return the result
     */
    public JTextArea descriptionArea() {
        return descriptionArea;
    }

    /**
     * Handles details area.
     *
     * @return the result
     */
    public JTextArea detailsArea() {
        return detailsArea;
    }

    /**
     * Handles toggle details button.
     *
     * @return the result
     */
    public JButton toggleDetailsButton() {
        return toggleDetailsButton;
    }

    /**
     * Handles discard button.
     *
     * @return the result
     */
    public JButton discardButton() {
        return discardButton;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (titleLabel != null) {
            applyThemeColors();
        }
    }

    private void updateDetailsVisibility() {
        detailsScrollPane.setVisible(detailsExpanded);
        toggleDetailsButton.setText(i18n.text(
                detailsExpanded ? "plugins.pending.banner.hide-details" : "plugins.pending.banner.show-details"));
    }

    private void updateDiscardButtonState() {
        discardButton.setEnabled(!busy && canDiscard(currentPending));
    }

    private void applyThemeColors() {
        final boolean dark = ShellThemeTokens.isDark(this);
        final String code = currentPending == null ? CODE_EMPTY : currentPending.code();
        final ShellThemeTokens.BadgeColors palette;
        if (CODE_READY.equals(code)) {
            palette = ShellThemeTokens.segmentActiveBadge(dark);
        } else if (CODE_FRAMEWORK_RECOVERY.equals(code)) {
            palette = ShellThemeTokens.hotReloadRestartBadge(dark);
        } else {
            palette = ShellThemeTokens.thirdPartyBadge(dark);
        }
        setBackground(palette.background());
        titleLabel.setForeground(palette.foreground());
        descriptionArea.setForeground(palette.foreground());
        final Border outer = highlighted
                ? BorderFactory.createLineBorder(palette.foreground(), 2)
                : BorderFactory.createMatteBorder(0, 0, 1, 0, palette.border());
        setBorder(BorderFactory.createCompoundBorder(
                outer, BorderFactory.createEmptyBorder(PADDING_V, PADDING_H, PADDING_V, PADDING_H)));
    }

    private void revalidateParent() {
        revalidate();
        repaint();
        if (getParent() != null) {
            getParent().revalidate();
            getParent().repaint();
        }
    }
}
