package dev.turboism.plugin.boundingboxwarpmirror.ui;

import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicArrowButton;

/**
 * Modal direction chooser for the BoundingBox overlay mirror, reusing the legacy
 * visual design: a 3x3 cross of {@link BasicArrowButton}s (button placed on the
 * side the mirror lands on, arrow pointing outward in the copy direction), and a
 * "preserve child objects" box centered above OK/Cancel. OK stays disabled until
 * a direction is picked. Cancelling performs no write.
 */
public final class MirrorDirectionDialog extends JDialog {

    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";
    private static final int DIRECTION_BUTTON_SIZE = 42;
    private static final int GRID_GAP = 6;

    /** Theme-resolved colors for direction chooser buttons. */
    record DirectionColors(
            Color defaultBackground,
            Color hoverBackground,
            Color selectedBackground,
            Color defaultBorder,
            Color selectedBorder) {}

    /**
     * User's confirmed choice: direction plus the preserve-descendants flag.
     *
     * @param direction the direction
     * @param preserveDescendants whether preserve descendants is enabled
     */
    public record Choice(WarpMirrorDirection direction, boolean preserveDescendants) {
        /**
         * Creates a new {@code Choice} instance.
         *
         * @param direction the direction
         * @param preserveDescendants whether preserve descendants is enabled
         */
        public Choice {
            direction = Objects.requireNonNull(direction, "direction");
        }
    }

    /** Preserve children. */
    private final JCheckBox preserveChildren;
    /** Direction buttons. */
    private final List<BasicArrowButton> directionButtons = new ArrayList<>(4);
    /** Selected button. */
    private final AtomicReference<BasicArrowButton> selectedButton = new AtomicReference<>();
    /** Hovered button. */
    private final AtomicReference<BasicArrowButton> hoveredButton = new AtomicReference<>();
    /** Look and feel listener. */
    private final PropertyChangeListener lookAndFeelListener;
    /** Listener registered. */
    private boolean listenerRegistered;
    /** Result. */
    private Choice result;

    /**
     * Creates a new {@code MirrorDirectionDialog} instance.
     *
     * @param localization the localization
     */
    public MirrorDirectionDialog(final PluginLocalization localization) {
        this(localization, true, ignored -> {});
    }

    /**
     * Creates a new {@code MirrorDirectionDialog} instance.
     *
     * @param localization the localization
     * @param initialPreserveDescendants whether initial preserve descendants is enabled
     */
    public MirrorDirectionDialog(final PluginLocalization localization, final boolean initialPreserveDescendants) {
        this(localization, initialPreserveDescendants, ignored -> {});
    }

