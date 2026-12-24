package dev.turboism.ui.filter;

import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.ui.toolbar.PaletteToolbarContributionDescriptor;
import dev.turboism.ui.toolbar.PaletteToolbarHostOperations;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.beans.PropertyChangeListener;
import java.net.URL;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Filter-box construction and toolbar contribution placement. */
final class ToolbarPlacement {
    final Container toolbar;
    final JComponent contribution;
    final JPanel wrapper;
    final Container originalParent;
    final int originalIndex;
    final Object originalConstraint;
    boolean attached = true;

    ToolbarPlacement(
            final Container toolbar,
            final JComponent contribution,
            final JPanel wrapper,
            final Container originalParent,
            final int originalIndex,
            final Object originalConstraint) {
        this.toolbar = toolbar;
        this.contribution = contribution;
        this.wrapper = wrapper;
        this.originalParent = originalParent;
        this.originalIndex = originalIndex;
        this.originalConstraint = originalConstraint;
    }

    boolean isCurrent() {
        return attached
                && (wrapper == null
                        ? contribution.getParent() == toolbar
                        : wrapper.getParent() == originalParent
                                && contribution.getParent() == wrapper
                                && toolbar.getParent() == wrapper);
    }

    void detach() {
        if (!attached) return;
        attached = false;
        if (wrapper == null) {
            toolbar.remove(contribution);
            toolbar.revalidate();
            toolbar.repaint();
            return;
        }
        wrapper.remove(contribution);
        wrapper.remove(toolbar);
        if (wrapper.getParent() == originalParent) {
            originalParent.remove(wrapper);
            if (originalConstraint != null) {
                originalParent.add(toolbar, originalConstraint);
            } else {
                originalParent.add(toolbar, Math.max(0, Math.min(originalIndex, originalParent.getComponentCount())));
            }
            originalParent.revalidate();
            originalParent.repaint();
        }
    }
}

final class FilterBox {
    final JPanel panel;
    final JTextField field;
    final JButton clearButton;

    FilterBox(final JPanel panel, final JTextField field, final JButton clearButton) {
        this.panel = panel;
        this.field = field;
        this.clearButton = clearButton;
    }
}

final class PaletteToolbarSupport {

    private PaletteToolbarSupport() {}

    static final String FILTER_PANEL_NAME = "turboismPaletteFilterPanel";

    static final String FILTER_FIELD_NAME = "turboismPaletteFilterField";

    static final String CLEAR_BUTTON_NAME = "turboismPaletteFilterClearButton";

    static final int FILTER_PANEL_WIDTH = 140;

    static final int FILTER_PANEL_HEIGHT = 26;

    static final int CLEAR_BUTTON_WIDTH = 20;

    static final int CLEAR_BUTTON_HEIGHT = 24;

    static final int TEXT_LEFT_INSET = 6;

    static final int TEXT_RIGHT_INSET = 28;

    static final String TOOLBAR_ROW_MARKER_KEY = "turboism.paletteFilter.toolbarRow";

    static final String TOOLBAR_BUTTON_NAME = "turboismPaletteToolbarButton";

    static final String TOOLBAR_BUTTON_MARKER_KEY = "turboism.paletteToolbar.button";

    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";
    private static final int FILTER_ROW_VERTICAL_PADDING = 2;
    private static final int FILTER_ROW_HORIZONTAL_PADDING = 4;
    private static final int FILTER_ROW_HEIGHT = FILTER_PANEL_HEIGHT + FILTER_ROW_VERTICAL_PADDING * 2;
    private static final int LOG_BUTTON_HGAP = 2;
    private static final int CLEAR_BUTTON_RIGHT_MARGIN = 4;
    private static final float CLEAR_BUTTON_FONT_SIZE = 13f;
    private static final int LOG_LEVEL_BUTTON_COUNT = 3;
    private static final Dimension FILTER_PANEL_SIZE = new Dimension(FILTER_PANEL_WIDTH, FILTER_PANEL_HEIGHT);
    private static final Dimension FILTER_ROW_SIZE = new Dimension(FILTER_PANEL_WIDTH, FILTER_ROW_HEIGHT);
    private static final Dimension FILTER_ROW_MAX_SIZE = new Dimension(Integer.MAX_VALUE, FILTER_ROW_HEIGHT);
    private static final Dimension CLEAR_BUTTON_SIZE = new Dimension(CLEAR_BUTTON_WIDTH, CLEAR_BUTTON_HEIGHT);
    private static final Insets FILTER_TEXT_MARGIN = new Insets(0, TEXT_LEFT_INSET, 0, TEXT_RIGHT_INSET);
    private static final Insets ZERO_INSETS = new Insets(0, 0, 0, 0);

