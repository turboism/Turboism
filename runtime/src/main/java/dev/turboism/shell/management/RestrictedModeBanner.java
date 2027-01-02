package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ShellThemeTokens;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.text.View;

/**
 * Interactive top banner in Plugin Management displaying non-destructive Restricted Mode
 * (persisted Safe Mode or session-only Safe Mode) status, paused/restart counts, and one-click
 * restore actions without polling.
 */
final class RestrictedModeBanner extends JPanel {

    static final String BANNER_NAME = "plugins.restricted-mode.banner";
    static final String SAFE_MODE_TITLE_NAME = "plugins.safe-mode.banner";
    static final String ACTION_BUTTON_NAME = "plugins.restricted-mode.banner.action";

    private static final int PADDING_H = 10;
    private static final int PADDING_V = 8;

    private final PluginLocalization i18n;
    private final JLabel titleLabel;
    private final JTextArea descriptionArea;
    private final JButton actionButton;

    private CorePluginManagement.RestrictedModeStatus currentStatus =
            CorePluginManagement.RestrictedModeStatus.inactive();
    private boolean busy;

    RestrictedModeBanner(final PluginLocalization i18n, final Runnable onRestoreAction) {
        super(new BorderLayout(8, 0));
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(onRestoreAction, "onRestoreAction");
        setName(BANNER_NAME);
        setOpaque(true);
        setVisible(false);

        this.titleLabel = new JLabel();
        this.titleLabel.setFont(this.titleLabel.getFont().deriveFont(Font.BOLD));

        this.descriptionArea = new JTextArea() {
            @Override
            public Dimension getPreferredSize() {
                final Dimension preferred = super.getPreferredSize();
                int width = getWidth();
                if (width <= 0 && getParent() != null) {
                    width = getParent().getWidth();
                }
                if (width <= 0) {
                    width = 620;
                }
                final View view = getUI().getRootView(this);
                if (view != null) {
                    final Insets insets = getInsets();
                    final float contentWidth = Math.max(1f, width - insets.left - insets.right);
                    view.setSize(contentWidth, 0f);
                    final int height = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
                    return new Dimension(preferred.width, height + insets.top + insets.bottom);
                }
                return preferred;
            }
        };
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

        final JPanel textPanel = new JPanel(new BorderLayout(0, 3));
        textPanel.setOpaque(false);
        textPanel.add(this.titleLabel, BorderLayout.NORTH);
        textPanel.add(this.descriptionArea, BorderLayout.CENTER);

        this.actionButton = new JButton();
        this.actionButton.setName(ACTION_BUTTON_NAME);
        this.actionButton.addActionListener(ignored -> onRestoreAction.run());

        final JPanel actionsPanel = new JPanel(new GridBagLayout());
        actionsPanel.setOpaque(false);
        actionsPanel.add(this.actionButton);

        add(textPanel, BorderLayout.CENTER);
        add(actionsPanel, BorderLayout.EAST);

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(final ComponentEvent event) {
                revalidateParent();
            }
        });
    }

    static boolean shouldShow(final CorePluginManagement.RestrictedModeStatus status) {
        return status != null && (status.active() || status.restartRequiredCount() > 0);
    }

    void update(final CorePluginManagement.RestrictedModeStatus status, final boolean isBusy) {
        this.currentStatus = status == null ? CorePluginManagement.RestrictedModeStatus.inactive() : status;
        this.busy = isBusy;
        if (!shouldShow(this.currentStatus)) {
            titleLabel.setName(null);
            setVisible(false);
            revalidateParent();
            return;
        }

        if (this.currentStatus.active()) {
            titleLabel.setName(SAFE_MODE_TITLE_NAME);
            final boolean persisted = this.currentStatus.persistedSafeMode();
            titleLabel.setText(i18n.text(
                    persisted
                            ? "plugins.restricted-mode.banner.persisted.title"
                            : "plugins.restricted-mode.banner.session.title"));
            final String baseDescription = i18n.text(
                    persisted
                            ? "plugins.restricted-mode.banner.persisted.description"
                            : "plugins.restricted-mode.banner.session.description");
            final String counts = formatCounts(this.currentStatus);
            descriptionArea.setText(counts.isEmpty() ? baseDescription : baseDescription + " " + counts);
            descriptionArea.setVisible(true);
            actionButton.setText(
                    i18n.text(persisted ? "plugins.restricted-mode.exit" : "plugins.restricted-mode.load-enabled"));
            actionButton.setVisible(true);
            actionButton.setEnabled(!busy);
        } else {
            titleLabel.setName(null);
            titleLabel.setText(i18n.text("plugins.restricted-mode.banner.restart.title"));
            descriptionArea.setText(i18n.format(
                    "plugins.restricted-mode.banner.restart.description", this.currentStatus.restartRequiredCount()));
            descriptionArea.setVisible(true);
            actionButton.setVisible(false);
            actionButton.setEnabled(false);
        }

        applyThemeColors();
        setVisible(true);
        revalidateParent();
    }

    void setBusy(final boolean isBusy) {
        this.busy = isBusy;
        actionButton.setEnabled(!busy && currentStatus.active());
    }

    CorePluginManagement.RestrictedModeStatus currentStatus() {
        return currentStatus;
    }

    JLabel titleLabel() {
        return titleLabel;
    }

    JTextArea descriptionArea() {
        return descriptionArea;
    }

    JButton actionButton() {
        return actionButton;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (titleLabel != null) {
            applyThemeColors();
        }
    }

    private String formatCounts(final CorePluginManagement.RestrictedModeStatus status) {
        final int paused = status.pausedCount();
        final int restartRequired = status.restartRequiredCount();
        if (paused == 0 && restartRequired == 0) {
            return "";
        }
        if (restartRequired > 0) {
            return i18n.format("plugins.restricted-mode.banner.counts.with-restart", paused, restartRequired);
        }
        return i18n.format("plugins.restricted-mode.banner.counts", paused);
    }

    private void applyThemeColors() {
        final boolean dark = ShellThemeTokens.isDark(this);
        final ShellThemeTokens.BadgeColors palette = currentStatus.active()
                ? ShellThemeTokens.hotReloadRestartBadge(dark)
                : ShellThemeTokens.segmentActiveBadge(dark);
        setBackground(palette.background());
        titleLabel.setForeground(palette.foreground());
        descriptionArea.setForeground(palette.foreground());
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, palette.border()),
                BorderFactory.createEmptyBorder(PADDING_V, PADDING_H, PADDING_V, PADDING_H)));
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