    /**
     * Creates a new {@code MirrorDirectionDialog} instance.
     *
     * @param localization the localization
     * @param initialPreserveDescendants whether initial preserve descendants is enabled
     * @param onPreserveDescendantsChanged the on preserve descendants changed
     */
    public MirrorDirectionDialog(
            final PluginLocalization localization,
            final boolean initialPreserveDescendants,
            final Consumer<Boolean> onPreserveDescendantsChanged) {
        super(TurboismWindowFactory.editorOwner(), localization.text("dialog.title"), ModalityType.APPLICATION_MODAL);
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(onPreserveDescendantsChanged, "onPreserveDescendantsChanged");
        TurboismWindowFactory.style(this);
        setResizable(false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        final JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        final JButton confirm = new JButton(localization.text("dialog.ok"));
        confirm.setEnabled(false);
        final AtomicReference<WarpMirrorDirection> selected = new AtomicReference<>();
        lookAndFeelListener = event -> {
            if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
                if (SwingUtilities.isEventDispatchThread()) {
                    restyleDirections(directionButtons, hoveredButton.get(), selectedButton);
                } else {
                    SwingUtilities.invokeLater(
                            () -> restyleDirections(directionButtons, hoveredButton.get(), selectedButton));
                }
            }
        };
        UIManager.addPropertyChangeListener(lookAndFeelListener);
        listenerRegistered = true;

        // Button position marks the side the mirror lands on; the arrow points
        // outward from the center, in the direction the copy travels.
        final JPanel grid = new JPanel(new GridLayout(3, 3, GRID_GAP, GRID_GAP));
        grid.setOpaque(false);
        grid.add(placeholder());
        grid.add(directionButton(
                BasicArrowButton.NORTH,
                "dialog.direction.bottomToTop",
                localization,
                WarpMirrorDirection.BOTTOM_TO_TOP,
                selected,
                confirm));
        grid.add(placeholder());
        grid.add(directionButton(
                BasicArrowButton.WEST,
                "dialog.direction.rightToLeft",
                localization,
                WarpMirrorDirection.RIGHT_TO_LEFT,
                selected,
                confirm));
        grid.add(placeholder());
        grid.add(directionButton(
                BasicArrowButton.EAST,
                "dialog.direction.leftToRight",
                localization,
                WarpMirrorDirection.LEFT_TO_RIGHT,
                selected,
                confirm));
        grid.add(placeholder());
        grid.add(directionButton(
                BasicArrowButton.SOUTH,
                "dialog.direction.topToBottom",
                localization,
                WarpMirrorDirection.TOP_TO_BOTTOM,
                selected,
                confirm));
        grid.add(placeholder());
        // Keep the 3x3 grid at its preferred size so cells stay square; a
        // stretched CENTER cell would widen them into rectangles.
        final JPanel gridHolder = new JPanel(new java.awt.GridBagLayout());
        gridHolder.setOpaque(false);
        gridHolder.add(grid);

        preserveChildren = new JCheckBox(localization.text("dialog.preserveChildren"), initialPreserveDescendants);
        preserveChildren.setToolTipText(localization.text("dialog.preserveChildren.tooltip"));
        preserveChildren.addActionListener(event -> onPreserveDescendantsChanged.accept(preserveChildren.isSelected()));

        confirm.addActionListener(event -> {
            final WarpMirrorDirection direction = selected.get();
            if (direction == null) {
                return;
            }
            result = new Choice(direction, preserveChildren.isSelected());
            dispose();
        });
        final JButton cancel = new JButton(localization.text("dialog.cancel"));
        cancel.addActionListener(event -> dispose());
        final JPanel optionRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        optionRow.add(preserveChildren);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        actions.add(confirm);
        actions.add(cancel);
        final JPanel footer = new JPanel();
        footer.setLayout(new javax.swing.BoxLayout(footer, javax.swing.BoxLayout.Y_AXIS));
        footer.add(optionRow);
        footer.add(actions);

        root.add(gridHolder, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(confirm);
        getRootPane()
                .registerKeyboardAction(
                        event -> dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setMinimumSize(new Dimension(280, 0));
        setLocationRelativeTo(getOwner());
    }

    private BasicArrowButton directionButton(
            final int arrowDirection,
            final String tooltipKey,
            final PluginLocalization localization,
            final WarpMirrorDirection direction,
            final AtomicReference<WarpMirrorDirection> selected,
            final JButton confirm) {
        final Dimension size = new Dimension(DIRECTION_BUTTON_SIZE, DIRECTION_BUTTON_SIZE);
        final BasicArrowButton button = new BasicArrowButton(arrowDirection) {
            @Override
            public Dimension getPreferredSize() {
                return size;
            }

            @Override
            public Dimension getMinimumSize() {
                return size;
            }

            @Override
            public Dimension getMaximumSize() {
                return size;
            }
        };
        button.setToolTipText(localization.text(tooltipKey));
        button.setFocusable(false);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.putClientProperty("hovered", Boolean.FALSE);
        directionButtons.add(button);
        button.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent event) {
                button.putClientProperty("hovered", Boolean.TRUE);
                hoveredButton.set(button);
                restyleDirections(directionButtons, button, selectedButton);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent event) {
                button.putClientProperty("hovered", Boolean.FALSE);
                hoveredButton.compareAndSet(button, null);
                restyleDirections(directionButtons, hoveredButton.get(), selectedButton);
            }
        });
        button.addActionListener(event -> {
            selected.set(direction);
            selectedButton.set(button);
            confirm.setEnabled(true);
            restyleDirections(directionButtons, hoveredButton.get(), selectedButton);
        });
        restyle(button, false, false);
        return button;
    }

    private static void restyleDirections(
            final List<BasicArrowButton> buttons,
            final BasicArrowButton hoveredButton,
            final AtomicReference<BasicArrowButton> selectedButton) {
        final BasicArrowButton selected = selectedButton.get();
        for (BasicArrowButton button : buttons) {
            restyle(
                    button,
                    button == selected,
                    button == hoveredButton && button.getClientProperty("hovered") == Boolean.TRUE);
        }
    }

    private static void restyle(final BasicArrowButton button, final boolean selected, final boolean hovered) {
        final DirectionColors colors = resolveColors(TurboismThemeTokens.isDark());
        button.setBorder(BorderFactory.createLineBorder(
                selected ? colors.selectedBorder() : colors.defaultBorder(), selected ? 2 : 1));
        if (selected) {
            button.setBackground(colors.selectedBackground());
        } else if (hovered) {
            button.setBackground(colors.hoverBackground());
        } else {
            button.setBackground(colors.defaultBackground());
        }
    }

    static DirectionColors resolveColors(final boolean dark) {
        return new DirectionColors(
                TurboismThemeTokens.cardBackground(dark),
                TurboismThemeTokens.infoBanner(dark).background(),
                TurboismThemeTokens.errorBanner(dark).background(),
                TurboismThemeTokens.borderColor(dark),
                TurboismThemeTokens.errorForeground(dark));
    }

    private static Component placeholder() {
        final JPanel cell = new JPanel();
        cell.setOpaque(false);
        cell.setPreferredSize(new Dimension(DIRECTION_BUTTON_SIZE, DIRECTION_BUTTON_SIZE));
        cell.setFocusable(false);
        return cell;
    }

    @Override
    public void dispose() {
        if (listenerRegistered) {
            listenerRegistered = false;
            UIManager.removePropertyChangeListener(lookAndFeelListener);
        }
        super.dispose();
    }

    /**
     * Shows the dialog and returns the confirmed choice, empty when cancelled.
     *
     * @return the show dialog
     */
    public Optional<Choice> showDialog() {
        setVisible(true);
        return Optional.ofNullable(result);
    }
}
