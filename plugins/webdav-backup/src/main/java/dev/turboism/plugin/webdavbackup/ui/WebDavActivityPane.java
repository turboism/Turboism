package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;

/** Package-private Recent Sync Activity tab component for {@link WebDavBackupWindow}. */
final class WebDavActivityPane {

    private static final DateTimeFormatter EVENT_TIME =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private final PluginLocalization localization;
    private final WebDavBackupWindow.HostActions actions;
    private final List<JPanel> surfacePanels = new ArrayList<>();
    private final List<JLabel> primaryLabels = new ArrayList<>();
    private final List<JSeparator> dividers = new ArrayList<>();

    private final JLabel eventCountLabel = new JLabel();
    private final JButton retryFailedButton = new JButton();
    private final JPanel activityListPanel = new JPanel();
    private final JScrollPane activityScrollPane;
    private final JPanel rootPanel;

    WebDavActivityPane(
            final PluginLocalization localization,
            final WebDavBackupWindow.HostActions actions,
            final WebDavBackupWindow.ThemePalette initialPalette) {
        this.localization = localization;
        this.actions = actions;

        eventCountLabel.setForeground(initialPalette.textMuted());
        eventCountLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));

        retryFailedButton.setName("webdav.retryFailed");
        retryFailedButton.setText(localization.text("window.button.retry-failed", "Retry Failed"));
        WebDavBackupTheme.styleSecondaryButton(retryFailedButton, initialPalette);
        retryFailedButton.addActionListener(ignored -> actions.retryAllFailed());

        activityListPanel.setName("webdav.activityList");
        activityListPanel.setLayout(new BoxLayout(activityListPanel, BoxLayout.Y_AXIS));
        activityListPanel.setBackground(initialPalette.rightBackground());
        activityListPanel.setOpaque(true);

        activityScrollPane = new JScrollPane(
                activityListPanel,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        activityScrollPane.setBorder(BorderFactory.createEmptyBorder());
        activityScrollPane.getViewport().setBackground(initialPalette.rightBackground());
        activityScrollPane.setBackground(initialPalette.rightBackground());

        this.rootPanel = buildPanel(initialPalette);
    }

    JPanel panel() {
        return rootPanel;
    }

    void applyTheme(final WebDavBackupWindow.ThemePalette palette) {
        for (JPanel panel : surfacePanels) {
            panel.setBackground(palette.rightBackground());
        }
        for (JLabel label : primaryLabels) {
            label.setForeground(palette.textPrimary());
        }
        for (JSeparator divider : dividers) {
            divider.setForeground(palette.border());
            divider.setBackground(palette.border());
        }
        eventCountLabel.setForeground(palette.textMuted());
        WebDavBackupTheme.styleSecondaryButton(retryFailedButton, palette);
        activityListPanel.setBackground(palette.rightBackground());
        activityScrollPane.setBackground(palette.rightBackground());
        activityScrollPane.getViewport().setBackground(palette.rightBackground());
    }

    void refresh(final List<WebDavSyncEvent> events, final WebDavBackupWindow.ThemePalette palette) {
        final boolean hasFailed =
                events.stream().anyMatch(e -> e.status() == WebDavSyncEvent.Status.FAILED && e.retryable());
        retryFailedButton.setEnabled(hasFailed);
        eventCountLabel.setText(
                events.isEmpty()
                        ? localization.text("window.activity.empty-count", "No recent events")
                        : localization.format("window.activity.count", events.size()));

        activityListPanel.removeAll();
        if (events.isEmpty()) {
            final JLabel empty =
                    new JLabel(localization.text("window.activity.empty", "No sync activity recorded yet."));
            empty.setForeground(palette.textMuted());
            empty.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            empty.setBorder(BorderFactory.createEmptyBorder(16, 4, 16, 4));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            activityListPanel.add(empty);
        } else {
            for (int i = 0; i < events.size(); i++) {
                if (i > 0) {
                    activityListPanel.add(WebDavBackupTheme.horizontalDivider(palette));
                }
                activityListPanel.add(buildEventRow(events.get(i), palette));
            }
        }
        activityListPanel.add(Box.createVerticalGlue());
        activityListPanel.revalidate();
        activityListPanel.repaint();
    }

    private JPanel buildPanel(final WebDavBackupWindow.ThemePalette palette) {
        final JPanel panel = new JPanel(new BorderLayout(0, 8));
        registerSurface(panel, palette);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 4, 4, 4));

        final JPanel header = new JPanel(new BorderLayout(8, 0));
        registerSurface(header, palette);

        final JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        registerSurface(titleBox, palette);

        final JLabel activityTitle = new JLabel(localization.text("window.section.activity", "Recent Sync Activity"));
        activityTitle.setForeground(palette.textPrimary());
        primaryLabels.add(activityTitle);
        activityTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        titleBox.add(activityTitle);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(eventCountLabel);

        header.add(titleBox, BorderLayout.CENTER);
        header.add(retryFailedButton, BorderLayout.EAST);

        final JPanel headerWrapper = new JPanel(new BorderLayout(0, 8));
        registerSurface(headerWrapper, palette);
        headerWrapper.add(header, BorderLayout.CENTER);
        final JSeparator separator = WebDavBackupTheme.horizontalDivider(palette);
        dividers.add(separator);
        headerWrapper.add(separator, BorderLayout.SOUTH);

        panel.add(headerWrapper, BorderLayout.NORTH);
        panel.add(activityScrollPane, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildEventRow(final WebDavSyncEvent event, final WebDavBackupWindow.ThemePalette palette) {
        final JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setBackground(palette.rightBackground());
        card.setBorder(BorderFactory.createEmptyBorder(10, 2, 10, 2));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JPanel topLine = new JPanel(new BorderLayout(8, 0));
        topLine.setBackground(palette.rightBackground());

        final JLabel nameLabel = new JLabel(event.fileName());
        nameLabel.setForeground(palette.textPrimary());
        nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        final JLabel timeLabel = new JLabel(EVENT_TIME.format(event.timestamp()));
        timeLabel.setForeground(palette.textMuted());
        timeLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));

        topLine.add(nameLabel, BorderLayout.CENTER);
        topLine.add(timeLabel, BorderLayout.EAST);
        card.add(topLine, BorderLayout.NORTH);

        if (event.status() == WebDavSyncEvent.Status.SUCCESS) {
            final String detailText = event.sizeBytes() > 0
                    ? localization.format(
                            "window.activity.uploaded-size", WebDavBackupTheme.formatSize(event.sizeBytes()))
                    : localization.text("window.activity.uploaded", "Uploaded");
            final JLabel okLabel = new JLabel(detailText);
            okLabel.setForeground(palette.textMuted());
            okLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            card.add(okLabel, BorderLayout.CENTER);
        } else {
            final JPanel bottomLine = new JPanel(new BorderLayout(8, 0));
            bottomLine.setBackground(palette.rightBackground());

            final JTextArea errorText = new JTextArea(event.detail());
            errorText.setEditable(false);
            errorText.setFocusable(false);
            errorText.setLineWrap(true);
            errorText.setWrapStyleWord(true);
            errorText.setOpaque(false);
            errorText.setForeground(palette.errorForeground());
            errorText.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            errorText.setBorder(BorderFactory.createEmptyBorder());
            errorText.setSize(new Dimension(210, Short.MAX_VALUE));
            final Dimension wrappedSize = errorText.getPreferredSize();
            errorText.setPreferredSize(new Dimension(210, wrappedSize.height));
            bottomLine.add(errorText, BorderLayout.CENTER);

            if (event.retryable()) {
                final JButton retryButton = new JButton(localization.text("window.button.retry", "Retry"));
                retryButton.setName("webdav.retry." + event.id());
                WebDavBackupTheme.styleSecondaryButton(retryButton, palette);
                retryButton.addActionListener(ignored -> actions.retryEvent(event.id()));
                final JPanel btnWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
                btnWrap.setBackground(palette.rightBackground());
                btnWrap.add(retryButton);
                bottomLine.add(btnWrap, BorderLayout.EAST);
            }
            card.add(bottomLine, BorderLayout.CENTER);
        }

        final int maxHeight = card.getPreferredSize().height + 8;
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, maxHeight));
        return card;
    }

    private void registerSurface(final JPanel panel, final WebDavBackupWindow.ThemePalette palette) {
        panel.setBackground(palette.rightBackground());
        surfacePanels.add(panel);
    }
}
