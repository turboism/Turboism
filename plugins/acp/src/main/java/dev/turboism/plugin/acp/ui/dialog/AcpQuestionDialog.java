package dev.turboism.plugin.acp.ui.dialog;

import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.ui.composer.AcpComposerPanel;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Modal Swing dialog presenting structured agent Q&amp;A prompts (single, multi-select, and freeform). */
public final class AcpQuestionDialog {

    private static final Dimension MINIMUM_SIZE = new Dimension(500, 260);
    private static final int MAX_SCROLL_HEIGHT = 340;
    private static final int PREVIEW_MAX_CHARS = 600;
    private static final int PILL_CORNER_ARC = 8;
    private static final int PILL_FILL_ALPHA = 36;
    private static final double PILL_LEADING_RATIO = 0.72;
    private static final double PILL_MAX_HEIGHT_SQUASH = 0.15;
    private static final int CARD_SLIDE_OFFSET_PX = 28;
    private static final String DIALOG_NAME = "turboism-acp.question";
    private static final String SUBMIT_NAME = "turboism-acp.question.submit";
    private static final String CANCEL_NAME = "turboism-acp.question.cancel";
    private static final String NEXT_NAME = "turboism-acp.question.next";
    private static final String BACK_NAME = "turboism-acp.question.back";

    private AcpQuestionDialog() {}

    /**
     * Displays the modal question dialog and returns the collected response or cancellation.
     *
     * @param owner parent frame
     * @param localization plugin localization bundle
     * @param request structured question request
     * @return submitted or cancelled response
     */
    public static AcpQuestion.Response show(
            final Frame owner, final PluginLocalization localization, final AcpQuestion.Request request) {
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(request, "request");
        if (request.items().isEmpty() || request.cancellation().isCancelled()) {
            return AcpQuestion.Response.CANCELLED;
        }
        final JDialog dialog = TurboismWindowFactory.dialog(owner, localization.text("question.title"), true);
        if (dialog == null) {
            return AcpQuestion.Response.CANCELLED;
        }
        final AtomicReference<AcpQuestion.Response> result = new AtomicReference<>(AcpQuestion.Response.CANCELLED);
        final var cancellation = request.cancellation().onCancel(() -> SwingUtilities.invokeLater(dialog::dispose));
        Session session = null;
        try {
            if (request.cancellation().isCancelled()) {
                return AcpQuestion.Response.CANCELLED;
            }
            dialog.setName(DIALOG_NAME);
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            dialog.setMinimumSize(MINIMUM_SIZE);
            session = new Session(localization, request, response -> {
                result.set(response);
                dialog.dispose();
            });
            SwingDialogShortcuts.installEscapeToDispose(dialog);
            dialog.setContentPane(session.root);
            dialog.getRootPane().setDefaultButton(session.primaryAction());
            dialog.pack();
            dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.ensureMinimumSize(dialog, MINIMUM_SIZE);
            dialog.setLocationRelativeTo(owner);
            dialog.setVisible(true);
            return request.cancellation().isCancelled() ? AcpQuestion.Response.CANCELLED : result.get();
        } finally {
            if (session != null) session.stopAnimations();
            cancellation.close();
            dialog.dispose();
        }
    }

    /**
     * Builds an interactive dialog session without displaying a modal window for testing.
     *
     * @param localization plugin localization bundle
     * @param request structured question request
     * @return initialized question session
     */
    public static Session createSessionForTest(
            final PluginLocalization localization, final AcpQuestion.Request request) {
        return new Session(localization, request, ignored -> {});
    }

    /** Stateful multi-step question flow hosting cards, step tabs, and navigation controls. */
    public static final class Session {
        /** Root Swing panel hosting the question dialog content. */
        public final JPanel root;
        /** Ordered question cards corresponding to request items. */
        public final List<QuestionCard> cards = new ArrayList<>();
        /** Button navigating to the previous question card. */
        public final JButton back = new JButton();
        /** Button navigating to the next question card. */
        public final JButton next = new JButton();
        /** Button submitting all collected answers. */
        public final JButton submit = new JButton();
        /** Button cancelling the question request. */
        public final JButton cancel = new JButton();

        private final PluginLocalization localization;
        private final List<JButton> stepTabs = new ArrayList<>();
        private final StepTabBar stepTabBar = new StepTabBar();
        private final SlidingCardHost cardHost = new SlidingCardHost();
        private final JLabel stepLabel = new JLabel();
        private int currentIndex = -1;

