package dev.turboism.ui.panel.widget;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.util.Optional;
import java.util.function.BiConsumer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Live-search input wrapping a standard text field with an inline right-aligned clear button.
 */
public final class SearchInputPanel extends JPanel {

    private static final String CLEAR_BUTTON_SUFFIX = ".clear";
    private static final String MUTED_COLOR_KEY = "CubismCommon.mutedForeground";
    private static final int SEARCH_CLEAR_BUTTON_SIZE = 18;
    private static final int SEARCH_CLEAR_RIGHT_GAP = 4;
    private static final int SEARCH_CLEAR_GLYPH_INSET = 5;
    private static final float SEARCH_CLEAR_STROKE_WIDTH = 1.4f;
    private static final Color FALLBACK_MUTED_COLOR = new Color(0x999999);

    /** Text input field backing the search box. */
    private final JTextField field;
    /** Inline clear button overlaid on the right edge of the text field. */
    private final JButton clearButton;
    /** Guards programmatic text synchronization against re-emitting live-change events. */
    private boolean syncing;

    /**
     * Creates a live-search input panel bound to the given SDK node and action sink.
     *
     * @param input the search input specification
     * @param action the callback invoked when the search text changes
     */
    public SearchInputPanel(
            final PanelView.SearchInput input, final BiConsumer<String, Optional<UiActionEvent>> action) {
        super(null);
        setOpaque(false);
        this.field = new JTextField(input.value());
        this.field.setName(input.id());
        final Insets margin = this.field.getMargin();
        final int rightReserve = SEARCH_CLEAR_BUTTON_SIZE + SEARCH_CLEAR_RIGHT_GAP;
        this.field.setMargin(new Insets(
                margin == null ? 0 : margin.top,
                margin == null ? 0 : margin.left,
                margin == null ? 0 : margin.bottom,
                (margin == null ? 0 : margin.right) + rightReserve));

        this.clearButton = new JButton(new ClearGlyphIcon());
        this.clearButton.setName(input.id() + CLEAR_BUTTON_SUFFIX);
        this.clearButton.setOpaque(false);
        this.clearButton.setContentAreaFilled(false);
        this.clearButton.setBorderPainted(false);
        this.clearButton.setFocusPainted(false);
        this.clearButton.setFocusable(false);
        this.clearButton.setMargin(new Insets(0, 0, 0, 0));
        this.clearButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        this.clearButton.setVisible(!input.value().isEmpty());
        this.clearButton.addActionListener(ignored -> {
            field.setText("");
            field.requestFocusInWindow();
        });

        final Runnable dispatchLiveChange = () -> {
            final String currentText = field.getText();
            clearButton.setVisible(!currentText.isEmpty());
            if (!syncing) {
                action.accept(input.actionId(), Optional.of(UiActionEvent.text(input.id(), currentText)));
            }
        };
        this.field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                dispatchLiveChange.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                dispatchLiveChange.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                dispatchLiveChange.run();
            }
        });
        // Keep the clear button ahead in Z-order so it paints over the text field's right edge.
        add(this.clearButton);
        add(this.field);
    }

    /**
     * Synchronizes the field value without re-emitting a live-change action event.
     *
     * @param value the updated text value
     */
    public void syncValue(final String value) {
        if (!field.getText().equals(value)) {
            syncing = true;
            try {
                field.setText(value);
            } finally {
                syncing = false;
            }
        }
        clearButton.setVisible(!field.getText().isEmpty());
    }

    @Override
    public boolean isOptimizedDrawingEnabled() {
        return false;
    }

    @Override
    public void doLayout() {
        final int width = getWidth();
        final int height = getHeight();
        field.setBounds(0, 0, width, height);
        final Insets borderInsets = field.getInsets();
        final int rightInset = borderInsets == null ? SEARCH_CLEAR_RIGHT_GAP : Math.min(borderInsets.right, 6);
        final int x = Math.max(0, width - rightInset - SEARCH_CLEAR_BUTTON_SIZE);
        final int y = Math.max(0, (height - SEARCH_CLEAR_BUTTON_SIZE) / 2);
        clearButton.setBounds(x, y, SEARCH_CLEAR_BUTTON_SIZE, SEARCH_CLEAR_BUTTON_SIZE);
    }

    @Override
    public Dimension getPreferredSize() {
        return field.getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
        return field.getMinimumSize();
    }

    @Override
    public Dimension getMaximumSize() {
        return field.getMaximumSize();
    }

    /** Crisp vector X icon for inline search clear controls. */
    private static final class ClearGlyphIcon implements Icon {
        @Override
        public int getIconWidth() {
            return SEARCH_CLEAR_BUTTON_SIZE;
        }

        @Override
        public int getIconHeight() {
            return SEARCH_CLEAR_BUTTON_SIZE;
        }

        @Override
        public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color color = UIManager.getColor(MUTED_COLOR_KEY);
                if (color == null) {
                    color = component == null ? FALLBACK_MUTED_COLOR : component.getForeground();
                }
                g.setColor(color == null ? FALLBACK_MUTED_COLOR : color);
                g.setStroke(new BasicStroke(SEARCH_CLEAR_STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                final int x1 = x + SEARCH_CLEAR_GLYPH_INSET;
                final int y1 = y + SEARCH_CLEAR_GLYPH_INSET;
                final int x2 = x + SEARCH_CLEAR_BUTTON_SIZE - SEARCH_CLEAR_GLYPH_INSET - 1;
                final int y2 = y + SEARCH_CLEAR_BUTTON_SIZE - SEARCH_CLEAR_GLYPH_INSET - 1;
                g.drawLine(x1, y1, x2, y2);
                g.drawLine(x2, y1, x1, y2);
            } finally {
                g.dispose();
            }
        }
    }
}
