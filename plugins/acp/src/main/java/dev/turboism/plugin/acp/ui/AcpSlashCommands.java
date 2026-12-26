package dev.turboism.plugin.acp.ui;

import java.awt.BorderLayout;
import java.awt.Point;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/** Keeps command selection in the composer so the input method retains keyboard focus. */
public final class AcpSlashCommands {
    private static final String PREFIX = "/";
    private static final String CAPTION = "composer.command-completion";
    private static final String SPACE = " ";
    private static final Pattern NAME = Pattern.compile("/?[\\p{L}\\p{N}_.:-][\\p{L}\\p{N}_.:/-]{0,127}");
    private static final Pattern ARGUMENT = Pattern.compile("(?U)\\s");
    private static final int MAX_COMMANDS = 512;
    private static final int FIRST = 0;
    private static final int STEP = 1;
    private static final int MAX_ROWS = 7;
    private static final int ROW_HEIGHT = 36;
    private static final int MAX_WIDTH = 310;
    private static final int GAP = 6;
    private static final int INSET = 8;
    private static final int TEXT_PAD = 12;
    private static final int NO_MODIFIERS = 0;
    private static final String TAB_HINT = "Tab";
    private static final String NO_HINT = "";
    private final JTextArea input;
    private final JList<String> results = new JList<>();
    private final AcpComposerPanel popup = new AcpComposerPanel();
    private final JLabel caption = new JLabel();
    private JPanel statusStrip;
    private List<String> commands = List.of();
    private AtomicBoolean composing;