        /**
         * Creates a question dialog session for the given request.
         *
         * @param localization plugin localization bundle
         * @param request structured question request
         * @param onComplete callback invoked with the final response or cancellation
         */
        public Session(
                final PluginLocalization localization,
                final AcpQuestion.Request request,
                final java.util.function.Consumer<AcpQuestion.Response> onComplete) {
            this.localization = Objects.requireNonNull(localization, "localization");
            this.root = new JPanel(new BorderLayout(0, 8));
            root.setBorder(BorderFactory.createEmptyBorder(14, 18, 10, 18));

            final JPanel headerBar = new JPanel(new BorderLayout(8, 6));
            headerBar.setOpaque(false);
            if (request.items().size() > 1) {
                for (int i = 0; i < request.items().size(); i++) {
                    final int idx = i;
                    final AcpQuestion.Item item = request.items().get(i);
                    final String label =
                            item.header().isEmpty() ? String.valueOf(i + 1) : (i + 1) + ". " + item.header();
                    final JButton tab = new AcpComposerPanel.OptionButton(label);
                    tab.setFont(tab.getFont().deriveFont(Font.PLAIN));
                    tab.setContentAreaFilled(false);
                    tab.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
                    tab.putClientProperty("html.disable", true);
                    tab.putClientProperty(AcpComposerPanel.SHARED_PILL_HOST_PROPERTY, Boolean.TRUE);
                    tab.addActionListener(ignored -> showCard(idx));
                    stepTabs.add(tab);
                    stepTabBar.add(tab);
                }
                headerBar.add(stepTabBar, BorderLayout.CENTER);
                stepLabel.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
                stepLabel.setForeground(AcpChatTheme.muted());
                headerBar.add(stepLabel, BorderLayout.EAST);
                root.add(headerBar, BorderLayout.NORTH);
            }

            cardHost.setOpaque(false);
            for (int i = 0; i < request.items().size(); i++) {
                final QuestionCard card =
                        new QuestionCard(localization, request.items().get(i), this::refreshState);
                cards.add(card);
                cardHost.add(card.panel, String.valueOf(i));
            }
            root.add(cardHost, BorderLayout.CENTER);

            cancel.setName(CANCEL_NAME);
            cancel.setText(localization.text("question.cancel"));
            AcpThemeControls.styleButton(cancel, AcpThemeControls.ButtonVariant.SECONDARY);
            cancel.addActionListener(ignored -> onComplete.accept(AcpQuestion.Response.CANCELLED));

            back.setName(BACK_NAME);
            back.setText(localization.text("question.back"));
            AcpThemeControls.styleButton(back, AcpThemeControls.ButtonVariant.SECONDARY);
            back.addActionListener(ignored -> showCard(currentIndex - 1));

            next.setName(NEXT_NAME);
            next.setText(localization.text("question.next"));
            AcpThemeControls.styleButton(next, AcpThemeControls.ButtonVariant.PRIMARY);
            next.addActionListener(ignored -> showCard(currentIndex + 1));

            submit.setName(SUBMIT_NAME);
            submit.setText(localization.text("question.submit"));
            AcpThemeControls.styleButton(submit, AcpThemeControls.ButtonVariant.PRIMARY);
            submit.addActionListener(ignored -> onComplete.accept(collectResponse()));

            final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
            buttons.setOpaque(false);
            buttons.add(cancel);
            if (request.items().size() > 1) {
                buttons.add(back);
                buttons.add(next);
            }
            buttons.add(submit);
            root.add(buttons, BorderLayout.SOUTH);

            AcpThemeControls.applyThemeTree(root);
            showCard(0);
            refreshState();
        }

        /**
         * Returns the primary action button for the active card ({@code next} or {@code submit}).
         *
         * @return current primary action button
         */
        public JButton primaryAction() {
            return currentIndex + 1 < cards.size() ? next : submit;
        }

        /**
         * Collects answers from every question card into a non-cancelled response.
         *
         * @return aggregated question response
         */
        public AcpQuestion.Response collectResponse() {
            final List<AcpQuestion.Answer> answers = new ArrayList<>(cards.size());
            for (QuestionCard card : cards) {
                answers.add(card.toAnswer());
            }
            return new AcpQuestion.Response(false, answers);
        }

        /** Stops all active tab and card transition animations. */
        public void stopAnimations() {
            stepTabBar.stopAnimations();
            cardHost.stopAnimations();
        }

