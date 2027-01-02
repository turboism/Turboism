package dev.turboism.shell.shared;

import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Reusable {@link CardLayout} container that switches between a primary data scroll pane and a
 * centered empty or error state panel with an optional recovery action button.
 */
public final class TableEmptyState extends JPanel {
    private static final String CARD_CONTENT = "content";
    private static final String CARD_EMPTY = "empty";
    private static final int MESSAGE_WRAP_WIDTH_PX = 360;
    /** Layout switching between the content component and empty-state card. */
    private final CardLayout cards;
    /** Primary centered message label displayed in empty or error states. */
    private final JLabel messageLabel;
    /** Secondary detail label displayed beneath the primary message. */
    private final JLabel detailLabel;
    /** Optional recovery action button shown in empty or error states. */
    private final JButton actionButton;
    /** Callback invoked when the recovery action button is clicked. */
    private Runnable currentAction;
    /** Whether the empty-state card is currently visible instead of the content card. */
    private boolean showingEmpty;
    /** Whether the currently displayed empty state represents an error condition. */
    private boolean errorState;
    /** Unwrapped primary message string cached for theme and layout updates. */
    private String rawMessage = "";

    /**
     * Creates a new {@link TableEmptyState} instance.
     *
     * @param content the content
     */
    public TableEmptyState(final JComponent content) {
        super(new CardLayout());
        Objects.requireNonNull(content, "content");
        this.cards = (CardLayout) getLayout();

        this.messageLabel = new JLabel("", SwingConstants.CENTER);
        this.messageLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        this.messageLabel.setFont(this.messageLabel.getFont().deriveFont(Font.BOLD, 13f));

        this.detailLabel = new JLabel("", SwingConstants.CENTER);
        this.detailLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        this.detailLabel.setVisible(false);

        this.actionButton = new JButton();
        this.actionButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        this.actionButton.setVisible(false);
        this.actionButton.addActionListener(ignored -> {
            final Runnable action = currentAction;
            if (action != null) {
                action.run();
            }
        });

        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        stack.add(this.messageLabel);
        stack.add(Box.createVerticalStrut(6));
        stack.add(this.detailLabel);
        stack.add(Box.createVerticalStrut(12));
        stack.add(this.actionButton);

        final JPanel emptyCard = new JPanel(new GridBagLayout());
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.insets = new Insets(12, 12, 12, 12);
        emptyCard.add(stack, gbc);

        add(content, CARD_CONTENT);
        add(emptyCard, CARD_EMPTY);
        cards.show(this, CARD_CONTENT);
        applyThemeColors();
    }
    /** Displays the wrapped data scroll pane. */
    public void showContent() {
        showingEmpty = false;
        errorState = false;
        currentAction = null;
        actionButton.setVisible(false);
        cards.show(this, CARD_CONTENT);
    }
    /**
     * Displays a centered empty state message without an action button.
     *
     * @param message the message
     */
    public void showEmpty(final String message) {
        showEmpty(message, null, null);
    }
    /**
     * Displays a centered empty state message with an optional recovery button.
     *
     * @param message the message
     * @param actionLabel the action label
     * @param action the action
     */
    public void showEmpty(final String message, final String actionLabel, final Runnable action) {
        showState(message, null, actionLabel, action, false);
    }
    /**
     * Displays a centered error state with an optional detail line and retry button.
     *
     * @param message the message
     * @param detail the detail
     * @param actionLabel the action label
     * @param action the action
     */
    public void showError(final String message, final String detail, final String actionLabel, final Runnable action) {
        showState(message, detail, actionLabel, action, true);
    }

    /**
     * Returns whether showing empty.
     *
     * @return the result
     */
    public boolean isShowingEmpty() {
        return showingEmpty;
    }

    /**
     * Returns whether showing error.
     *
     * @return the result
     */
    public boolean isShowingError() {
        return showingEmpty && errorState;
    }

    /**
     * Handles current message.
     *
     * @return the result
     */
    public String currentMessage() {
        return rawMessage;
    }

    /**
     * Handles action button.
     *
     * @return the result
     */
    public JButton actionButton() {
        return actionButton;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (messageLabel != null) {
            applyThemeColors();
        }
    }

    private void showState(
            final String message,
            final String detail,
            final String actionLabel,
            final Runnable action,
            final boolean isError) {
        showingEmpty = true;
        errorState = isError;
        rawMessage = message == null ? "" : message;
        messageLabel.setText(wrapCentered(rawMessage));
        if (detail != null && !detail.isBlank()) {
            detailLabel.setText(wrapCentered(detail));
            detailLabel.setVisible(true);
        } else {
            detailLabel.setText("");
            detailLabel.setVisible(false);
        }
        currentAction = action;
        if (actionLabel != null && !actionLabel.isBlank() && action != null) {
            actionButton.setText(actionLabel);
            actionButton.setVisible(true);
        } else {
            actionButton.setVisible(false);
        }
        applyThemeColors();
        cards.show(this, CARD_EMPTY);
        revalidate();
        repaint();
    }

    private void applyThemeColors() {
        final boolean dark = ShellThemeTokens.isDark(this);
        messageLabel.setForeground(
                errorState ? ShellThemeTokens.errorForeground(dark) : ShellThemeTokens.mutedForeground(dark));
        detailLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
    }

    private static String wrapCentered(final String text) {
        return "<html><div style='text-align:center;width:" + MESSAGE_WRAP_WIDTH_PX + "px;'>"
                + ShellHtml.escape(text)
                + "</div></html>";
    }
}
