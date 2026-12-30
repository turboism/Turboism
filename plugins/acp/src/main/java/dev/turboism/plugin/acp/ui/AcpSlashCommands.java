package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final String CAPTION = "composer.command-completion";
    private static final String SOURCE_AGENT = "composer.command-source.agent";
    private static final String SOURCE_LOCAL = "composer.command-source.local";
    private static final String SOURCE_QUICK = "composer.command-source.quick";
    private static final String SPACE = " ";
    private static final String DETAIL_SEPARATOR = " · ";
    private static final String DISABLE_HTML = "html.disable";
    private static final int FIRST = 0;
    private static final int STEP = 1;
    private static final int MAX_ROWS = 7;
    private static final int ROW_HEIGHT = 48;
    private static final int MAX_WIDTH = 420;
    private static final int GAP = 6;
    private static final int INSET = 8;
    private static final int TEXT_PAD = 12;
    private static final int ROW_VPAD = 4;
    private static final int NO_MODIFIERS = 0;
    private static final float DETAIL_FONT_DELTA = 2.0f;
    private static final float MIN_DETAIL_FONT_SIZE = 10.0f;
    private static final String TAB_HINT = "Tab";
    private static final String NO_HINT = "";

    enum SourceKind {
        AGENT,
        LOCAL,
        QUICK
    }

    record CompletionItem(
            SourceKind source,
            String primaryText,
            String matchName,
            String description,
            String inputHint,
            String insertText,
            boolean selectPlaceholder) {
        String detailText() {
            if (!description.isEmpty() && !inputHint.isEmpty()) return description + DETAIL_SEPARATOR + inputHint;
            if (!description.isEmpty()) return description;
            return inputHint;
        }
    }

    private final JTextArea input;
    private final JList<CompletionItem> results = new JList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final AcpComposerPanel popup = new AcpComposerPanel();
    private final JLabel caption = new JLabel();
    private JPanel statusStrip;
    private PluginLocalization language;
    private List<CompletionItem> items = List.of();
    private AcpSlashCommandSupport.SlashToken activeToken;
    private boolean completing;
    private AtomicBoolean composing;

    AcpSlashCommands(final JTextArea input) {
        this.input = input;
        results.setFocusable(false);
        results.setFixedCellHeight(ROW_HEIGHT);
        popup.setFocusable(false);
        popup.setLayout(new BorderLayout());
        popup.setBorder(BorderFactory.createEmptyBorder(INSET, INSET, FIRST, INSET));
        final JScrollPane scroll = new JScrollPane(
                results, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        results.setOpaque(false);
        results.setCellRenderer((list, value, index, selected, focused) -> renderCell(list, value, selected));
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

    private JPanel renderCell(
            final JList<? extends CompletionItem> list, final CompletionItem value, final boolean selected) {
        final JPanel row = selected
                ? new AcpChatLayoutBuilder.PaperPanel(new BorderLayout(FIRST, 2))
                : new JPanel(new BorderLayout(FIRST, 2));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(ROW_VPAD, TEXT_PAD, ROW_VPAD, TEXT_PAD));

        final Font baseFont = input.getFont();
        final Font detailFont = baseFont == null
                ? null
                : baseFont.deriveFont(Math.max(MIN_DETAIL_FONT_SIZE, baseFont.getSize2D() - DETAIL_FONT_DELTA));

        final JPanel topRow = new JPanel(new BorderLayout(GAP, FIRST));
        topRow.setOpaque(false);
        final JLabel name = new JLabel();
        name.putClientProperty(DISABLE_HTML, Boolean.TRUE);
        name.setText(value.primaryText());
        if (baseFont != null) name.setFont(baseFont);
        name.setForeground(selected ? list.getSelectionForeground() : AcpChatTheme.ink());
        topRow.add(name, BorderLayout.CENTER);

        final JPanel trailing = new JPanel(new FlowLayout(FlowLayout.TRAILING, GAP, FIRST));
        trailing.setOpaque(false);
        final JLabel sourceTag = new JLabel();
        sourceTag.putClientProperty(DISABLE_HTML, Boolean.TRUE);
        sourceTag.setText(sourceLabel(value.source()));
        if (detailFont != null) sourceTag.setFont(detailFont);
        sourceTag.setForeground(AcpChatTheme.secondaryInk());
        trailing.add(sourceTag);

        if (selected) {
            final JLabel hint = new JLabel();
            hint.putClientProperty(DISABLE_HTML, Boolean.TRUE);
            hint.setText(TAB_HINT);
            if (detailFont != null) hint.setFont(detailFont);
            hint.setForeground(AcpChatTheme.secondaryInk());
            trailing.add(hint);
        }
        topRow.add(trailing, BorderLayout.EAST);
        final String detailText = value.detailText();
        if (detailText.isEmpty()) {
            row.add(topRow, BorderLayout.CENTER);
        } else {
            row.add(topRow, BorderLayout.NORTH);
            final JLabel detail = new JLabel();
            detail.putClientProperty(DISABLE_HTML, Boolean.TRUE);
            detail.setText(detailText);
            if (detailFont != null) detail.setFont(detailFont);
            detail.setForeground(AcpChatTheme.secondaryInk());
            row.add(detail, BorderLayout.SOUTH);
        }
        row.setToolTipText(
                detailText.isEmpty() ? value.primaryText() : value.primaryText() + DETAIL_SEPARATOR + detailText);
        return row;
    }

    private String sourceLabel(final SourceKind source) {
        if (language == null) return NO_HINT;
        return switch (source) {
            case AGENT -> language.text(SOURCE_AGENT);
            case LOCAL -> language.text(SOURCE_LOCAL);
            case QUICK -> language.text(SOURCE_QUICK);
        };
    }

    /**
     * Handles normalize.
     *
     * @param names the names
     * @return the result
     */
    public static List<String> normalize(final List<String> names) {
        return AcpSlashCommandSupport.normalize(names);
    }

    /**
     * Handles matches.
     *
     * @param text the text
     * @param commands the commands
     * @return the result
     */
    public static boolean matches(final String text, final List<String> commands) {
        return AcpSlashCommandSupport.matches(text, commands);
    }

    void bind(final AtomicBoolean composing, final PluginLocalization language, final JPanel strip) {
        this.composing = composing;
        this.language = language;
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
        input.addCaretListener(event -> {
            if (!completing) refresh();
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
        final List<CompletionItem> converted = normalize(names).stream()
                .map(name -> new CompletionItem(
                        SourceKind.AGENT, name, stripLeadingSlash(name), NO_HINT, NO_HINT, name + SPACE, false))
                .toList();
        setItems(converted);
    }

    void setItems(final List<CompletionItem> nextItems) {
        items = List.copyOf(nextItems);
        refresh();
    }

    private static String stripLeadingSlash(final String name) {
        return name.startsWith("/") ? name.substring(1) : name;
    }

    void refresh() {
        if (completing) return;
        hide();
        if (!input.isShowing()
                || !input.isFocusOwner()
                || composing == null
                || composing.get()
                || input.getSelectionStart() != input.getSelectionEnd()) {
            return;
        }
        final Optional<AcpSlashCommandSupport.SlashToken> found =
                AcpSlashCommandSupport.findSlashToken(input.getText(), input.getCaretPosition());
        if (found.isEmpty()) return;
        final AcpSlashCommandSupport.SlashToken token = found.get();
        final List<RankedItem> ranked = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            final CompletionItem item = items.get(index);
            final int rank = AcpSlashCommandSupport.matchRank(
                    token.query(), item.matchName(), item.primaryText(), item.description());
            if (rank >= FIRST) {
                ranked.add(new RankedItem(item, rank, index));
            }
        }
        if (ranked.isEmpty()) return;
        ranked.sort(Comparator.comparingInt(RankedItem::rank).thenComparingInt(RankedItem::order));
        final CompletionItem[] filtered = ranked.stream().map(RankedItem::item).toArray(CompletionItem[]::new);
        activeToken = token;
        results.setListData(filtered);
        results.setSelectedIndex(FIRST);
        results.ensureIndexIsVisible(FIRST);
        AcpThemeControls.applyThemeTree(popup);
        results.setSelectionForeground(AcpChatTheme.highlight());
        caption.setForeground(AcpChatTheme.secondaryInk());
        final JLayeredPane layer = input.getRootPane().getLayeredPane();
        layer.add(popup, JLayeredPane.POPUP_LAYER);
        reposition();
    }

    private record RankedItem(CompletionItem item, int rank, int order) {}

    private void reposition() {
        if (!(popup.getParent() instanceof JLayeredPane layer) || !input.isShowing()) return;
        final var card = (AcpComposerPanel) SwingUtilities.getAncestorOfClass(AcpComposerPanel.class, input);
        final Point anchor = SwingUtilities.convertPoint(card == null ? input : card, FIRST, FIRST, layer);
        final int width = Math.min(
                Math.max(input.getWidth(), MAX_WIDTH), Math.max(layer.getWidth() - anchor.x, input.getWidth()));
        final int popupWidth = Math.min(width, MAX_WIDTH);
        final int offset = popup.fitCompletionTab(statusStrip.isVisible() ? null : card, popupWidth, caption, GAP);
        final int depth = caption.getPreferredSize().height;
        final int rows = Math.min(results.getModel().getSize(), MAX_ROWS);
        final int height = Math.min(anchor.y - GAP + offset, rows * ROW_HEIGHT + INSET + INSET + depth);
        if (height < ROW_HEIGHT + depth) {
            hide();
            return;
        }
        popup.setBounds(anchor.x, anchor.y - height - GAP + offset, popupWidth, height);
        popup.revalidate();
        popup.repaint();
    }

    boolean move(final boolean up) {
        if (popup.getParent() == null || (composing != null && composing.get())) return false;
        final int index = Math.floorMod(
                results.getSelectedIndex() + (up ? -STEP : STEP),
                results.getModel().getSize());
        results.setSelectedIndex(index);
        results.ensureIndexIsVisible(index);
        return true;
    }

    boolean complete() {
        if (popup.getParent() == null || (composing != null && composing.get())) return false;
        final CompletionItem value = results.getSelectedValue();
        final AcpSlashCommandSupport.SlashToken token = activeToken;
        hide();
        if (value != null && token != null) {
            final int length = input.getDocument().getLength();
            if (token.start() >= FIRST && token.end() <= length && token.start() <= token.end()) {
                completing = true;
                try {
                    final String inserted = value.insertText();
                    input.replaceRange(inserted, token.start(), token.end());
                    if (value.selectPlaceholder()) {
                        final Optional<AcpSlashCommandSupport.TextRange> placeholder =
                                AcpSlashCommandSupport.firstPlaceholder(inserted);
                        if (placeholder.isPresent()) {
                            input.select(
                                    token.start() + placeholder.get().start(),
                                    token.start() + placeholder.get().end());
                        } else {
                            input.setCaretPosition(token.start() + inserted.length());
                        }
                    } else {
                        input.setCaretPosition(token.start() + inserted.length());
                    }
                } finally {
                    completing = false;
                }
            }
        }
        return true;
    }

    void hide() {
        activeToken = null;
        final var parent = popup.getParent();
        if (parent == null) return;
        final var bounds = popup.getBounds();
        parent.remove(popup);
        parent.repaint(bounds.x, bounds.y, bounds.width, bounds.height);
    }

    boolean isPopupVisible() {
        return popup.getParent() != null;
    }

    List<CompletionItem> displayedItems() {
        final List<CompletionItem> current = new ArrayList<>();
        final var model = results.getModel();
        for (int i = 0; i < model.getSize(); i++) {
            current.add(model.getElementAt(i));
        }
        return List.copyOf(current);
    }

    JList<CompletionItem> resultsList() {
        return results;
    }
}
