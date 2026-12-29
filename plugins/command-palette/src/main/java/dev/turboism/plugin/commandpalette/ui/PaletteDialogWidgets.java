package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/** Swing widget primitives and theme color helpers for {@link CommandPaletteDialog}. */
final class PaletteDialogWidgets {

    private PaletteDialogWidgets() {}

    static JList<CommandMatcher.Match> createResultList(
            final DefaultListModel<CommandMatcher.Match> model, final int rowHeight) {
        final JList<CommandMatcher.Match> result = new JList<>(model);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        result.setCellRenderer(new PaletteMatchRenderer());
        result.setFocusable(false);
        result.setFixedCellHeight(rowHeight);
        result.setFixedCellWidth(1);
        return result;
    }

    static JList<PaletteRow> createSectionedResultList(
            final ListModel<PaletteRow> model, final Predicate<String> isPinned, final int rowHeight) {
        final JList<PaletteRow> result = new JList<>(model);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        result.setSelectionModel(new SelectableRowSelectionModel(model));
        result.setCellRenderer(new PaletteSectionedRowRenderer(isPinned));
        result.setFocusable(false);
        result.setFixedCellHeight(rowHeight);
        result.setFixedCellWidth(1);
        return result;
    }

    static JPanel buildSearchBar(
            final HintField input,
            final JButton clearInputButton,
            final Color inputBg,
            final Color listFg,
            final Color mutedFg,
            final Color divider,
            final int fieldFontIncrement) {
        input.setOpaque(false);
        input.setForeground(listFg);
        input.setCaretColor(listFg);
        input.setBorder(BorderFactory.createEmptyBorder(8, 6, 8, 4));
        input.setFont(input.getFont().deriveFont(input.getFont().getSize() + (float) fieldFontIncrement));
        input.setColumns(36);

        final JLabel searchIcon = new JLabel(PaletteIcons.search(mutedFg));
        searchIcon.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 4));

        final JPanel searchBar = new JPanel(new BorderLayout());
        searchBar.setOpaque(true);
        searchBar.setBackground(inputBg);
        searchBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, divider));
        searchBar.add(searchIcon, BorderLayout.WEST);
        searchBar.add(input, BorderLayout.CENTER);
        final JPanel clearWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        clearWrap.setOpaque(false);
        clearWrap.add(clearInputButton);
        searchBar.add(clearWrap, BorderLayout.EAST);
        return searchBar;
    }

    static JPanel buildErrorBanner(
            final JLabel errorLabel,
            final JButton dismissErrorButton,
            final Color bannerBg,
            final Color bannerAccent,
            final Color bannerFg,
            final Color divider) {
        final JPanel errorBanner = new JPanel(new BorderLayout(8, 0));
        errorBanner.setOpaque(true);
        errorBanner.setBackground(bannerBg);
        errorBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, divider),
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 3, 0, 0, bannerAccent),
                        BorderFactory.createEmptyBorder(6, 10, 6, 8))));
        final JLabel warningIcon = new JLabel(PaletteIcons.warning(bannerAccent));
        errorLabel.setForeground(bannerFg);
        errorLabel.setFont(errorLabel
                .getFont()
                .deriveFont(Math.max(11f, errorLabel.getFont().getSize() - 1f)));
        errorBanner.add(warningIcon, BorderLayout.WEST);
        errorBanner.add(errorLabel, BorderLayout.CENTER);
        errorBanner.add(dismissErrorButton, BorderLayout.EAST);
        errorBanner.setVisible(false);
        return errorBanner;
    }

    static JPanel buildEmptyStatePanel(
            final JLabel emptyTitleLabel,
            final JLabel emptyHintLabel,
            final JButton clearQueryButton,
            final Color listBg,
            final Color listFg,
            final Color mutedFg) {
        final JPanel emptyStatePanel = new JPanel();
        emptyStatePanel.setLayout(new BoxLayout(emptyStatePanel, BoxLayout.Y_AXIS));
        emptyStatePanel.setOpaque(true);
        emptyStatePanel.setBackground(listBg);
        emptyStatePanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        emptyTitleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyTitleLabel.setForeground(listFg);
        emptyTitleLabel.setFont(emptyTitleLabel.getFont().deriveFont(Font.BOLD));

        emptyHintLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyHintLabel.setForeground(mutedFg);
        emptyHintLabel.setFont(emptyHintLabel
                .getFont()
                .deriveFont(Math.max(11f, emptyHintLabel.getFont().getSize() - 1f)));

        clearQueryButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        clearQueryButton.setFocusable(false);

        emptyStatePanel.add(Box.createVerticalGlue());
        emptyStatePanel.add(emptyTitleLabel);
        emptyStatePanel.add(Box.createVerticalStrut(4));
        emptyStatePanel.add(emptyHintLabel);
        emptyStatePanel.add(Box.createVerticalStrut(12));
        emptyStatePanel.add(clearQueryButton);
        emptyStatePanel.add(Box.createVerticalGlue());
        return emptyStatePanel;
    }

    static JPanel buildFooterBar(
            final JLabel footerSelectionLabel,
            final JLabel footerHintsLabel,
            final Color footerBg,
            final Color mutedFg,
            final Color divider) {
        final JPanel footerBar = new JPanel(new BorderLayout(12, 0));
        footerBar.setOpaque(true);
        footerBar.setBackground(footerBg);
        footerBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, divider), BorderFactory.createEmptyBorder(5, 12, 5, 12)));
        footerSelectionLabel.setForeground(mutedFg);
        footerSelectionLabel.setFont(footerSelectionLabel
                .getFont()
                .deriveFont(Math.max(10f, footerSelectionLabel.getFont().getSize() - 2f)));
        footerHintsLabel.setForeground(mutedFg);
        footerHintsLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        footerHintsLabel.setFont(footerSelectionLabel.getFont());
        footerBar.add(footerSelectionLabel, BorderLayout.CENTER);
        footerBar.add(footerHintsLabel, BorderLayout.EAST);
        return footerBar;
    }

    static JButton createInlineIconButton(final String glyph, final Color normalFg, final Color hoverFg) {
        final JButton button = new JButton(glyph);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setFocusable(false);
        button.setOpaque(false);
        button.setForeground(normalFg);
        button.setMargin(new Insets(0, 4, 0, 4));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(final MouseEvent event) {
                button.setForeground(hoverFg);
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                button.setForeground(normalFg);
            }
        });
        return button;
    }

    static Color color(final String key, final Color fallback) {
        final Color value = UIManager.getColor(key);
        return value != null ? value : fallback;
    }

    // Package-private accessors for tests and visual verification

    /** Prevents mouse presses or programmatic selection intervals from landing on section headers. */
    static final class SelectableRowSelectionModel extends DefaultListSelectionModel {

        private final ListModel<PaletteRow> model;

        SelectableRowSelectionModel(final ListModel<PaletteRow> model) {
            this.model = model;
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        }

        @Override
        public void setSelectionInterval(final int index0, final int index1) {
            if (index1 >= 0
                    && index1 < model.getSize()
                    && !model.getElementAt(index1).isSelectable()) {
                return;
            }
            super.setSelectionInterval(index0, index1);
        }

        @Override
        public void addSelectionInterval(final int index0, final int index1) {
            if (index1 >= 0
                    && index1 < model.getSize()
                    && !model.getElementAt(index1).isSelectable()) {
                return;
            }
            super.addSelectionInterval(index0, index1);
        }
    }

    /**
     * Input field painting two kinds of gray hint text after the user text: the
     * localized placeholder while the field is empty, and the remaining completion
     * suffix of the top match while a completion exists (accepted with {@code Tab}).
     */
    static final class HintField extends JTextField {

        private final Supplier<String> hintText;

        HintField(final Supplier<String> hintText) {
            this.hintText = hintText;
        }

        private String ghost;

        void setGhost(final String value) {
            ghost = value;
            repaint();
        }

        String ghost() {
            return ghost;
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            final String text = getText();
            final String hint;
            if (text.isEmpty()) {
                hint = hintText.get();
            } else if (ghost != null) {
                hint = ghost;
            } else {
                return;
            }
            final FontMetrics metrics = graphics.getFontMetrics(getFont());
            final Insets insets = getInsets();
            final int x = insets.left + metrics.stringWidth(text) + (text.isEmpty() ? 0 : 2);
            final int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            final Color listBg = color("List.background", Color.WHITE);
            final Color listFg = color("List.foreground", Color.BLACK);
            graphics.setColor(PaletteColors.secondaryForeground(listBg, listFg, false));
            graphics.setFont(getFont());
            graphics.drawString(hint, x, y);
        }
    }
}
