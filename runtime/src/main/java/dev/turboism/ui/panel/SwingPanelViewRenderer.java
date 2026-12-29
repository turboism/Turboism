package dev.turboism.ui.panel;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BaseMultiResolutionImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Renders immutable SDK panel values into runtime-owned Swing components. */
public final class SwingPanelViewRenderer {

    private static final String VIEW_STATE = "turboism.panel.view";
    private static final String SELECT_SYNCING = "turboism.panel.select.syncing";
    private static final String CLEAR_BUTTON_SUFFIX = ".clear";
    private static final String ACCENT_COLOR_KEY = "Component.accentColor";
    private static final String LINK_COLOR_KEY = "Component.linkColor";
    private static final String FOREGROUND_COLOR_KEY = "CubismCommon.foreground";
    private static final String MUTED_COLOR_KEY = "CubismCommon.mutedForeground";
    private static final int STACK_CHILD_STRIDE = 2;
    private static final int ICON_SIZE = 20;
    private static final int SEARCH_CLEAR_BUTTON_SIZE = 18;
    private static final int SEARCH_CLEAR_RIGHT_GAP = 4;
    private static final int SEARCH_CLEAR_GLYPH_INSET = 5;
    private static final float SEARCH_CLEAR_STROKE_WIDTH = 1.4f;
    private static final java.awt.Color FALLBACK_MUTED_COLOR = new java.awt.Color(0x999999);
    private static final BiFunction<UiIconRef, Boolean, Optional<Icon>> EMPTY_ICON_RESOLVER =
            (reference, disabled) -> Optional.empty();
    private static final Function<PanelView.HostImageKind, Optional<BufferedImage>> EMPTY_HOST_IMAGE_RESOLVER =
            kind -> Optional.empty();

    private SwingPanelViewRenderer() {}

    /**
     * Renders a panel value using the locale the Cubism host is currently running in.
     *
     * <p>Must be called on the Swing event dispatch thread: it builds live components. The
     * returned tree is freshly created and owned by the caller; the immutable {@code view} is not
     * retained, so a changed value requires a new render.
     *
     * @param view the panel value to realise
     * @param action sink invoked when a control fires, receiving the control's action id and, for
     *     value-carrying controls, the new value
     * @return the root Swing component for {@code view}
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if the tree holds a node kind this renderer does not
     *     support, or an image node whose bytes are not a readable PNG
     */
    public static JComponent render(final PanelView view, final BiConsumer<String, Optional<UiActionEvent>> action) {
        return render(view, action, dev.turboism.i18n.CubismHostLocale.resolve(), EMPTY_ICON_RESOLVER);
    }

    /**
     * Renders a panel value using an explicit locale, which affects only runtime-supplied chrome
     * such as collapsible-section affordances; plugin-supplied text is used verbatim.
     *
     * <p>Must be called on the Swing event dispatch thread.</p>
     *
     * @param view the view
     * @param action the action
     * @param locale the locale
     * @return the render
     */
    public static JComponent render(
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale) {
        return render(view, action, locale, EMPTY_ICON_RESOLVER);
    }

    /**
     * Renders a panel value with an optional Runtime icon resolver. The resolver is called only
     * for typed {@link UiInlineLabel} icon runs; its second argument requests the disabled visual
     * variant, not a disabled control. A missing or failed resolution always uses the run's
     * localized fallback text.
     *
     * <p>The resolver must be a cached, non-blocking presentation lookup suitable for the EDT.
     * Existing callers that do not provide it retain the text-only fallback path.</p>
     *
     * @param view the panel value to realise
     * @param action sink invoked when a control fires
     * @param iconResolver Runtime-owned typed icon presentation lookup
     * @return the root Swing component for {@code view}
     */
    public static JComponent render(
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        return render(view, action, dev.turboism.i18n.CubismHostLocale.resolve(), iconResolver);
    }

    /**
     * Renders with an explicit locale and Runtime-owned typed icon resolver.
     *
     * @param view the view
     * @param action the action
     * @param locale the locale
     * @param iconResolver the icon resolver
     * @return the render
     */
    public static JComponent render(
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        return render(view, action, locale, iconResolver, EMPTY_HOST_IMAGE_RESOLVER);
    }

    /**
     * Renders with an explicit locale, typed icon resolver, and host-owned image resolver.
     *
     * @param view the view
     * @param action the action
     * @param locale the locale
     * @param iconResolver the icon resolver
     * @param hostImageResolver the host image resolver
     * @return the render
     */
    public static JComponent render(
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(iconResolver, "iconResolver");
        Objects.requireNonNull(hostImageResolver, "hostImageResolver");
        return renderNode(view, action, false, locale, iconResolver, hostImageResolver);
    }

    /**
     * Updates changed presentation nodes without replacing unchanged controls.
     *
     * @param current the current
     * @param view the view
     * @param action the action
     * @param locale the locale
     * @return the update
     */
    public static JComponent update(
            final JComponent current,
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale) {
        return update(current, view, action, locale, EMPTY_HOST_IMAGE_RESOLVER);
    }

    /**
     * Updates changed presentation nodes while resolving host-owned images through {@code hostImageResolver}.
     *
     * @param current the current
     * @param view the view
     * @param action the action
     * @param locale the locale
     * @param hostImageResolver the host image resolver
     * @return the update
     */
    public static JComponent update(
            final JComponent current,
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        return update(current, view, action, locale, EMPTY_ICON_RESOLVER, hostImageResolver);
    }