    static int toolbarAlignment(final String anchor) {
        return switch (anchor) {
            case "start", "first" -> FlowLayout.LEFT;
            case "end", "last" -> FlowLayout.RIGHT;
            default -> throw new IllegalStateException("palette toolbar anchor is unsupported: " + anchor);
        };
    }

    static Color placeholderColor(final boolean dark) {
        return TurboismThemeTokens.textMuted(dark);
    }

    static Color clearButtonColor(final boolean dark) {
        return TurboismThemeTokens.textPrimary(dark);
    }

    /** Creates the filter box (placeholder field + clear button overlay). Pure Swing, ported from legacy. */
    static FilterBox createFilterBox(
            final String placeholder, final String initialText, final Consumer<String> onTextChanged) {
        final JPanel filterPanel = new JPanel(new BorderLayout());
        filterPanel.setName(FILTER_PANEL_NAME);
        filterPanel.setOpaque(false);
        filterPanel.setPreferredSize(FILTER_PANEL_SIZE);
        filterPanel.setMinimumSize(FILTER_PANEL_SIZE);
        filterPanel.setMaximumSize(FILTER_PANEL_SIZE);

        final JTextField filterField = new JTextField() {
            @Override
            protected void paintComponent(final Graphics graphics) {
                super.paintComponent(graphics);
                if (!getText().isEmpty() || isFocusOwner()) {
                    return;
                }
                final Graphics2D graphics2d = (Graphics2D) graphics.create();
                try {
                    graphics2d.setRenderingHint(
                            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    graphics2d.setColor(placeholderColor(TurboismThemeTokens.isDark()));
                    graphics2d.setFont(getFont());
                    final Insets insets = getInsets();
                    final FontMetrics fontMetrics = graphics2d.getFontMetrics();
                    final int textX = insets.left;
                    final int textY = (getHeight() - fontMetrics.getHeight()) / 2 + fontMetrics.getAscent();
                    graphics2d.drawString(placeholder, textX, textY);
                } finally {
                    graphics2d.dispose();
                }
            }
        };
        filterField.setName(FILTER_FIELD_NAME);
        filterField.setMargin(FILTER_TEXT_MARGIN);
        filterField.setToolTipText(placeholder);

        final JButton clearButton = new JButton("×") {
            private final PropertyChangeListener lookAndFeelListener = event -> {
                if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
                    if (SwingUtilities.isEventDispatchThread()) {
                        applyClearTheme();
                    } else {
                        SwingUtilities.invokeLater(this::applyClearTheme);
                    }
                }
            };
            private boolean listenerRegistered;

            private void applyClearTheme() {
                setForeground(clearButtonColor(TurboismThemeTokens.isDark()));
                repaint();
                if (filterField != null) {
                    filterField.repaint();
                }
            }

            @Override
            public void updateUI() {
                super.updateUI();
                setForeground(clearButtonColor(TurboismThemeTokens.isDark()));
            }

            @Override
            public void addNotify() {
                super.addNotify();
                if (!listenerRegistered) {
                    UIManager.addPropertyChangeListener(lookAndFeelListener);
                    listenerRegistered = true;
                }
                applyClearTheme();
            }

            @Override
            public void removeNotify() {
                if (listenerRegistered) {
                    listenerRegistered = false;
                    UIManager.removePropertyChangeListener(lookAndFeelListener);
                }
                super.removeNotify();
            }
        };
        clearButton.setName(CLEAR_BUTTON_NAME);
        clearButton.setFocusable(false);
        clearButton.setMargin(ZERO_INSETS);
        clearButton.setBorder(BorderFactory.createEmptyBorder());
        clearButton.setBorderPainted(false);
        clearButton.setContentAreaFilled(false);
        clearButton.setOpaque(false);
        clearButton.setFocusPainted(false);
        clearButton.setFont(filterField.getFont().deriveFont(Font.BOLD, CLEAR_BUTTON_FONT_SIZE));
        clearButton.setForeground(clearButtonColor(TurboismThemeTokens.isDark()));
        clearButton.setPreferredSize(CLEAR_BUTTON_SIZE);
        clearButton.setMinimumSize(CLEAR_BUTTON_SIZE);
        clearButton.addActionListener(event -> {
            filterField.setText("");
            filterField.requestFocusInWindow();
        });

        final JPanel fieldOverlay = new JPanel(null) {
            @Override
            public void doLayout() {
                final int width = getWidth();
                final int height = getHeight();
                filterField.setBounds(0, 0, width, height);
                final int buttonHeight = Math.min(CLEAR_BUTTON_HEIGHT, Math.max(0, height));
                final int buttonX = Math.max(0, width - CLEAR_BUTTON_WIDTH - CLEAR_BUTTON_RIGHT_MARGIN);
                final int buttonY = Math.max(0, (height - buttonHeight) / 2);
                clearButton.setBounds(buttonX, buttonY, CLEAR_BUTTON_WIDTH, buttonHeight);
            }
        };
        fieldOverlay.setOpaque(false);
        fieldOverlay.setPreferredSize(FILTER_PANEL_SIZE);
        fieldOverlay.setMinimumSize(FILTER_PANEL_SIZE);
        fieldOverlay.setMaximumSize(FILTER_PANEL_SIZE);
        fieldOverlay.add(filterField);
        fieldOverlay.add(clearButton);
        fieldOverlay.setComponentZOrder(clearButton, 0);
        fieldOverlay.setComponentZOrder(filterField, 1);
        filterPanel.add(fieldOverlay, BorderLayout.CENTER);

        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                update();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                update();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                update();
            }

