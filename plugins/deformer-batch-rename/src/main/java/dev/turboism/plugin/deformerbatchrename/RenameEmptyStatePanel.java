package dev.turboism.plugin.deformerbatchrename;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Contextual empty-state panel shown in place of the preview table when {@link RenamePlanner#plan}
 * returns zero rows.
 */
final class RenameEmptyStatePanel extends JPanel {

    /** Categorizes why the current preview table has no visible rows. */
    enum Reason {
        NO_TYPES_SELECTED,
        NO_SELECTION,
        NO_CHANGES,
        NO_MATCHING_OBJECTS
    }

    private final PluginLocalization i18n;
    private final JLabel titleLabel = new JLabel("", SwingConstants.CENTER);
    private final JLabel detailLabel = new JLabel("", SwingConstants.CENTER);
    private final JButton actionButton = new JButton();
    private Reason currentReason = Reason.NO_MATCHING_OBJECTS;
    private Runnable currentAction;

    RenameEmptyStatePanel(final PluginLocalization i18n) {
        super(new GridBagLayout());
        this.i18n = Objects.requireNonNull(i18n, "i18n");

        titleLabel.setFont(
                titleLabel.getFont().deriveFont(Font.BOLD, titleLabel.getFont().getSize2D() + 1f));
        actionButton.addActionListener(e -> {
            final Runnable action = currentAction;
            if (action != null) action.run();
        });
        applyTheme();

        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.CENTER;

        gbc.gridy = 0;
        gbc.insets = new Insets(0, 24, 6, 24);
        add(titleLabel, gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(0, 24, 12, 24);
        add(detailLabel, gbc);

        gbc.gridy = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = new Insets(0, 24, 0, 24);
        add(actionButton, gbc);
    }

    /** Applies theme-adaptive foreground and border tokens. */
    void applyTheme() {
        titleLabel.setForeground(TurboismThemeTokens.textPrimary());
        detailLabel.setForeground(TurboismThemeTokens.textMuted());
        setBorder(BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()));
    }

    /** Updates the displayed empty-state reason and optional quick-action callback. */
    void showReason(final Reason reason, final Runnable quickAction) {
        this.currentReason = Objects.requireNonNull(reason, "reason");
        this.currentAction = quickAction;
        applyTheme();
        switch (reason) {
            case NO_TYPES_SELECTED -> {
                titleLabel.setText(i18n.text("empty.noTypes.title"));
                detailLabel.setText(i18n.text("empty.noTypes.detail"));
                configureAction("empty.noTypes.action", quickAction);
            }
            case NO_SELECTION -> {
                titleLabel.setText(i18n.text("empty.noSelection.title"));
                detailLabel.setText(i18n.text("empty.noSelection.detail"));
                configureAction("empty.noSelection.action", quickAction);
            }
            case NO_CHANGES -> {
                titleLabel.setText(i18n.text("empty.noChanges.title"));
                detailLabel.setText(i18n.text("empty.noChanges.detail"));
                configureAction("empty.noChanges.action", quickAction);
            }
            case NO_MATCHING_OBJECTS -> {
                titleLabel.setText(i18n.text("empty.noObjects.title"));
                detailLabel.setText(i18n.text("empty.noObjects.detail"));
                actionButton.setVisible(false);
            }
        }
        revalidate();
        repaint();
    }

    private void configureAction(final String labelKey, final Runnable quickAction) {
        if (quickAction != null) {
            actionButton.setText(i18n.text(labelKey));
            actionButton.setVisible(true);
        } else {
            actionButton.setVisible(false);
        }
    }

    Reason currentReason() {
        return currentReason;
    }

    JLabel titleLabel() {
        return titleLabel;
    }

    JLabel detailLabel() {
        return detailLabel;
    }

    JButton actionButton() {
        return actionButton;
    }
}
