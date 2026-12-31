package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.support.AcpMentionSupport;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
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
    private static final String MENTION_CAPTION = "composer.mention-completion";
    private static final String SOURCE_AGENT = "composer.command-source.agent";
    private static final String SOURCE_LOCAL = "composer.command-source.local";
    private static final String SOURCE_QUICK = "composer.command-source.quick";
    private static final String SOURCE_ART_MESH = "composer.mention-kind.art-mesh";
    private static final String SOURCE_WARP_DEFORMER = "composer.mention-kind.warp-deformer";
    private static final String SOURCE_ROTATION_DEFORMER = "composer.mention-kind.rotation-deformer";
    private static final String SOURCE_PART = "composer.mention-kind.part";
    private static final String SOURCE_PARAMETER = "composer.mention-kind.parameter";
    private static final String SPACE = " ";
    private static final String DETAIL_SEPARATOR = " · ";
    private static final String DISABLE_HTML = "html.disable";
    private static final int FIRST = 0;
    private static final int STEP = 1;
    private static final int MAX_ROWS = 7;
    private static final int MAX_MENTION_RESULTS = 50;
    private static final int MATCH_TIER_COUNT = 3;
    private static final int MATCH_FIELD_COUNT = 3;
    private static final int BUCKET_COUNT = MATCH_TIER_COUNT * MATCH_FIELD_COUNT;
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

    /** Origin category of a slash-command or mention completion entry. */
    public enum SourceKind {
        /** Slash command advertised by the connected agent. */
        AGENT,
        /** Built-in local ACP slash command. */
        LOCAL,
        /** User-defined quick command prompt. */
        QUICK,
        /** Cubism ArtMesh mention target. */
        ART_MESH,
        /** Cubism WarpDeformer mention target. */
        WARP_DEFORMER,
        /** Cubism RotationDeformer mention target. */
        ROTATION_DEFORMER,
        /** Cubism Part mention target. */
        PART,
        /** Cubism Parameter mention target. */
        PARAMETER
    }

    private record ActiveToken(int start, int end, String query, boolean mention) {}

    private record IndexedItem(CompletionItem item, String lowerField0, String lowerField1, String lowerField2) {}

    /**
     * Completion popup item representing a command or entity mention.
     *
     * @param source item origin category
     * @param primaryText primary label shown in the popup row
     * @param matchName canonical token name used for ranking
     * @param description optional secondary description
     * @param inputHint optional argument hint text
     * @param insertText text inserted into the prompt when completed
     * @param selectPlaceholder whether to select the first placeholder after insertion
     */
    public record CompletionItem(
            SourceKind source,
            String primaryText,
            String matchName,
            String description,
            String inputHint,
            String insertText,
            boolean selectPlaceholder) {
        /**
         * Combines description and input hint into a single secondary row label.
         *
         * @return formatted detail text, or empty string when both are absent
         */
        public String detailText() {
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
    private List<IndexedItem> items = List.of();
    private List<IndexedItem> mentionItems = List.of();
    private Runnable onMentionTrigger = () -> {};
    private ActiveToken activeToken;
    private boolean completing;
    private boolean themeApplied;
    private JLayeredPane mountedLayer;
    private AtomicBoolean composing;

    /**
     * Creates a slash-command and mention completion controller attached to a prompt text area.
     *
     * @param input prompt text area
     */
    public AcpSlashCommands(final JTextArea input) {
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
                ? new dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.PaperPanel(new BorderLayout(FIRST, 2))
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
            case ART_MESH -> language.text(SOURCE_ART_MESH);
            case WARP_DEFORMER -> language.text(SOURCE_WARP_DEFORMER);
            case ROTATION_DEFORMER -> language.text(SOURCE_ROTATION_DEFORMER);
            case PART -> language.text(SOURCE_PART);
            case PARAMETER -> language.text(SOURCE_PARAMETER);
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

    /**
     * Binds keyboard, caret, focus, and layout listeners to the host composer and status strip.
     *
     * @param composing flag indicating active IME composition
     * @param language plugin localization bundle
     * @param strip composer status strip used for popup anchoring
     */
    public void bind(final AtomicBoolean composing, final PluginLocalization language, final JPanel strip) {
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

    /**
     * Replaces the slash-command catalog from raw command names.
     *
     * @param names slash command names
     */
    public void setCommands(final List<String> names) {
        final List<CompletionItem> converted = normalize(names).stream()
                .map(name -> new CompletionItem(
                        SourceKind.AGENT, name, stripLeadingSlash(name), NO_HINT, NO_HINT, name + SPACE, false))
                .toList();
        setItems(converted);
    }

    /**
     * Replaces the indexed slash-command completion catalog and refreshes the popup.
     *
     * @param nextItems replacement slash-command items
     */
    public void setItems(final List<CompletionItem> nextItems) {
        final List<CompletionItem> safe = List.copyOf(nextItems);
        final List<IndexedItem> indexed = new ArrayList<>(safe.size());
        for (final CompletionItem item : safe) {
            indexed.add(new IndexedItem(
                    item,
                    AcpSlashCommandSupport.normalizeQuery(item.matchName()),
                    AcpSlashCommandSupport.normalizeQuery(item.primaryText()),
                    AcpSlashCommandSupport.normalizeQuery(item.description())));
        }
        items = List.copyOf(indexed);
        refresh();
    }

    /**
     * Replaces the indexed entity mention completion catalog and refreshes the popup.
     *
     * @param nextMentionItems replacement mention items
     */
    public void setMentionItems(final List<CompletionItem> nextMentionItems) {
        final List<CompletionItem> safe = List.copyOf(nextMentionItems);
        final List<IndexedItem> indexed = new ArrayList<>(safe.size());
        for (final CompletionItem item : safe) {
            indexed.add(new IndexedItem(
                    item,
                    AcpSlashCommandSupport.normalizeQuery(item.matchName()),
                    AcpSlashCommandSupport.normalizeQuery(item.description()),
                    AcpSlashCommandSupport.normalizeQuery(item.inputHint())));
        }
        mentionItems = List.copyOf(indexed);
        refresh();
    }

    /** Reapplies active theme colors to the completion popup and results list. */
    public void refreshTheme() {
        applyTheme();
        if (popup.getParent() != null) {
            popup.repaint();
        }
    }

    private void applyTheme() {
        AcpThemeControls.applyThemeTree(popup);
        results.setSelectionForeground(AcpChatTheme.highlight());
        caption.setForeground(AcpChatTheme.secondaryInk());
        themeApplied = true;
    }

    /**
     * Registers a callback invoked when an {@code @} mention token triggers completion.
     *
     * @param trigger callback refreshing mention candidates
     */
    public void setOnMentionTrigger(final Runnable trigger) {
        onMentionTrigger = trigger == null ? () -> {} : trigger;
    }

    private static String stripLeadingSlash(final String name) {
        return name.startsWith("/") ? name.substring(1) : name;
    }

    /** Re-evaluates the token at the caret and updates popup visibility and results. */
    public void refresh() {
        if (completing) return;
        if (!input.isShowing()
                || !input.isFocusOwner()
                || composing == null
                || composing.get()
                || input.getSelectionStart() != input.getSelectionEnd()) {
            hide();
            return;
        }
        final String text = input.getText();
        final int caret = input.getCaretPosition();
        final ActiveToken token;
        final List<IndexedItem> catalog;
        final Optional<AcpSlashCommandSupport.SlashToken> slash = AcpSlashCommandSupport.findSlashToken(text, caret);
        if (slash.isPresent()) {
            final AcpSlashCommandSupport.SlashToken found = slash.get();
            token = new ActiveToken(found.start(), found.end(), found.query(), false);
            catalog = items;
        } else {
            final Optional<AcpMentionSupport.MentionToken> mention = AcpMentionSupport.findMentionToken(text, caret);
            if (mention.isEmpty()) {
                hide();
                return;
            }
            onMentionTrigger.run();
            final AcpMentionSupport.MentionToken found = mention.get();
            token = new ActiveToken(found.start(), found.end(), found.query(), true);
            catalog = mentionItems;
        }
        final int limit = token.mention() ? MAX_MENTION_RESULTS : catalog.size();
        final CompletionItem[] filtered = collectMatches(catalog, token.query(), limit);
        if (filtered.length == 0) {
            hide();
            return;
        }
        final var rootPane = input.getRootPane();
        if (rootPane == null) {
            hide();
            return;
        }
        final JLayeredPane layer = rootPane.getLayeredPane();
        activeToken = token;
        if (language != null) {
            final String nextCaption = language.text(token.mention() ? MENTION_CAPTION : CAPTION);
            if (!nextCaption.equals(caption.getText())) {
                caption.setText(nextCaption);
            }
        }
        results.setListData(filtered);
        results.setSelectedIndex(FIRST);
        results.ensureIndexIsVisible(FIRST);
        final var currentParent = popup.getParent();
        if (currentParent != layer) {
            if (currentParent != null) {
                final var bounds = popup.getBounds();
                currentParent.remove(popup);
                currentParent.repaint(bounds.x, bounds.y, bounds.width, bounds.height);
            }
            if (!themeApplied || mountedLayer != layer) {
                applyTheme();
            }
            mountedLayer = layer;
            layer.add(popup, JLayeredPane.POPUP_LAYER);
        } else if (!themeApplied) {
            applyTheme();
        }
        reposition();
    }

    private static CompletionItem[] collectMatches(
            final List<IndexedItem> catalog, final String query, final int limit) {
        if (catalog.isEmpty() || limit <= 0) {
            return new CompletionItem[0];
        }
        final String lowerQuery = AcpSlashCommandSupport.normalizeQuery(query);
        if (lowerQuery.isEmpty()) {
            final int count = Math.min(catalog.size(), limit);
            final CompletionItem[] direct = new CompletionItem[count];
            for (int i = 0; i < count; i++) {
                direct[i] = catalog.get(i).item();
            }
            return direct;
        }
        final List<ArrayList<CompletionItem>> buckets = new ArrayList<>(BUCKET_COUNT);
        for (int b = 0; b < BUCKET_COUNT; b++) {
            buckets.add(null);
        }
        int totalMatched = 0;
        for (int index = 0; index < catalog.size(); index++) {
            final IndexedItem entry = catalog.get(index);
            final int rank = AcpSlashCommandSupport.matchRankPrelowered(
                    lowerQuery, entry.lowerField0(), entry.lowerField1(), entry.lowerField2());
            if (rank >= FIRST) {
                final int tier = rank / AcpSlashCommandSupport.RANK_FIELD_MULTIPLIER;
                final int field = rank % AcpSlashCommandSupport.RANK_FIELD_MULTIPLIER;
                final int bucketIndex = tier * MATCH_FIELD_COUNT + field;
                ArrayList<CompletionItem> bucket = buckets.get(bucketIndex);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    buckets.set(bucketIndex, bucket);
                }
                if (bucket.size() < limit) {
                    bucket.add(entry.item());
                    totalMatched++;
                    if (bucketIndex == FIRST && bucket.size() == limit) {
                        break;
                    }
                }
            }
        }
        if (totalMatched == 0) {
            return new CompletionItem[0];
        }
        final CompletionItem[] filtered = new CompletionItem[Math.min(totalMatched, limit)];
        int out = 0;
        for (int b = 0; b < BUCKET_COUNT && out < filtered.length; b++) {
            final ArrayList<CompletionItem> bucket = buckets.get(b);
            if (bucket == null) continue;
            for (int i = 0; i < bucket.size() && out < filtered.length; i++) {
                filtered[out++] = bucket.get(i);
            }
        }
        return filtered;
    }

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

    /**
     * Moves the popup selection up or down with wrap-around.
     *
     * @param up {@code true} to move upward, {@code false} to move downward
     * @return {@code true} when the popup handled navigation
     */
    public boolean move(final boolean up) {
        if (popup.getParent() == null || (composing != null && composing.get())) return false;
        final int index = Math.floorMod(
                results.getSelectedIndex() + (up ? -STEP : STEP),
                results.getModel().getSize());
        results.setSelectedIndex(index);
        results.ensureIndexIsVisible(index);
        return true;
    }

    /**
     * Applies the currently selected completion item into the prompt text area.
     *
     * @return {@code true} when the popup handled completion
     */
    public boolean complete() {
        if (popup.getParent() == null || (composing != null && composing.get())) return false;
        final CompletionItem value = results.getSelectedValue();
        final ActiveToken token = activeToken;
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

    /** Dismisses the completion popup and clears active token tracking. */
    public void hide() {
        activeToken = null;
        final var parent = popup.getParent();
        if (parent == null) return;
        final var bounds = popup.getBounds();
        parent.remove(popup);
        parent.repaint(bounds.x, bounds.y, bounds.width, bounds.height);
    }

    /**
     * Reports whether the completion popup is currently mounted in the layered pane.
     *
     * @return {@code true} when visible
     */
    public boolean isPopupVisible() {
        return popup.getParent() != null;
    }

    /**
     * Returns the popup container panel.
     *
     * @return completion popup panel
     */
    public AcpComposerPanel popupPanel() {
        return popup;
    }

    /**
     * Returns an immutable snapshot of the currently displayed completion items.
     *
     * @return displayed completion items
     */
    public List<CompletionItem> displayedItems() {
        final List<CompletionItem> current = new ArrayList<>();
        final var model = results.getModel();
        for (int i = 0; i < model.getSize(); i++) {
            current.add(model.getElementAt(i));
        }
        return List.copyOf(current);
    }

    /**
     * Returns the Swing list rendering completion results.
     *
     * @return results list component
     */
    public JList<CompletionItem> resultsList() {
        return results;
    }
}