            private void update() {
                onTextChanged.accept(filterField.getText());
            }
        });
        filterField.setText(initialText);
        return new FilterBox(filterPanel, filterField, clearButton);
    }

    /** Places the contribution in a dedicated row above the host toolbar to prevent icon overlap. */
    static ToolbarPlacement attachToolbarContribution(final Container toolbar, final JComponent contribution) {
        Objects.requireNonNull(toolbar, "toolbar");
        Objects.requireNonNull(contribution, "contribution");
        final Container parent = toolbar.getParent();
        if (parent == null) {
            toolbar.add(contribution, 0);
            toolbar.revalidate();
            toolbar.repaint();
            return new ToolbarPlacement(toolbar, contribution, null, null, -1, null);
        }

        final LayoutManager layout = parent.getLayout();
        final Object constraint =
                layout instanceof BorderLayout ? ((BorderLayout) layout).getConstraints(toolbar) : null;
        final int index = parent.getComponentZOrder(toolbar);
        final JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.putClientProperty(TOOLBAR_ROW_MARKER_KEY, Boolean.TRUE);

        parent.remove(toolbar);
        wrapper.add(contribution, BorderLayout.NORTH);
        wrapper.add(toolbar, BorderLayout.CENTER);
        if (constraint != null) {
            parent.add(wrapper, constraint);
        } else {
            parent.add(wrapper, Math.max(0, Math.min(index, parent.getComponentCount())));
        }
        parent.revalidate();
        parent.repaint();
        return new ToolbarPlacement(toolbar, contribution, wrapper, parent, index, constraint);
    }

    static void ensureFilterBox(
            final PaletteFilterState state,
            final Container toolbar,
            final PaletteFilterRegistry.PaletteFilterContribution contribution,
            final Consumer<String> onTextChanged) {
        if (state.filterBox != null && state.toolbarPlacement != null && state.toolbarPlacement.isCurrent()) {
            return;
        }
        detachFilterBox(state);
        state.filterBox = createFilterBox(contribution.placeholderKey(), state.filterText, text -> {
            state.filterText = PaletteFilterHostOperations.normalize(text);
            onTextChanged.accept(text);
        });
        state.filterBox.panel.setBorder(BorderFactory.createEmptyBorder(
                FILTER_ROW_VERTICAL_PADDING,
                FILTER_ROW_HORIZONTAL_PADDING,
                FILTER_ROW_VERTICAL_PADDING,
                FILTER_ROW_HORIZONTAL_PADDING));
        state.filterBox.panel.setPreferredSize(FILTER_ROW_SIZE);
        state.filterBox.panel.setMinimumSize(FILTER_ROW_SIZE);
        state.filterBox.panel.setMaximumSize(FILTER_ROW_MAX_SIZE);
        state.toolbarPlacement = attachToolbarContribution(toolbar, state.filterBox.panel);
    }

    static void detachFilterBox(final PaletteFilterState state) {
        if (state.toolbarPlacement != null) {
            state.toolbarPlacement.detach();
            state.toolbarPlacement = null;
        } else if (state.filterBox != null) {
            final Container parent = state.filterBox.panel.getParent();
            if (parent != null) {
                parent.remove(state.filterBox.panel);
                parent.revalidate();
                parent.repaint();
            }
        }
        state.filterBox = null;
    }

    static void syncToolbarButtons(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final Container toolbar) {
        final List<PaletteToolbarHostOperations.ButtonContribution> requested =
                host.toolbarContributions.getOrDefault(state.kind, List.of());
        final boolean current = state.toolbarSnapshot.equals(requested)
                && state.toolbarButtons.values().stream().allMatch(button -> button.getParent() != null);
        if (current) return;
        detachToolbarButtons(state);
        state.toolbarSnapshot = requested;
        if (requested.isEmpty()) return;

        if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG) {
            if (state.toolbarButtonPanel == null) {
                state.toolbarButtonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, LOG_BUTTON_HGAP, 0));
                state.toolbarButtonPanel.setOpaque(false);
            }
            if (state.levelPanel == null) {
                state.levelPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, LOG_BUTTON_HGAP, 0));
                state.levelPanel.setOpaque(false);
            }
            if (state.toolbarButtonPanel.getParent() != state.toolbarPanel) {
                state.toolbarPanel.add(state.toolbarButtonPanel, BorderLayout.WEST);
            }
            if (state.levelPanel.getParent() != state.toolbarPanel) {
                state.toolbarPanel.add(state.levelPanel, BorderLayout.EAST);
            }
            for (PaletteToolbarHostOperations.ButtonContribution contribution : requested) {
                final JButton button = createToolbarButton(host, contribution);
                state.toolbarButtons.put(contribution.descriptor().nativeId(), button);
                final Container target =
                        toolbarAlignment(contribution.descriptor().anchor()) == FlowLayout.LEFT
                                ? state.toolbarButtonPanel
                                : state.levelPanel;
                target.add(
                        button,
                        target == state.levelPanel
                                ? Math.max(0, target.getComponentCount() - logLevelButtonCount(state))
                                : target.getComponentCount());
            }
            state.toolbarPanel.revalidate();
            state.toolbarPanel.repaint();
            return;
        }

        int startIndex = 0;
        for (PaletteToolbarHostOperations.ButtonContribution contribution : requested) {
            final JButton button = createToolbarButton(host, contribution);
            state.toolbarButtons.put(contribution.descriptor().nativeId(), button);
            if (toolbarAlignment(contribution.descriptor().anchor()) == FlowLayout.LEFT) {
                toolbar.add(button, Math.min(startIndex++, toolbar.getComponentCount()));
            } else {
                toolbar.add(button);
            }
        }
        toolbar.revalidate();
        toolbar.repaint();
    }

    static int logLevelButtonCount(final PaletteFilterState state) {
        return state.infoButton == null ? 0 : LOG_LEVEL_BUTTON_COUNT;
    }

    static JButton createToolbarButton(
            final PaletteFilterHostOperations host,
            final PaletteToolbarHostOperations.ButtonContribution contribution) {
        final PaletteToolbarContributionDescriptor descriptor = contribution.descriptor();
        javax.swing.Icon icon = descriptor.nativeIcon() == null
                ? null
                : host.nativeIconResolver.apply(descriptor.nativeIcon(), false).orElse(null);
        final javax.swing.Icon disabledIcon = descriptor.nativeIcon() == null
                ? null
                : host.nativeIconResolver.apply(descriptor.nativeIcon(), true).orElse(null);
        if (descriptor.nativeIcon() == null && host.resources != null) {
            final URL url = host.resources
                    .resource(descriptor.pluginId(), descriptor.iconResourcePath())
                    .orElse(null);
            if (url != null) icon = new ImageIcon(url);
        }
        final JButton button = new JButton(descriptor.label(), icon);
        button.setDisabledIcon(disabledIcon);
        button.setName(TOOLBAR_BUTTON_NAME);
        button.putClientProperty(TOOLBAR_BUTTON_MARKER_KEY, descriptor.nativeId());
        button.setToolTipText(descriptor.label());
        button.setFocusable(false);
        button.addActionListener(ignored -> contribution.action().run());
        return button;
    }

    static void detachToolbarButtons(final PaletteFilterState state) {
        for (JButton button : state.toolbarButtons.values()) {
            final Container parent = button.getParent();
            if (parent != null) parent.remove(button);
        }
        state.toolbarButtons.clear();
        if (state.toolbarButtonPanel != null && state.toolbarButtonPanel.getParent() != null) {
            final Container parent = state.toolbarButtonPanel.getParent();
            parent.remove(state.toolbarButtonPanel);
            parent.revalidate();
            parent.repaint();
        }
        state.toolbarButtonPanel = null;
        state.toolbarSnapshot = List.of();
    }
}