        private void showCard(final int index) {
            if (index < 0 || index >= cards.size()) return;
            final int previousIndex = currentIndex;
            final boolean animate = previousIndex >= 0 && previousIndex != index;
            final int direction = index > previousIndex ? 1 : -1;
            final int durationMs = AcpMotion.effectiveDurationMs(AcpMotion.TAB_PILL_MS, AcpMotion.TAB_PILL_KEYBOARD_MS);
            if (animate) {
                cardHost.captureOutgoingFrame();
            }
            currentIndex = index;
            ((CardLayout) cardHost.getLayout()).show(cardHost, String.valueOf(index));
            if (animate) {
                cardHost.startTransition(direction, durationMs);
            }
            if (cards.size() > 1) {
                stepLabel.setText(localization.format("question.step-of", index + 1, cards.size()));
            }
            for (int i = 0; i < stepTabs.size(); i++) {
                stepTabs.get(i).putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, i == index);
                stepTabs.get(i).repaint();
            }
            if (index < stepTabs.size()) {
                stepTabBar.selectTab(stepTabs.get(index), animate, durationMs);
            }
            refreshState();
            cards.get(index).focusDefaultControl();
        }

        private void refreshState() {
            final boolean multiStep = cards.size() > 1;
            final boolean onLast = currentIndex + 1 >= cards.size();
            if (multiStep) {
                back.setEnabled(currentIndex > 0);
                next.setVisible(!onLast);
                next.setEnabled(cards.get(currentIndex).isSatisfied());
            }
            submit.setVisible(!multiStep || onLast);
            boolean allSatisfied = true;
            for (QuestionCard card : cards) {
                if (!card.isSatisfied()) {
                    allSatisfied = false;
                    break;
                }
            }
            submit.setEnabled(allSatisfied);
            final var rootPane = SwingUtilities.getRootPane(root);
            if (rootPane != null) {
                rootPane.setDefaultButton(primaryAction());
            }
        }
    }

    /** Paints a single stretching selection pill shared across all step tab buttons. */
    private static final class StepTabBar extends JPanel {
        private final AcpMotion.Track pillLeft = new AcpMotion.Track(-1.0);
        private final AcpMotion.Track pillRight = new AcpMotion.Track(-1.0);
        private JButton activeTab;
        private double restingWidth;
        private boolean initialized;

        private StepTabBar() {
            super(new FlowLayout(FlowLayout.LEFT, 4, 0));
            setOpaque(false);
        }

        public void selectTab(final JButton target, final boolean animate, final int durationMs) {
            activeTab = target;
            if (target == null || target.getWidth() <= 0) {
                initialized = false;
                repaint();
                return;
            }
            final double nextLeft = target.getX();
            final double nextRight = target.getX() + target.getWidth();
            restingWidth = target.getWidth();
            if (!animate || !initialized || AcpMotion.isReduceMotion()) {
                pillLeft.snapTo(nextLeft);
                pillRight.snapTo(nextRight);
                initialized = true;
                repaint();
                return;
            }
            final boolean movingRight = nextLeft >= pillLeft.value();
            final int leadingMs = Math.max(1, (int) Math.round(durationMs * PILL_LEADING_RATIO));
            if (movingRight) {
                pillRight.animateTo(nextRight, leadingMs, AcpMotion.EMPHASIZED, this::repaint, this::repaint);
                pillLeft.animateTo(nextLeft, durationMs, AcpMotion.EASE_IN_OUT, this::repaint, this::repaint);
            } else {
                pillLeft.animateTo(nextLeft, leadingMs, AcpMotion.EMPHASIZED, this::repaint, this::repaint);
                pillRight.animateTo(nextRight, durationMs, AcpMotion.EASE_IN_OUT, this::repaint, this::repaint);
            }
        }

        public void stopAnimations() {
            pillLeft.stop();
            pillRight.stop();
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            if (activeTab == null || activeTab.getWidth() <= 0 || activeTab.getHeight() <= 0) return;
            if (!initialized) {
                pillLeft.snapTo(activeTab.getX());
                pillRight.snapTo(activeTab.getX() + activeTab.getWidth());
                restingWidth = activeTab.getWidth();
                initialized = true;
            } else if (!pillLeft.isRunning() && !pillRight.isRunning()) {
                pillLeft.snapTo(activeTab.getX());
                pillRight.snapTo(activeTab.getX() + activeTab.getWidth());
                restingWidth = activeTab.getWidth();
            }
            final double left = Math.min(pillLeft.value(), pillRight.value());
            final double right = Math.max(pillLeft.value(), pillRight.value());
            final int x = (int) Math.round(left);
            final int width = Math.max(1, (int) Math.round(right - left));
            final double stretch = restingWidth > 0.0 ? Math.max(0.0, (width - restingWidth) / restingWidth) : 0.0;
            final double squash = Math.min(PILL_MAX_HEIGHT_SQUASH, stretch * PILL_MAX_HEIGHT_SQUASH);
            final int baseHeight = activeTab.getHeight();
            final int height = Math.max(2, (int) Math.round(baseHeight * (1.0 - squash)));
            final int y = activeTab.getY() + (baseHeight - height) / 2;

            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                final Color accent = AcpChatTheme.accent();
                g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), PILL_FILL_ALPHA));
                g.fillRoundRect(x, y, width, height, PILL_CORNER_ARC, PILL_CORNER_ARC);
                g.setColor(accent);
                g.drawRoundRect(x, y, width - 1, height - 1, PILL_CORNER_ARC, PILL_CORNER_ARC);
            } finally {
                g.dispose();
            }
        }
    }

    /** Card host that slides and crossfades outgoing and incoming question cards directionally. */
    private static final class SlidingCardHost extends JPanel {
        private final AcpMotion.Track transition = new AcpMotion.Track(1.0);
        private BufferedImage outgoingSnapshot;
        private int slideDirection = 1;

        private SlidingCardHost() {
            super(new CardLayout());
            setOpaque(false);
        }

        public void captureOutgoingFrame() {
            final int width = getWidth();
            final int height = getHeight();
            if (width <= 0 || height <= 0) {
                outgoingSnapshot = null;
                return;
            }
            final BufferedImage snapshot = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = snapshot.createGraphics();
            try {
                super.paint(g);
            } finally {
                g.dispose();
            }
            outgoingSnapshot = snapshot;
        }

        public void startTransition(final int direction, final int durationMs) {
            slideDirection = direction >= 0 ? 1 : -1;
            transition.snapTo(0.0);
            final AcpMotion.Curve curve = AcpMotion.isReduceMotion() ? AcpMotion.LINEAR : AcpMotion.EMPHASIZED;
            transition.animateTo(1.0, durationMs, curve, this::repaint, () -> {
                outgoingSnapshot = null;
                repaint();
            });
        }

        public void stopAnimations() {
            transition.snapTo(1.0);
            outgoingSnapshot = null;
        }

        @Override
        public void paint(final Graphics graphics) {
            if (!transition.isRunning() || outgoingSnapshot == null) {
                super.paint(graphics);
                return;
            }
            final double progress = AcpMotion.clamp01(transition.value());
            final boolean reduceMotion = AcpMotion.isReduceMotion();
            final float outAlpha = AcpMotion.exitAlpha(progress);
            final float inAlpha = AcpMotion.enterAlpha(progress);
            final int outOffset =
                    reduceMotion ? 0 : (int) Math.round(-slideDirection * CARD_SLIDE_OFFSET_PX * progress);
            final int inOffset =
                    reduceMotion ? 0 : (int) Math.round(slideDirection * CARD_SLIDE_OFFSET_PX * (1.0 - progress));

            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.clipRect(0, 0, getWidth(), getHeight());
                if (outAlpha > 0.0F) {
                    g.setComposite(AlphaComposite.SrcOver.derive(outAlpha));
                    g.drawImage(outgoingSnapshot, outOffset, 0, null);
                }
                if (inAlpha > 0.0F) {
                    g.setComposite(AlphaComposite.SrcOver.derive(inAlpha));
                    g.translate(inOffset, 0);
                    super.paint(g);
                }
            } finally {
                g.dispose();
            }
        }
    }

    /** Single-question card rendering prompt text, choice controls, and optional custom input. */
    public static final class QuestionCard {
        /** Question item rendered by this card. */
        public final AcpQuestion.Item item;
        /** Root panel for this question card. */
        public final JPanel panel = new JPanel(new BorderLayout(0, 10));
        /** Radio buttons for single-select options. */
        public final List<JRadioButton> radioButtons = new ArrayList<>();
        /** Checkboxes for multi-select options. */
        public final List<JCheckBox> checkBoxes = new ArrayList<>();
        /** Radio button selecting the custom "other" input when present. */
        public JRadioButton otherRadio;
        /** Optional text or password field for custom freeform input. */
        public final JTextField customField;

        /**
         * Creates a question card for a single request item.
         *
         * @param localization plugin localization bundle
         * @param item question item descriptor
         * @param onChange callback invoked whenever selection or input changes
         */
        public QuestionCard(
                final PluginLocalization localization, final AcpQuestion.Item item, final Runnable onChange) {
            this.item = item;
            panel.setOpaque(false);

            final JPanel top = new JPanel();
            top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
            top.setOpaque(false);
            if (!item.header().isEmpty()) {
                final JLabel headerLabel = new JLabel(item.header());
                headerLabel.putClientProperty("html.disable", true);
                headerLabel.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
                headerLabel.setFont(headerLabel.getFont().deriveFont(Font.BOLD));
                headerLabel.setForeground(AcpChatTheme.accent());
                headerLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
                top.add(headerLabel);
                top.add(Box.createVerticalStrut(4));
            }
            final JTextArea promptArea = new JTextArea(item.question());
            promptArea.setEditable(false);
            promptArea.setLineWrap(true);
            promptArea.setWrapStyleWord(true);
            promptArea.setOpaque(false);
            promptArea.setBorder(BorderFactory.createEmptyBorder());
            promptArea.setFont(promptArea
                    .getFont()
                    .deriveFont(Font.BOLD, promptArea.getFont().getSize2D() + 1.0F));
            promptArea.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(promptArea);
            panel.add(top, BorderLayout.NORTH);

            final JPanel body = new JPanel();
            body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
            body.setOpaque(false);

            final ButtonGroup singleGroup = item.multiSelect() ? null : new ButtonGroup();
            for (AcpQuestion.Option option : item.options()) {
                final JPanel row = new JPanel();
                row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
                row.setOpaque(false);
                row.setAlignmentX(Component.LEFT_ALIGNMENT);
                row.setBorder(BorderFactory.createEmptyBorder(3, 0, 5, 4));

                if (item.multiSelect()) {
                    final JCheckBox check = new JCheckBox(option.label());
                    check.putClientProperty("html.disable", true);
                    check.setOpaque(false);
                    check.setContentAreaFilled(false);
                    check.setFont(check.getFont().deriveFont(Font.BOLD));
                    check.setAlignmentX(Component.LEFT_ALIGNMENT);
                    check.addActionListener(ignored -> onChange.run());
                    checkBoxes.add(check);
                    row.add(check);
                } else {
                    final JRadioButton radio = new JRadioButton(option.label());
                    radio.putClientProperty("html.disable", true);
                    radio.setOpaque(false);
                    radio.setContentAreaFilled(false);
                    radio.setFont(radio.getFont().deriveFont(Font.BOLD));
                    radio.setAlignmentX(Component.LEFT_ALIGNMENT);
                    radio.addActionListener(ignored -> onChange.run());
                    singleGroup.add(radio);
                    radioButtons.add(radio);
                    row.add(radio);
                }

                if (!option.description().isEmpty()) {
                    final JTextArea desc = new JTextArea(option.description());
                    desc.setEditable(false);
                    desc.setLineWrap(true);
                    desc.setWrapStyleWord(true);
                    desc.setOpaque(false);
                    desc.setBorder(BorderFactory.createEmptyBorder(2, 22, 0, 4));
                    desc.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
                    desc.setForeground(AcpChatTheme.muted());
                    desc.setAlignmentX(Component.LEFT_ALIGNMENT);
                    row.add(desc);
                }

                if (!option.preview().isEmpty()) {
                    final String slice = option.preview().length() > PREVIEW_MAX_CHARS
                            ? option.preview().substring(0, PREVIEW_MAX_CHARS) + "\n…"
                            : option.preview();
                    final JTextArea preview = new JTextArea(slice);
                    preview.setEditable(false);
                    preview.setLineWrap(true);
                    preview.setWrapStyleWord(false);
                    preview.setOpaque(false);
                    preview.setFont(new Font(
                            Font.MONOSPACED,
                            Font.PLAIN,
                            Math.max(11, preview.getFont().getSize() - 1)));
                    preview.setBorder(BorderFactory.createCompoundBorder(
                            AcpThemeControls.dynamicLineBorder(), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
                    preview.setAlignmentX(Component.LEFT_ALIGNMENT);
                    row.add(Box.createVerticalStrut(4));
                    row.add(preview);
                }
                body.add(row);
            }

            if (item.allowOther()) {
                final String placeholder = item.placeholder().isEmpty()
                        ? localization.text("question.other-placeholder")
                        : item.placeholder();
                customField =
                        item.secret() ? new JPasswordField(28) : new AcpComposerPanel.PromptSearchField(placeholder);
                AcpThemeControls.styleTextField(customField);
                customField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
                customField.setAlignmentX(Component.LEFT_ALIGNMENT);

                if (!item.options().isEmpty() && !item.multiSelect()) {
                    otherRadio = new JRadioButton(localization.text("question.other-option"));
                    otherRadio.putClientProperty("html.disable", true);
                    otherRadio.setOpaque(false);
                    otherRadio.setContentAreaFilled(false);
                    otherRadio.setAlignmentX(Component.LEFT_ALIGNMENT);
                    singleGroup.add(otherRadio);
                    otherRadio.addActionListener(ignored -> {
                        if (otherRadio.isSelected()) customField.requestFocusInWindow();
                        onChange.run();
                    });
                    body.add(otherRadio);
                    body.add(Box.createVerticalStrut(4));
                }

                customField.getDocument().addDocumentListener(new DocumentListener() {
                    @Override
                    public void insertUpdate(final DocumentEvent event) {
                        activateOtherOnType();
                    }

                    @Override
                    public void removeUpdate(final DocumentEvent event) {
                        onChange.run();
                    }

                    @Override
                    public void changedUpdate(final DocumentEvent event) {
                        onChange.run();
                    }

                    private void activateOtherOnType() {
                        if (otherRadio != null
                                && !otherRadio.isSelected()
                                && !customText().isEmpty()) {
                            otherRadio.setSelected(true);
                        }
                        onChange.run();
                    }
                });
                body.add(customField);
            } else {
                customField = null;
            }

            if (!item.multiSelect() && !radioButtons.isEmpty() && item.options().size() > 0) {
                radioButtons.get(0).setSelected(true);
            }

            final JScrollPane scroll = new JScrollPane(
                    body, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            AcpThemeControls.configureScrollPane(scroll, true);
            final Dimension pref = body.getPreferredSize();
            scroll.setPreferredSize(new Dimension(460, Math.min(MAX_SCROLL_HEIGHT, Math.max(80, pref.height + 8))));
            panel.add(scroll, BorderLayout.CENTER);
        }

        /** Moves keyboard focus to the default interactive control on this card. */
        public void focusDefaultControl() {
            if (customField != null && item.options().isEmpty()) {
                customField.requestFocusInWindow();
            } else if (!radioButtons.isEmpty()) {
                radioButtons.get(0).requestFocusInWindow();
            } else if (!checkBoxes.isEmpty()) {
                checkBoxes.get(0).requestFocusInWindow();
            }
        }

        /**
         * Returns trimmed freeform text entered in the custom input field.
         *
         * @return trimmed custom input, or empty string when absent
         */
        public String customText() {
            if (customField == null) return "";
            if (customField instanceof JPasswordField pw) {
                return new String(pw.getPassword()).strip();
            }
            return customField.getText().strip();
        }

        /**
         * Reports whether this card satisfies its required answer constraints.
         *
         * @return {@code true} when an answer is provided or empty answers are allowed
         */
        public boolean isSatisfied() {
            if (item.allowEmpty()) return true;
            if (item.multiSelect()) {
                for (JCheckBox box : checkBoxes) {
                    if (box.isSelected()) return true;
                }
                return !customText().isEmpty();
            }
            if (otherRadio != null && otherRadio.isSelected()) {
                return !customText().isEmpty();
            }
            for (JRadioButton radio : radioButtons) {
                if (radio.isSelected()) return true;
            }
            return item.options().isEmpty() && !customText().isEmpty();
        }

        /**
         * Converts the current control selections and custom text into an answer record.
         *
         * @return structured answer for this card
         */
        public AcpQuestion.Answer toAnswer() {
            final List<String> selected = new ArrayList<>();
            if (item.multiSelect()) {
                for (int i = 0; i < checkBoxes.size(); i++) {
                    if (checkBoxes.get(i).isSelected()) {
                        selected.add(item.options().get(i).label());
                    }
                }
                return new AcpQuestion.Answer(item.id(), item.header(), item.question(), selected, customText());
            }
            if (otherRadio != null && otherRadio.isSelected()) {
                return new AcpQuestion.Answer(item.id(), item.header(), item.question(), List.of(), customText());
            }
            for (int i = 0; i < radioButtons.size(); i++) {
                if (radioButtons.get(i).isSelected()) {
                    selected.add(item.options().get(i).label());
                    break;
                }
            }
            final String custom = item.options().isEmpty() ? customText() : "";
            return new AcpQuestion.Answer(item.id(), item.header(), item.question(), selected, custom);
        }
    }
}
