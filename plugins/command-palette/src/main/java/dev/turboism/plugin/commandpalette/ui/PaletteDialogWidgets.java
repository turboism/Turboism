package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandCatalog;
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
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.Document;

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

    static void installInputKeys(
            final JComponent component,
            final Runnable onEscape,
            final Runnable onExecute,
            final Runnable onComplete,
            final IntConsumer onMoveSelection,
            final Runnable onTogglePin,
            final Runnable onConfigureShortcut) {
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "escape");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "execute");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0), "complete");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "selectNext");
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "selectPrevious");
        component
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK), "selectPrevious");
        component
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_P, InputEvent.ALT_DOWN_MASK), "togglePin");
        component
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_K, InputEvent.ALT_DOWN_MASK), "configureShortcut");

        component.getActionMap().put("escape", action(onEscape));
        component.getActionMap().put("execute", action(onExecute));
        component.getActionMap().put("complete", action(onComplete));
        component.getActionMap().put("selectNext", action(() -> onMoveSelection.accept(1)));
        component.getActionMap().put("selectPrevious", action(() -> onMoveSelection.accept(-1)));
        component.getActionMap().put("togglePin", action(onTogglePin));
        component.getActionMap().put("configureShortcut", action(onConfigureShortcut));
    }

    private static AbstractAction action(final Runnable task) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                task.run();
            }
        };
    }

    static String formatFooterSelection(
            final CommandMatcher.Entry entry, final BiFunction<String, String, String> text) {
        if (entry == null) {
            return " ";
        }
        final String source;
        if (entry.kind() == CommandMatcher.Kind.COMMAND) {
            source = text.apply("palette.source.command", "Editor Command");
        } else if (entry.kind() == CommandMatcher.Kind.PROJECT) {
            source = CommandCatalog.isAnimationProject(entry)
                    ? text.apply("palette.source.project.animation", "Recent Animation")
                    : text.apply("palette.source.project.model", "Recent Model");
        } else if (entry.kind() == CommandMatcher.Kind.MODEL_ENTITY) {
            source = entitySourceLabel(entry.entityKind(), text);
        } else if (entry.kind() == CommandMatcher.Kind.WORKSPACE) {
            source = entry.activeWorkspace()
                    ? text.apply("palette.source.workspace.active", "Active Workspace")
                    : text.apply("palette.source.workspace", "Workspace");
        } else if (CommandCatalog.SHELL_PLUGIN_ID.equals(entry.pluginId())) {
            source = text.apply("palette.source.shell", "Core Shell");
        } else {
            source = text.apply("palette.source.action", "Plugin Action");
        }
        return source + " · " + entry.secondaryText();
    }

    private static String entitySourceLabel(
            final CommandMatcher.EntityKind kind, final BiFunction<String, String, String> text) {
        if (kind == null) {
            return text.apply("palette.source.entity.art-mesh", "ArtMesh");
        }
        return switch (kind) {
            case ART_MESH -> text.apply("palette.source.entity.art-mesh", "ArtMesh");
            case WARP_DEFORMER -> text.apply("palette.source.entity.warp-deformer", "Warp Deformer");
            case ROTATION_DEFORMER -> text.apply("palette.source.entity.rotation-deformer", "Rotation Deformer");
            case PART -> text.apply("palette.source.entity.part", "Part");
            case PARAMETER -> text.apply("palette.source.entity.parameter", "Parameter");
        };
    }

    static void onDocumentChange(final Document document, final Runnable listener) {
        document.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                listener.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                listener.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                listener.run();
            }
        });
    }

    static void runOnEdt(final Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    static void updateEmptyState(
            final String query,
            final boolean hasActiveModel,
            final JLabel emptyTitleLabel,
            final JLabel emptyHintLabel,
            final BiFunction<String, String, String> text) {
        if (CommandMatcher.isEntityPrefixed(query)) {
            if (hasActiveModel) {
                emptyTitleLabel.setText(text.apply("palette.empty.entity.title", "No matching model entities"));
                emptyHintLabel.setText(text.apply(
                        "palette.empty.entity.hint",
                        "Try another keyword or filter with @mesh, @def, @part, or @param."));
            } else {
                emptyTitleLabel.setText(text.apply("palette.empty.entity.no-model.title", "No active model document"));
                emptyHintLabel.setText(text.apply(
                        "palette.empty.entity.no-model.hint",
                        "Open a .cmo3 model to search ArtMesh, Deformer, Part, and Parameter entities."));
            }
        } else {
            emptyTitleLabel.setText(text.apply("palette.empty.title", "No matching commands"));
            emptyHintLabel.setText(text.apply("palette.empty.hint", "Try a different keyword or clear the search."));
        }
    }

    static void installListMouseHandler(
            final JList<PaletteRow> list,
            final ListModel<PaletteRow> model,
            final Consumer<MouseEvent> onContextMenu,
            final Runnable onExecute) {
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (event.isPopupTrigger()) {
                    onContextMenu.accept(event);
                }
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (event.isPopupTrigger()) {
                    onContextMenu.accept(event);
                }
            }

            @Override
            public void mouseClicked(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.isPopupTrigger()) {
                    return;
                }
                final int index = list.locationToIndex(event.getPoint());
                if (index >= 0
                        && index < model.getSize()
                        && model.getElementAt(index).isSelectable()) {
                    list.setSelectedIndex(index);
                    onExecute.run();
                }
            }
        });
    }

    static void onPopupVisibilityChange(final JPopupMenu menu, final Consumer<Boolean> onVisible) {
        menu.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(final PopupMenuEvent event) {
                onVisible.accept(true);
            }

            @Override
            public void popupMenuWillBecomeInvisible(final PopupMenuEvent event) {
                onVisible.accept(false);
            }

            @Override
            public void popupMenuCanceled(final PopupMenuEvent event) {
                onVisible.accept(false);
            }
        });
    }
}