    AcpSlashCommands(final JTextArea input) {
        this.input = input;
        results.setFocusable(false);
        results.setFixedCellHeight(ROW_HEIGHT);
        popup.setFocusable(false);
        popup.setLayout(new BorderLayout());
        popup.setBorder(BorderFactory.createEmptyBorder(INSET, INSET, FIRST, INSET));
        final JScrollPane scroll = new JScrollPane(results);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        results.setOpaque(false);
        results.setCellRenderer((list, value, index, selected, focused) -> {
            final JPanel row = selected ? AcpChatWindow.paperPanel(new BorderLayout()) : new JPanel(new BorderLayout());
            row.setOpaque(false);
            row.setBorder(BorderFactory.createEmptyBorder(FIRST, TEXT_PAD, FIRST, TEXT_PAD));
            final JLabel name = new JLabel(value);
            name.setFont(input.getFont());
            name.setForeground(selected ? list.getSelectionForeground() : AcpChatTheme.ink());
            final JLabel hint = new JLabel(selected ? TAB_HINT : NO_HINT);
            hint.setForeground(AcpChatTheme.secondaryInk());
            row.add(name, BorderLayout.CENTER);
            row.add(hint, BorderLayout.EAST);
            return row;
        });
        AcpThemeControls.configureScrollPane(scroll, true);
        popup.add(scroll, BorderLayout.CENTER);
        caption.setHorizontalAlignment(JLabel.CENTER);
        popup.add(caption, BorderLayout.SOUTH);
        results.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                final int index = results.locationToIndex(event.getPoint());
                if (index >= FIRST && results.getCellBounds(index, index).contains(event.getPoint())) {
                    results.setSelectedIndex(index);
                    complete();
                }
            }
        });
    }

    /**
     * Handles normalize.
     *
     * @param names the names
     * @return the result
     */
    public static List<String> normalize(final List<String> names) {
        return names.stream()
                .filter(name -> NAME.matcher(name).matches())
                .map(name -> name.startsWith(PREFIX) ? name : PREFIX + name)
                .distinct()
                .limit(MAX_COMMANDS)
                .toList();
    }

    /**
     * Handles matches.
     *
     * @param text the text
     * @param commands the commands
     * @return the result
     */
    public static boolean matches(final String text, final List<String> commands) {
        if (!text.startsWith(PREFIX)) return false;
        final var boundary = ARGUMENT.matcher(text);
        return commands.contains(boundary.find() ? text.substring(FIRST, boundary.start()) : text);
    }

    void bind(
            final AtomicBoolean composing,
            final dev.turboism.sdk.i18n.PluginLocalization language,
            final JPanel strip) {
        this.composing = composing;
        statusStrip = strip;
        caption.setText(language.text(CAPTION));
        statusStrip.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentShown(final java.awt.event.ComponentEvent event) {
                reposition();
            }

            @Override
            public void componentHidden(final java.awt.event.ComponentEvent event) {
                reposition();
            }

            @Override
            public void componentMoved(final java.awt.event.ComponentEvent event) {
                reposition();
            }
        });
        input.addHierarchyBoundsListener(new java.awt.event.HierarchyBoundsAdapter() {
            @Override
            public void ancestorResized(final java.awt.event.HierarchyEvent event) {
                reposition();
            }

            @Override
            public void ancestorMoved(final java.awt.event.HierarchyEvent event) {
                reposition();
            }
        });
        input.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(final FocusEvent event) {
                hide();
            }
        });
        input.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(final KeyEvent event) {
                if (popup.getParent() == null || composing.get() || event.getModifiersEx() != NO_MODIFIERS) return;
                if (event.getKeyCode() == KeyEvent.VK_ESCAPE) hide();
                else if (event.getKeyCode() == KeyEvent.VK_TAB) complete();
                else return;
                event.consume();
            }
        });
    }

    void setCommands(final List<String> names) {
        commands = normalize(names);
        refresh();
    }

    void refresh() {
        hide();
        final String text = input.getText();
        if (!input.isShowing()
                || !input.isFocusOwner()
                || composing == null
                || composing.get()
                || !text.startsWith(PREFIX)
                || ARGUMENT.matcher(text).find()) return;
        final var filtered = commands.stream()
                .filter(name -> name.regionMatches(true, FIRST, text, FIRST, text.length()))
                .toList();
        if (filtered.isEmpty()) return;
        results.setListData(filtered.toArray(String[]::new));
        results.setSelectedIndex(FIRST);
        results.ensureIndexIsVisible(FIRST);
        AcpThemeControls.applyThemeTree(popup);
        results.setSelectionForeground(AcpChatTheme.highlight());
        caption.setForeground(AcpChatTheme.secondaryInk());
        final JLayeredPane layer = input.getRootPane().getLayeredPane();
        layer.add(popup, JLayeredPane.POPUP_LAYER);
        reposition();
    }

    private void reposition() {
        if (!(popup.getParent() instanceof JLayeredPane layer) || !input.isShowing()) return;
        final var card = (AcpComposerPanel) SwingUtilities.getAncestorOfClass(AcpComposerPanel.class, input);
        final Point anchor = SwingUtilities.convertPoint(card == null ? input : card, FIRST, FIRST, layer);
        final int width = Math.min(input.getWidth(), MAX_WIDTH);
        final int offset = popup.fitCompletionTab(statusStrip.isVisible() ? null : card, width, caption, GAP);
        final int depth = caption.getPreferredSize().height;
        final int rows = Math.min(results.getModel().getSize(), MAX_ROWS);
        final int height = Math.min(anchor.y - GAP + offset, rows * ROW_HEIGHT + INSET + INSET + depth);
        if (height < ROW_HEIGHT + depth) {
            hide();
            return;
        }
        popup.setBounds(anchor.x, anchor.y - height - GAP + offset, width, height);
        popup.revalidate();
        popup.repaint();
    }

    boolean move(final boolean up) {
        if (popup.getParent() == null) return false;
        final int index = Math.floorMod(
                results.getSelectedIndex() + (up ? -STEP : STEP),
                results.getModel().getSize());
        results.setSelectedIndex(index);
        results.ensureIndexIsVisible(index);
        return true;
    }

    boolean complete() {
        if (popup.getParent() == null) return false;
        final String value = results.getSelectedValue();
        hide();
        if (value != null) {
            input.setText(value + SPACE);
            input.setCaretPosition(input.getDocument().getLength());
        }
        return true;
    }

    void hide() {
        final var parent = popup.getParent();
        if (parent == null) return;
        final var bounds = popup.getBounds();
        parent.remove(popup);
        parent.repaint(bounds.x, bounds.y, bounds.width, bounds.height);
    }
}