    static JComponent update(
            final JComponent current,
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(hostImageResolver, "hostImageResolver");
        final Object previous = current.getClientProperty(VIEW_STATE);
        if (view.equals(previous)) return current;
        final boolean retained;
        if (previous instanceof PanelView.Scroll
                && view instanceof PanelView.Scroll next
                && current instanceof JScrollPane scroll) {
            final JComponent child = (JComponent) scroll.getViewport().getView();
            final JComponent updated = update(child, next.child(), action, locale, iconResolver, hostImageResolver);
            if (updated != child) scroll.setViewportView(updated);
            retained = true;
        } else if (previous instanceof PanelView.Column old
                && view instanceof PanelView.Column next
                && current instanceof JPanel panel) {
            updateColumn(panel, old.children(), next.children(), action, locale, iconResolver, hostImageResolver);
            retained = true;
        } else if (previous instanceof PanelView.Row old
                && view instanceof PanelView.Row next
                && old.children().size() == next.children().size()
                && current instanceof JPanel panel) {
            updateRow(panel, next.children(), action, locale, iconResolver, hostImageResolver);
            retained = true;
        } else if (previous instanceof PanelView.Padded old
                && view instanceof PanelView.Padded next
                && old.top() == next.top()
                && old.left() == next.left()
                && old.bottom() == next.bottom()
                && old.right() == next.right()
                && current instanceof JPanel panel) {
            updateBorderChild(
                    panel, BorderLayout.CENTER, next.child(), action, locale, iconResolver, hostImageResolver);
            retained = true;
        } else if (previous instanceof PanelView.Centered old
                && view instanceof PanelView.Centered next
                && old.preferredWidth() == next.preferredWidth()
                && old.preferredHeight() == next.preferredHeight()
                && current instanceof JPanel panel
                && panel.getComponentCount() == 1) {
            updateCenteredChild(panel, next.child(), action, locale, iconResolver, hostImageResolver);
            retained = true;
        } else if (previous instanceof PanelView.SpaceBetween
                && view instanceof PanelView.SpaceBetween next
                && current instanceof JPanel panel) {
            updateBorderChild(panel, BorderLayout.CENTER, next.left(), action, locale, iconResolver, hostImageResolver);
            updateBorderChild(panel, BorderLayout.EAST, next.right(), action, locale, iconResolver, hostImageResolver);
            retained = true;
        } else if (previous instanceof PanelView.SearchInput old
                && view instanceof PanelView.SearchInput next
                && old.id().equals(next.id())
                && old.actionId().equals(next.actionId())
                && old.label().equals(next.label())
                && current instanceof JPanel panel
                && ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER)
                        instanceof SearchInputPanel searchPanel) {
            searchPanel.syncValue(next.value());
            retained = true;
        } else if (previous instanceof PanelView.TextInput old
                && view instanceof PanelView.TextInput next
                && old.id().equals(next.id())
                && old.actionId().equals(next.actionId())
                && old.label().equals(next.label())
                && current instanceof JPanel panel
                && ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER)
                        instanceof JTextField field) {
            if (!field.getText().equals(next.value())) {
                field.setText(next.value());
            }
            if (field.isEnabled() != next.enabled()) {
                field.setEnabled(next.enabled());
            }
            retained = true;
        } else if (previous instanceof PanelView.Select old
                && view instanceof PanelView.Select next
                && old.id().equals(next.id())
                && old.actionId().equals(next.actionId())
                && old.label().equals(next.label())
                && old.options().equals(next.options())
                && current instanceof JPanel panel
                && ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER)
                        instanceof JComboBox<?> combo) {
            syncSelectedOption(combo, next);
            retained = true;
        } else if (previous instanceof PanelView.Toggle old
                && view instanceof PanelView.Toggle next
                && old.id().equals(next.id())
                && old.actionId().equals(next.actionId())
                && (old.inlineLabel() != null) == (next.inlineLabel() != null)
                && current instanceof JCheckBox checkbox) {
            checkbox.setSelected(next.selected());
            if (checkbox instanceof InlineLabelCheckBox inline && next.inlineLabel() != null) {
                if (!Objects.equals(old.inlineLabel(), next.inlineLabel())) {
                    inline.setInlineLabel(next.inlineLabel());
                }
                if (old.grayed() != next.grayed()) {
                    inline.setGrayed(next.grayed());
                }
            } else {
                if (!old.label().equals(next.label())) {
                    checkbox.setText("<html>" + htmlEscape(next.label()) + "</html>");
                }
                if (old.grayed() != next.grayed()) {
                    checkbox.setForeground(next.grayed() ? InlineLabelCheckBox.disabledForeground() : null);
                }
            }
            retained = true;
        } else if (previous instanceof PanelView.Text old
                && view instanceof PanelView.Text next
                && old.inlineLabel() == null
                && next.inlineLabel() == null
                && old.centered() == next.centered()
                && old.grayed() == next.grayed()
                && Float.compare(old.fontScale(), next.fontScale()) == 0
                && current instanceof JLabel label) {
            final String escaped = htmlEscape(next.value());
            label.setText(
                    next.centered()
                            ? "<html><div style='text-align:center'>" + escaped + "</div></html>"
                            : "<html>" + escaped + "</html>");
            retained = true;
        } else if (previous instanceof PanelView.Text old
                && view instanceof PanelView.Text next
                && old.inlineLabel() != null
                && old.inlineLabel().equals(next.inlineLabel())
                && old.centered() == next.centered()
                && Float.compare(old.fontScale(), next.fontScale()) == 0
                && current instanceof InlineLabelText inline) {
            if (old.grayed() != next.grayed()) {
                inline.setGrayed(next.grayed());
            }
            retained = true;
        } else if (previous instanceof PanelView.IconButton old
                && view instanceof PanelView.IconButton next
                && old.id().equals(next.id())
                && old.actionId().equals(next.actionId())
                && current instanceof JButton button) {
            button.setToolTipText(next.tooltip());
            if (!java.util.Arrays.equals(old.pngBytes(), next.pngBytes())) {
                button.setIcon(new ThemedMaskIcon(next.pngBytes(), ICON_SIZE));
            }
            retained = true;
        } else if (previous instanceof PanelView.Button old
                && view instanceof PanelView.Button next
                && old.id().equals(next.id())
                && old.actionId().equals(next.actionId())
                && current instanceof JButton button) {
            if (!old.label().equals(next.label())) {
                button.setText(next.label());
            }
            if (button.isEnabled() != next.enabled()) {
                button.setEnabled(next.enabled());
            }
            retained = true;
        } else {
            retained = false;
        }
        if (!retained) return render(view, action, locale, iconResolver, hostImageResolver);
        current.putClientProperty(VIEW_STATE, view);
        current.revalidate();
        current.repaint();
        return current;
    }

    private static void updateColumn(
            final JPanel panel,
            final java.util.List<PanelView> previousChildren,
            final java.util.List<PanelView> nextChildren,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        final int oldCount = previousChildren.size();
        final int nextCount = nextChildren.size();
        if (oldCount == nextCount && samePositionalKeys(previousChildren, nextChildren)) {
            updateStack(panel, nextChildren, action, locale, iconResolver, hostImageResolver);
            return;
        }
        final java.util.List<JComponent> oldComponents = new java.util.ArrayList<>(oldCount);
        final java.util.Map<String, JComponent> keyedOld = new java.util.HashMap<>();
        final java.util.ArrayDeque<JComponent> reusableSeparators = new java.util.ArrayDeque<>();
        for (int index = 0; index < oldCount; index++) {
            final JComponent component = (JComponent) panel.getComponent(index * STACK_CHILD_STRIDE);
            oldComponents.add(component);
            final PanelView oldNode = previousChildren.get(index);
            final String key = stableChildKey(oldNode);
            if (key != null) {
                keyedOld.putIfAbsent(key, component);
            } else if (oldNode instanceof PanelView.Separator) {
                reusableSeparators.addLast(component);
            }
        }
        final java.util.List<JComponent> targetChildren = new java.util.ArrayList<>(nextCount);
        for (int index = 0; index < nextCount; index++) {
            final PanelView nextNode = nextChildren.get(index);
            final String key = stableChildKey(nextNode);
            final JComponent resolved;
            if (key != null) {
                final JComponent existing = keyedOld.remove(key);
                resolved = existing != null
                        ? update(existing, nextNode, action, locale, iconResolver, hostImageResolver)
                        : renderNode(nextNode, action, false, locale, iconResolver, hostImageResolver);
            } else if (nextNode instanceof PanelView.Separator && !reusableSeparators.isEmpty()) {
                resolved = reusableSeparators.removeFirst();
                resolved.putClientProperty(VIEW_STATE, nextNode);
            } else if (index < oldCount
                    && stableChildKey(previousChildren.get(index)) == null
                    && previousChildren.get(index).getClass() == nextNode.getClass()) {
                resolved = update(oldComponents.get(index), nextNode, action, locale, iconResolver, hostImageResolver);
            } else {
                resolved = renderNode(nextNode, action, false, locale, iconResolver, hostImageResolver);
            }
            targetChildren.add(resolved);
        }
        int sharedPrefix = 0;
        final int minCount = Math.min(oldCount, nextCount);
        while (sharedPrefix < minCount && oldComponents.get(sharedPrefix) == targetChildren.get(sharedPrefix)) {
            sharedPrefix++;
        }
        if (sharedPrefix == oldCount && nextCount > oldCount) {
            for (int index = oldCount; index < nextCount; index++) {
                if (index > 0) {
                    panel.add(Box.createVerticalStrut(2));
                }
                final JComponent added = targetChildren.get(index);
                configureColumnChild(added);
                panel.add(added);
            }
            return;
        }
        if (sharedPrefix == nextCount && nextCount < oldCount) {
            final int targetComponentCount = nextCount == 0 ? 0 : nextCount * STACK_CHILD_STRIDE - 1;
            while (panel.getComponentCount() > targetComponentCount) {
                panel.remove(panel.getComponentCount() - 1);
            }
            return;
        }
        panel.removeAll();
        for (int index = 0; index < nextCount; index++) {
            if (index > 0) {
                panel.add(Box.createVerticalStrut(2));
            }
            final JComponent child = targetChildren.get(index);
            configureColumnChild(child);
            panel.add(child);
        }
    }

    private static boolean samePositionalKeys(
            final java.util.List<PanelView> previousChildren, final java.util.List<PanelView> nextChildren) {
        for (int index = 0; index < previousChildren.size(); index++) {
            if (!Objects.equals(stableChildKey(previousChildren.get(index)), stableChildKey(nextChildren.get(index)))) {
                return false;
            }
        }
        return true;
    }

    private static String stableChildKey(final PanelView node) {
        if (node instanceof PanelView.Toggle toggle) {
            return "toggle:" + toggle.id();
        }
        if (node instanceof PanelView.IconButton button) {
            return "icon-button:" + button.id();
        }
        if (node instanceof PanelView.Button button) {
            return "button:" + button.id();
        }
        return null;
    }

    private static void configureColumnChild(final JComponent child) {
        child.setAlignmentX(Component.LEFT_ALIGNMENT);
        child.setMaximumSize(new Dimension(Integer.MAX_VALUE, child.getMaximumSize().height));
    }

    private static void updateStack(
            final JPanel panel,
            final java.util.List<PanelView> children,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        for (int index = 0; index < children.size(); index++) {
            final int componentIndex = index * STACK_CHILD_STRIDE;
            final JComponent child = (JComponent) panel.getComponent(componentIndex);
            final JComponent updated =
                    update(child, children.get(index), action, locale, iconResolver, hostImageResolver);
            if (updated != child) {
                configureColumnChild(updated);
                panel.remove(componentIndex);
                panel.add(updated, componentIndex);
            }
        }
    }

    private static void updateRow(
            final JPanel panel,
            final java.util.List<PanelView> children,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        for (int index = 0; index < children.size(); index++) {
            final int componentIndex = index * STACK_CHILD_STRIDE;
            final JComponent child = (JComponent) panel.getComponent(componentIndex);
            final JComponent updated =
                    update(child, children.get(index), action, locale, iconResolver, hostImageResolver);
            if (updated != child) {
                updated.setAlignmentY(Component.CENTER_ALIGNMENT);
                panel.remove(componentIndex);
                panel.add(updated, componentIndex);
            }
        }
    }

    private static void updateCenteredChild(
            final JPanel panel,
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        final JComponent child = (JComponent) panel.getComponent(0);
        final JComponent updated = update(child, view, action, locale, iconResolver, hostImageResolver);
        if (updated != child) {
            final GridBagLayout layout = (GridBagLayout) panel.getLayout();
            final GridBagConstraints constraints = layout.getConstraints(child);
            panel.remove(child);
            panel.add(updated, constraints);
        }
    }

    private static void syncSelectedOption(final JComboBox<?> combo, final PanelView.Select next) {
        final Object currentSelected = combo.getSelectedItem();
        if (currentSelected instanceof PanelView.Option option && option.value().equals(next.selectedValue())) {
            return;
        }
        final PanelView.Option target = next.options().stream()
                .filter(option -> option.value().equals(next.selectedValue()))
                .findFirst()
                .orElseThrow();
        final boolean[] syncing = (boolean[]) combo.getClientProperty(SELECT_SYNCING);
        if (syncing != null) {
            syncing[0] = true;
        }
        try {
            combo.setSelectedItem(target);
        } finally {
            if (syncing != null) {
                syncing[0] = false;
            }
        }
    }

    private static void updateBorderChild(
            final JPanel panel,
            final String constraint,
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        final JComponent child = (JComponent) ((BorderLayout) panel.getLayout()).getLayoutComponent(constraint);
        final JComponent updated = update(child, view, action, locale, iconResolver, hostImageResolver);
        if (updated != child) {
            panel.remove(child);
            panel.add(updated, constraint);
        }
    }

    /**
     * Re-resolves typed inline icon runs in an existing rendered tree and drops stale icon
     * presentations. Call this on the Swing event dispatch thread after a cached provider,
     * theme, or display scale changes; the injected resolver must remain non-blocking.
     *
     * @param root rendered component tree to refresh
     * @throws NullPointerException if {@code root} is {@code null}
     */
    public static void refreshInlineLabelPresentation(final JComponent root) {
        Objects.requireNonNull(root, "root");
        refreshInlineLabelPresentation((Component) root);
    }

    private static void refreshInlineLabelPresentation(final Component component) {
        if (component instanceof InlineLabelCheckBox checkbox) {
            checkbox.refreshPresentation();
        } else if (component instanceof InlineLabelText text) {
            text.refreshPresentation();
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                refreshInlineLabelPresentation(child);
            }
        }
    }

    private static JComponent renderNode(
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final boolean chartTitleSuppressed,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        final JComponent rendered =
                renderElement(view, action, chartTitleSuppressed, locale, iconResolver, hostImageResolver);
        rendered.putClientProperty(VIEW_STATE, view);
        return rendered;
    }

    private static JComponent renderElement(
            final PanelView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final boolean chartTitleSuppressed,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        if (view instanceof PanelView.Column column) {
            return container(
                    column.children(),
                    BoxLayout.Y_AXIS,
                    action,
                    chartTitleSuppressed,
                    locale,
                    iconResolver,
                    hostImageResolver);
        }
        if (view instanceof PanelView.Row row) {
            return container(
                    row.children(),
                    BoxLayout.X_AXIS,
                    action,
                    chartTitleSuppressed,
                    locale,
                    iconResolver,
                    hostImageResolver);
        }

        if (view instanceof PanelView.Chart chart) {
            final ChartComponent component = new ChartComponent(chart, !chartTitleSuppressed);
            component.setName(chart.id());
            return component;
        }
        if (view instanceof PanelView.Text text) {
            if (text.inlineLabel() != null) {
                return new InlineLabelText(
                        text.inlineLabel(), text.grayed(), text.centered(), text.fontScale(), iconResolver);
            }
            // JLabel with HTML so long values wrap; centered variant aligns
            // the text in the middle of its region (e.g. the panel header).
            final String escaped = htmlEscape(text.value());
            final String html = text.centered()
                    ? "<html><div style='text-align:center'>" + escaped + "</div></html>"
                    : "<html>" + escaped + "</html>";
            final JLabel label = new ThemedLabel("", text.grayed() ? LabelRole.MUTED : LabelRole.NORMAL);
            label.putClientProperty(javax.swing.JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
            if (text.fontScale() != 1.0f) {
                final java.awt.Font font = label.getFont();
                if (font != null) {
                    label.setFont(font.deriveFont(font.getSize2D() * text.fontScale()));
                }
            }
            label.setText(html);
            return label;
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            final JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(
                    renderNode(leftRow.left(), action, false, locale, iconResolver, hostImageResolver),
                    BorderLayout.WEST);
            final JComponent rightContent =
                    renderNode(leftRow.right(), action, false, locale, iconResolver, hostImageResolver);
            final JPanel right = new JPanel(new GridBagLayout());
            right.setOpaque(false);
            final GridBagConstraints constraints = new GridBagConstraints();
            constraints.gridx = 0;
            constraints.gridy = 0;
            constraints.anchor = GridBagConstraints.WEST;
            // Stretch unpinned content across the remaining row width so short titles do not
            // squeeze sibling labels down to a rounded HTML preferred width and wrap/clip them.
            constraints.fill = rightContent.getMaximumSize().width == Integer.MAX_VALUE
                    ? GridBagConstraints.HORIZONTAL
                    : GridBagConstraints.NONE;
            constraints.weightx = 1.0;
            constraints.weighty = 1.0;
            right.add(rightContent, constraints);
            panel.add(right, BorderLayout.CENTER);
            panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height));
            return panel;
        }
        if (view instanceof PanelView.SpaceBetween between) {
            final JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(
                    renderNode(between.left(), action, false, locale, iconResolver, hostImageResolver),
                    BorderLayout.CENTER);
            panel.add(
                    renderNode(between.right(), action, false, locale, iconResolver, hostImageResolver),
                    BorderLayout.EAST);
            panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height));
            return panel;
        }
        if (view instanceof PanelView.Centered centered) {
            final JPanel panel = new JPanel(new GridBagLayout());
            panel.setOpaque(false);
            final GridBagConstraints constraints = new GridBagConstraints();
            constraints.gridx = 0;
            constraints.gridy = 0;
            final JComponent content =
                    renderNode(centered.child(), action, false, locale, iconResolver, hostImageResolver);
            if (centered.preferredWidth() > 0 || centered.preferredHeight() > 0) {
                // A zero dimension keeps the child's natural size in that direction.
                final Dimension natural = content.getPreferredSize();
                final Dimension fixed = new Dimension(
                        centered.preferredWidth() > 0 ? centered.preferredWidth() : natural.width,
                        centered.preferredHeight() > 0 ? centered.preferredHeight() : natural.height);
                panel.setPreferredSize(fixed);
                panel.setMinimumSize(fixed);
                // A pinned width is an upper bound too: a parent that stretches its child must not
                // widen a block whose width the caller chose (the details list pins 320 px).
                panel.setMaximumSize(new Dimension(
                        centered.preferredWidth() > 0 ? centered.preferredWidth() : Integer.MAX_VALUE,
                        Integer.MAX_VALUE));
                // Fill horizontally so a pinned-width text block wraps inside its cell. Fill
                // vertically only when the child would overflow the cell: filling both axes makes a
                // short child stretch to the cell height, and a vertical stack then pins its content
                // to the top instead of centering it — the "No preview" placeholder sat at the top.
                final boolean overflowY = natural.height > fixed.height;
                constraints.fill = overflowY ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
                constraints.weightx = 1.0;
                constraints.weighty = 1.0;
            }
            panel.add(content, constraints);
            if (centered.preferredWidth() <= 0) {
                panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
            }
            return panel;
        }
        if (view instanceof PanelView.Link link) {
            final JLabel label = new ThemedLabel(
                    "<html><div style='text-align:center'><nobr><u>" + htmlEscape(link.label())
                            + "</u></nobr></div></html>",
                    LabelRole.LINK);
            label.setName(link.id());
            label.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
            label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            label.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(final MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        action.accept(link.actionId(), Optional.of(UiActionEvent.text(link.id(), link.id())));
                    }
                }
            });
            return label;
        }
        if (view instanceof PanelView.Image image) {
            final JLabel label = new JLabel();
            label.setName("panel-image");
            label.setIcon(icon(image.pngBytes()));
            label.setToolTipText(image.altText());
            label.setPreferredSize(new Dimension(
                    label.getIcon().getIconWidth(), label.getIcon().getIconHeight()));
            return label;
        }
        if (view instanceof PanelView.ScaledImage image) {
            return scaledImageLabel(image);
        }
        if (view instanceof PanelView.HostImage image) {
            return hostImageLabel(image, hostImageResolver);
        }
        if (view instanceof PanelView.Padded padded) {
            final JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.setBorder(
                    BorderFactory.createEmptyBorder(padded.top(), padded.left(), padded.bottom(), padded.right()));
            panel.add(
                    renderNode(padded.child(), action, false, locale, iconResolver, hostImageResolver),
                    BorderLayout.CENTER);
            panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height));
            return panel;
        }
        if (view instanceof PanelView.IconButton iconButton) {
            final JButton component = new JButton();
            component.setName(iconButton.id());
            component.setToolTipText(iconButton.tooltip());
            component.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            component.setContentAreaFilled(false);
            component.setBorderPainted(false);
            component.setFocusPainted(false);
            component.setOpaque(false);
            component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            component.setIcon(new ThemedMaskIcon(iconButton.pngBytes(), ICON_SIZE));
            component.setPreferredSize(new Dimension(30, 30));
            component.addActionListener(ignored -> action.accept(
                    iconButton.actionId(), Optional.of(UiActionEvent.text(iconButton.id(), iconButton.id()))));
            return component;
        }
        if (view instanceof PanelView.ColorIconButton colorIcon) {
            final JButton component = new JButton();
            component.setName(colorIcon.id());
            component.setToolTipText(colorIcon.tooltip());
            component.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            component.setContentAreaFilled(false);
            component.setBorderPainted(false);
            component.setFocusPainted(false);
            component.setOpaque(false);
            component.setIcon(new ColorImageIcon(colorIcon.pngBytes(), ICON_SIZE));
            component.setPreferredSize(new Dimension(30, 30));
            component.setEnabled(colorIcon.enabled());
            if (colorIcon.enabled()) component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            component.addActionListener(ignored -> action.accept(
                    colorIcon.actionId(), Optional.of(UiActionEvent.text(colorIcon.id(), colorIcon.id()))));
            return component;
        }
        if (view instanceof PanelView.Button button) {
            final JButton component = new JButton(button.label());
            component.setName(button.id());
            component.setEnabled(button.enabled());
            component.addActionListener(ignored -> action.accept(button.actionId(), Optional.empty()));
            return component;
        }
        if (view instanceof PanelView.TextInput input) {
            final JTextField component = new JTextField(input.value());
            component.setName(input.id());
            component.setEnabled(input.enabled());
            component.addActionListener(ignored ->
                    action.accept(input.actionId(), Optional.of(UiActionEvent.text(input.id(), component.getText()))));
            return labelled(input.label(), component);
        }
        if (view instanceof PanelView.SearchInput input) {
            final SearchInputPanel component = new SearchInputPanel(input, action);
            return labelled(input.label(), component);
        }
        if (view instanceof PanelView.Select select) {
            final JComboBox<PanelView.Option> component =
                    new JComboBox<>(select.options().toArray(PanelView.Option[]::new));
            final boolean[] syncing = {false};
            component.putClientProperty(SELECT_SYNCING, syncing);
            component.setName(select.id());
            component.setSelectedItem(select.options().stream()
                    .filter(option -> option.value().equals(select.selectedValue()))
                    .findFirst()
                    .orElseThrow());
            component.addActionListener(ignored -> {
                if (syncing[0]) {
                    return;
                }
                final PanelView.Option selected = (PanelView.Option) component.getSelectedItem();
                if (selected != null) {
                    action.accept(
                            select.actionId(), Optional.of(UiActionEvent.selection(select.id(), selected.value())));
                }
            });
            return labelled(select.label(), component);
        }
        if (view instanceof PanelView.Toggle toggle) {
            if (toggle.inlineLabel() != null) {
                final InlineLabelCheckBox component = new InlineLabelCheckBox(
                        toggle.id(), toggle.inlineLabel(), toggle.selected(), toggle.grayed(), iconResolver);
                component.addActionListener(ignored -> action.accept(
                        toggle.actionId(), Optional.of(UiActionEvent.toggle(toggle.id(), component.isSelected()))));
                return component;
            }
            // Keep the established HTML-backed string renderer byte-for-byte in spirit for legacy
            // string toggles. The typed path above deliberately avoids HTML so literal plugin text
            // and fallback text cannot be interpreted as markup.
            final JCheckBox component =
                    new JCheckBox("<html>" + htmlEscape(toggle.label()) + "</html>", toggle.selected());
            component.setName(toggle.id());
            if (toggle.grayed()) {
                component.setForeground(InlineLabelCheckBox.disabledForeground());
            }
            component.addActionListener(ignored -> action.accept(
                    toggle.actionId(), Optional.of(UiActionEvent.toggle(toggle.id(), component.isSelected()))));
            return component;
        }
        if (view instanceof PanelView.Scroll scroll) {
            final JScrollPane pane = new JScrollPane(
                    renderNode(scroll.child(), action, false, locale, iconResolver, hostImageResolver),
                    JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                    JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            // Let the enclosing Y-axis layout hand the pane the available height
            // instead of growing to the child's preferred height, so long lists
            // scroll inside the panel instead of being clipped.
            pane.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
            return pane;
        }

        if (view instanceof PanelView.Grid grid) {
            final JPanel panel = new ScrollableFillPanel(new GridLayout(0, grid.columns(), 12, 12));
            panel.setOpaque(false);
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.setAlignmentY(Component.TOP_ALIGNMENT);
            for (PanelView child : grid.children()) {
                panel.add(renderNode(child, action, false, locale, iconResolver, hostImageResolver));
            }
            // Also cap the height when a parent layout honors maximum size instead of Scrollable.
            panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height));
            return panel;
        }

        if (view instanceof PanelView.Card card) {
            final CardSurface panel = new CardSurface();
            panel.setName(card.id());
            panel.setOpaque(false);
            panel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            panel.setBorder(
                    card.bordered()
                            ? javax.swing.BorderFactory.createCompoundBorder(
                                    new ThemedCardBorder(), javax.swing.BorderFactory.createEmptyBorder(6, 6, 6, 6))
                            : javax.swing.BorderFactory.createEmptyBorder(4, 6, 4, 6));
            panel.add(
                    renderNode(card.content(), action, false, locale, iconResolver, hostImageResolver),
                    BorderLayout.CENTER);
            installCardFeedback(panel);
            installCardActivation(panel, card, action);
            return panel;
        }

        if (view instanceof PanelView.CollapsibleSection section) {
            // A section holding exactly one chart already carries the chart
            // label as its border title; suppress the duplicated inner title
            // (runtime-private single-chart optimization, no SDK change).
            final boolean singleChart =
                    section.children().size() == 1 && section.children().get(0) instanceof PanelView.Chart;
            return CollapsibleSection.create(
                    section.title(),
                    container(
                            section.children(),
                            BoxLayout.Y_AXIS,
                            action,
                            singleChart,
                            locale,
                            iconResolver,
                            hostImageResolver),
                    section.expandedByDefault(),
                    locale);
        }
        if (view instanceof PanelView.Separator) {
            return new JSeparator();
        }
        throw new IllegalArgumentException(
                "unsupported panel view: " + view.getClass().getName());
    }

    private enum LabelRole {
        NORMAL,
        MUTED,
        LINK
    }

    /** Re-resolves semantic text colors when the host refreshes its theme. */
    private static final class ThemedLabel extends JLabel {
        private final LabelRole role;

        private ThemedLabel(final String text, final LabelRole role) {
            super(text);
            this.role = role;
            refreshColor();
        }

        @Override
        public void updateUI() {
            super.updateUI();
            refreshColor();
        }

        private void refreshColor() {
            final java.awt.Color color;
            if (role == LabelRole.LINK) {
                final java.awt.Color accent = javax.swing.UIManager.getColor(ACCENT_COLOR_KEY);
                color = accent == null ? javax.swing.UIManager.getColor(LINK_COLOR_KEY) : accent;
            } else if (role == LabelRole.MUTED) {
                final java.awt.Color muted = javax.swing.UIManager.getColor(MUTED_COLOR_KEY);
                final java.awt.Color disabled = javax.swing.UIManager.getColor("Label.disabledForeground");
                color = muted == null ? disabled == null ? FALLBACK_MUTED_COLOR : disabled : muted;
            } else {
                color = javax.swing.UIManager.getColor(FOREGROUND_COLOR_KEY);
            }
            if (color != null) setForeground(new javax.swing.plaf.ColorUIResource(color));
        }
    }

    /** Keeps card outlines consistent with live theme defaults. */
    private static final class ThemedCardBorder extends javax.swing.border.LineBorder {
        private static final int THICKNESS = 1;

        private ThemedCardBorder() {
            super(cardBorderColor(), THICKNESS, true);
        }

        @Override
        public void paintBorder(
                final Component component,
                final java.awt.Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            lineColor = cardBorderColor();
            super.paintBorder(component, graphics, x, y, width, height);
        }
    }

    /** Theme-tinted alpha-mask icon used by plugin icon buttons. */
    private static final class ThemedMaskIcon implements Icon {
        private final BufferedImage mask;
        private final int size;
        private java.awt.Color tint;
        private BufferedImage tinted;

        private ThemedMaskIcon(final byte[] pngBytes, final int size) {
            try {
                this.mask = ImageIO.read(new ByteArrayInputStream(pngBytes));
            } catch (Exception failure) {
                throw new IllegalArgumentException("pngBytes must be a readable PNG", failure);
            }
            if (mask == null) {
                throw new IllegalArgumentException("pngBytes must be a readable PNG");
            }
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(final Component component, final java.awt.Graphics graphics, final int x, final int y) {
            java.awt.Color color = component == null ? null : component.getForeground();
            if (color == null) {
                color = javax.swing.UIManager.getColor("Label.foreground");
            }
            if (color == null) {
                color = java.awt.Color.GRAY;
            }
            if (tinted == null || !color.equals(tint)) {
                tinted = new BufferedImage(mask.getWidth(), mask.getHeight(), BufferedImage.TYPE_INT_ARGB);
                final Graphics2D tintGraphics = tinted.createGraphics();
                try {
                    tintGraphics.drawImage(mask, 0, 0, null);
                    tintGraphics.setComposite(java.awt.AlphaComposite.SrcIn);
                    tintGraphics.setColor(color);
                    tintGraphics.fillRect(0, 0, tinted.getWidth(), tinted.getHeight());
                } finally {
                    tintGraphics.dispose();
                }
                tint = color;
            }
            final Graphics2D copy = (Graphics2D) graphics.create();
            try {
                copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                copy.drawImage(tinted, x, y, size, size, null);
            } finally {
                copy.dispose();
            }
        }
    }

    /**
     * Fixed-size icon that keeps the PNG colours.
     *
     * <p>A disabled control keeps the same silhouette and paints the glyph at reduced alpha, so the
     * surrounding layout never changes when a control becomes available.</p>
     */
    private static final class ColorImageIcon implements Icon {
        private static final float DISABLED_ALPHA = 0.35f;
        private final BufferedImage glyph;
        private final int size;

        private ColorImageIcon(final byte[] pngBytes, final int size) {
            try {
                this.glyph = ImageIO.read(new ByteArrayInputStream(pngBytes));
            } catch (Exception failure) {
                throw new IllegalArgumentException("pngBytes must be a readable PNG", failure);
            }
            if (glyph == null) {
                throw new IllegalArgumentException("pngBytes must be a readable PNG");
            }
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(final Component component, final java.awt.Graphics graphics, final int x, final int y) {
            final Graphics2D copy = (Graphics2D) graphics.create();
            try {
                copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                if (component != null && !component.isEnabled()) {
                    copy.setComposite(
                            java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, DISABLED_ALPHA));
                }
                copy.drawImage(glyph, x, y, size, size, null);
            } finally {
                copy.dispose();
            }
        }
    }

    private static Icon icon(final byte[] pngBytes) {
        try {
            return new ImageIcon(ImageIO.read(new ByteArrayInputStream(pngBytes)));
        } catch (Exception failure) {
            throw new IllegalArgumentException("pngBytes must be a readable PNG", failure);
        }
    }

    /**
     * Gives a card a visible hover and press state across its whole surface.
     *
     * <p>The state is installed on the card and every rendered descendant. A container only receives
     * a mouse-entered event for the pixels no child covers, and a board card is covered edge to edge
     * by its preview and labels, so the card panel alone never saw the pointer. The tint is painted
     * by {@link CardSurface}; the outline state is painted by {@link InteractiveCardBorder}.</p>
     */
    private static void installCardFeedback(final CardSurface panel) {
        final InteractiveCardBorder interactive = borderedBorder(panel);
        final CardFeedback feedback = new CardFeedback(panel, interactive);
        feedback.attach(panel);
    }

    private static InteractiveCardBorder borderedBorder(final CardSurface panel) {
        if (!(panel.getBorder() instanceof javax.swing.border.CompoundBorder compound)
                || !(compound.getOutsideBorder() instanceof ThemedCardBorder themed)) {
            return null;
        }
        final InteractiveCardBorder interactive = new InteractiveCardBorder(panel, themed.getLineColor(), true);
        panel.setBorder(javax.swing.BorderFactory.createCompoundBorder(interactive, compound.getInsideBorder()));
        return interactive;
    }

    /**
     * Tracks the pointer over one card subtree.
     *
     * <p>Entering a child exits its parent, so the counter may touch zero between two events of the
     * same dispatch cycle. The painted state is recomputed when the cycle ends, which keeps the
     * highlight from flickering at every internal boundary.</p>
     */
    private static final class CardFeedback extends MouseAdapter {
        private final CardSurface surface;
        private final InteractiveCardBorder interactive;
        private int hovered;
        private boolean pressed;

        private CardFeedback(final CardSurface surface, final InteractiveCardBorder interactive) {
            this.surface = surface;
            this.interactive = interactive;
        }

        private void attach(final Component component) {
            component.addMouseListener(this);
            if (component instanceof java.awt.Container container) {
                for (Component child : container.getComponents()) {
                    attach(child);
                }
            }
        }

        @Override
        public void mouseEntered(final MouseEvent event) {
            hovered++;
            schedule();
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            hovered = Math.max(0, hovered - 1);
            if (hovered == 0) pressed = false;
            schedule();
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            if (SwingUtilities.isLeftMouseButton(event)) {
                pressed = true;
                schedule();
            }
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            if (pressed) {
                pressed = false;
                schedule();
            }
        }

        private void schedule() {
            if (pending) return;
            pending = true;
            SwingUtilities.invokeLater(this::apply);
        }

        private void apply() {
            pending = false;
            surface.setInteractionState(hovered > 0, pressed);
            if (interactive != null) {
                interactive.setHovered(hovered > 0);
                interactive.setPressed(pressed);
            }
        }

        private boolean pending;
    }

    /** Card container that paints the hover and press tint its border alone could not show. */
    private static final class CardSurface extends JPanel {
        private static final int CORNER_RADIUS = 8;
        /** Accent coverage of the card area: light enough to keep text readable in either theme. */
        private static final int HOVER_ALPHA = 28;

        private static final int PRESS_ALPHA = 64;

        private boolean hovered;
        private boolean pressed;

        private CardSurface() {
            super(new BorderLayout());
        }

        private void setInteractionState(final boolean hovered, final boolean pressed) {
            if (this.hovered == hovered && this.pressed == pressed) return;
            this.hovered = hovered;
            this.pressed = pressed;
            repaint();
        }

        @Override
        protected void paintComponent(final java.awt.Graphics graphics) {
            if (hovered || pressed) {
                java.awt.Color accent = javax.swing.UIManager.getColor(ACCENT_COLOR_KEY);
                if (accent == null) accent = getForeground();
                final int alpha = pressed ? PRESS_ALPHA : HOVER_ALPHA;
                final Graphics2D copy = (Graphics2D) graphics.create();
                try {
                    copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    copy.setColor(new java.awt.Color(accent.getRed(), accent.getGreen(), accent.getBlue(), alpha));
                    copy.fillRoundRect(0, 0, getWidth(), getHeight(), CORNER_RADIUS, CORNER_RADIUS);
                } finally {
                    copy.dispose();
                }
            }
            super.paintComponent(graphics);
        }
    }

    /** Card outline that brightens on hover and switches to the accent colour while pressed. */
    private static final class InteractiveCardBorder extends javax.swing.border.AbstractBorder {
        private static final int THICKNESS = 1;
        private static final float HOVER_ALPHA = 0.55f;
        private final JComponent owner;
        private final java.awt.Color base;
        private final boolean draw;
        private boolean hovered;
        private boolean pressed;

        private InteractiveCardBorder(final JComponent owner, final java.awt.Color base, final boolean draw) {
            this.owner = owner;
            this.base = base;
            this.draw = draw;
        }

        private void setHovered(final boolean value) {
            if (hovered == value) return;
            hovered = value;
            owner.repaint();
        }

        private void setPressed(final boolean value) {
            if (pressed == value) return;
            pressed = value;
            owner.repaint();
        }

        @Override
        public java.awt.Insets getBorderInsets(final Component component) {
            return new java.awt.Insets(THICKNESS, THICKNESS, THICKNESS, THICKNESS);
        }

        @Override
        public void paintBorder(
                final Component component,
                final java.awt.Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            if (!draw || width <= 0 || height <= 0) return;
            java.awt.Color color = base;
            if (pressed) {
                final java.awt.Color accent = javax.swing.UIManager.getColor(ACCENT_COLOR_KEY);
                color = accent == null ? brighten(base) : accent;
            } else if (hovered) {
                color = brighten(base);
            }
            final Graphics2D copy = (Graphics2D) graphics.create();
            try {
                copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                copy.setColor(color);
                copy.setStroke(new java.awt.BasicStroke(THICKNESS));
                copy.drawRoundRect(x, y, width - 1, height - 1, 8, 8);
            } finally {
                copy.dispose();
            }
        }

        private static java.awt.Color brighten(final java.awt.Color color) {
            final int alpha = Math.round(255 * HOVER_ALPHA);
            return new java.awt.Color(
                    color.getRed(), color.getGreen(), color.getBlue(), Math.max(color.getAlpha(), alpha));
        }
    }

    /** Adds the double-click activation to the card and every rendered descendant. */
    private static void installCardActivation(
            final Component component,
            final PanelView.Card card,
            final BiConsumer<String, Optional<UiActionEvent>> action) {
        if (component instanceof javax.swing.AbstractButton) {
            return;
        }
        component.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event)) {
                    action.accept(card.actionId(), Optional.of(UiActionEvent.text(card.id(), card.id())));
                }
            }
        });
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                installCardActivation(child, card, action);
            }
        }
    }

    private static java.awt.Color cardBorderColor() {
        final java.awt.Color themed = javax.swing.UIManager.getColor("Component.borderColor");
        return themed == null ? new java.awt.Color(0x555555) : themed;
    }

    /**
     * Renders a high-resolution image at its logical display size. The base variant keeps
     * the established panel dimensions; the original pixels remain available as a
     * multi-resolution variant so HiDPI painting uses the sharper source instead of
     * upscaling the small base raster.
     */
    private static JLabel scaledImageLabel(final PanelView.ScaledImage image) {
        final BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(image.pngBytes()));
        } catch (Exception failure) {
            throw new IllegalArgumentException("pngBytes must be a readable PNG", failure);
        }
        if (source == null) {
            throw new IllegalArgumentException("pngBytes must be a readable PNG");
        }
        return scaledImageLabel(source, image.altText(), image.maxWidth(), image.maxHeight());
    }

    private static JComponent hostImageLabel(
            final PanelView.HostImage image,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        final Optional<BufferedImage> resolved = hostImageResolver.apply(image.kind());
        if (resolved != null && resolved.isPresent()) {
            return scaledImageLabel(resolved.get(), image.altText(), image.maxWidth(), image.maxHeight());
        }
        final JLabel fallback = new ThemedLabel(
                "<html><div style='text-align:center'>" + htmlEscape(image.fallbackText()) + "</div></html>",
                LabelRole.MUTED);
        fallback.setName("panel-host-image-fallback");
        fallback.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        return fallback;
    }

    private static JLabel scaledImageLabel(
            final BufferedImage source, final String altText, final int maxWidth, final int maxHeight) {
        final double fit =
                Math.min(1d, Math.min(maxWidth / (double) source.getWidth(), maxHeight / (double) source.getHeight()));
        final int displayWidth = Math.max(1, (int) Math.round(source.getWidth() * fit));
        final int displayHeight = Math.max(1, (int) Math.round(source.getHeight() * fit));
        final BufferedImage base = displayWidth == source.getWidth() && displayHeight == source.getHeight()
                ? source
                : scaleImage(source, displayWidth, displayHeight);
        final ImageIcon icon = base == source
                ? new ImageIcon(source, altText)
                : new ImageIcon(new BaseMultiResolutionImage(base, source), altText);
        final JLabel label = new JLabel();
        label.setName("panel-image");
        label.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        label.setIcon(icon);
        label.setToolTipText(altText);
        label.setPreferredSize(new Dimension(displayWidth, displayHeight));
        return label;
    }

    private static BufferedImage scaleImage(final BufferedImage source, final int width, final int height) {
        final BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private static JPanel container(
            final java.util.List<PanelView> children,
            final int axis,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final boolean chartTitleSuppressed,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final Function<PanelView.HostImageKind, Optional<BufferedImage>> hostImageResolver) {
        final JPanel panel = axis == BoxLayout.X_AXIS ? new JPanel() : new ScrollableFillPanel();
        // Panel views are content, not surfaces: an opaque stack paints a background box behind
        // whatever it holds. The board's list rows showed a grey rectangle behind the file name
        // because the text column was an opaque stack on top of the themed board.
        panel.setOpaque(false);
        // A vertical stack must stretch children to the panel width (so HTML
        // labels wrap) and hand a trailing JScrollPane the remaining height;
        // BoxLayout does neither for the cross axis. ScrollableFillPanel also
        // tracks the viewport width when it is a JScrollPane's view.
        if (axis == BoxLayout.X_AXIS) {
            panel.setLayout(new BoxLayout(panel, axis));
        }
        for (int index = 0; index < children.size(); index++) {
            final JComponent child = renderNode(
                    children.get(index), action, chartTitleSuppressed, locale, iconResolver, hostImageResolver);
            if (axis == BoxLayout.X_AXIS) {
                child.setAlignmentY(Component.CENTER_ALIGNMENT);
            } else {
                child.setAlignmentX(Component.LEFT_ALIGNMENT);
                // Stretch to the panel width so JLabels with HTML wrap at the
                // available width instead of growing to their preferred width.
                child.setMaximumSize(new Dimension(Integer.MAX_VALUE, child.getMaximumSize().height));
            }
            panel.add(child);
            if (index + 1 < children.size()) {
                panel.add(axis == BoxLayout.X_AXIS ? Box.createHorizontalStrut(2) : Box.createVerticalStrut(2));
            }
        }
        return panel;
    }

    private static String htmlEscape(final String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JPanel labelled(final String label, final JComponent control) {
        final JPanel panel = new JPanel(new BorderLayout(8, 0));
        panel.setOpaque(false);
        final JLabel caption = new JLabel(label);
        caption.setLabelFor(control);
        panel.add(caption, BorderLayout.WEST);
        panel.add(control, BorderLayout.CENTER);
        panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        return panel;
    }

    /**
     * Live-search input wrapping a standard text field with an inline right-aligned clear button.
     */
    private static final class SearchInputPanel extends JPanel {
        private final JTextField field;
        private final JButton clearButton;
        private boolean syncing;

        private SearchInputPanel(
                final PanelView.SearchInput input, final BiConsumer<String, Optional<UiActionEvent>> action) {
            super(null);
            setOpaque(false);
            this.field = new JTextField(input.value());
            this.field.setName(input.id());
            final java.awt.Insets margin = this.field.getMargin();
            final int rightReserve = SEARCH_CLEAR_BUTTON_SIZE + SEARCH_CLEAR_RIGHT_GAP;
            this.field.setMargin(new java.awt.Insets(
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
            this.clearButton.setMargin(new java.awt.Insets(0, 0, 0, 0));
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
            this.field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                    dispatchLiveChange.run();
                }

                @Override
                public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                    dispatchLiveChange.run();
                }

                @Override
                public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                    dispatchLiveChange.run();
                }
            });
            // Keep the clear button ahead in Z-order so it paints over the text field's right edge.
            add(this.clearButton);
            add(this.field);
        }

        private void syncValue(final String value) {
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
            final java.awt.Insets borderInsets = field.getInsets();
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
        public void paintIcon(final Component component, final java.awt.Graphics graphics, final int x, final int y) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                java.awt.Color color = javax.swing.UIManager.getColor(MUTED_COLOR_KEY);
                if (color == null) {
                    color = component == null ? FALLBACK_MUTED_COLOR : component.getForeground();
                }
                g.setColor(color == null ? FALLBACK_MUTED_COLOR : color);
                g.setStroke(new java.awt.BasicStroke(
                        SEARCH_CLEAR_STROKE_WIDTH, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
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
