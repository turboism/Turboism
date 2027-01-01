package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.plugin.modeltemplateworkbench.domain.TemplateCatalogFilter;
import dev.turboism.plugin.modeltemplateworkbench.domain.TemplateCatalogFilter.ScopeFilter;
import dev.turboism.sdk.cubism.template.ModelTemplateService.Scope;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.text.MessageFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Left-hand catalog browser displaying local and official model templates with scope and keyword
 * filtering.
 */
public final class TemplateCatalogPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Consumer<TemplateEntry> selectionListener;
    private final transient JComboBox<ScopeFilterItem> scopeCombo = new JComboBox<>();
    private final transient JTextField searchField = new JTextField();
    private final transient DefaultListModel<TemplateEntry> listModel = new DefaultListModel<>();
    private final transient JList<TemplateEntry> templateList = new JList<>(listModel);
    private final transient JLabel countLabel = new JLabel();

    private transient List<TemplateEntry> allEntries = List.of();
    private transient boolean updatingList;

    /**
     * Creates the template catalog panel.
     *
     * @param text localization function
     * @param selectionListener callback invoked when the selected template changes (may receive {@code null})
     */
    public TemplateCatalogPanel(final Function<String, String> text, final Consumer<TemplateEntry> selectionListener) {
        super(new BorderLayout(0, 8));
        this.text = Objects.requireNonNull(text, "text");
        this.selectionListener = Objects.requireNonNull(selectionListener, "selectionListener");

        setOpaque(false);
        setPreferredSize(new Dimension(300, 480));
        setMinimumSize(new Dimension(240, 320));

        scopeCombo.addItem(new ScopeFilterItem(ScopeFilter.ALL, text.apply("catalog.scope.all")));
        scopeCombo.addItem(new ScopeFilterItem(ScopeFilter.LOCAL, text.apply("catalog.scope.local")));
        scopeCombo.addItem(new ScopeFilterItem(ScopeFilter.OFFICIAL, text.apply("catalog.scope.official")));
        scopeCombo.addActionListener(e -> applyFilterAndPreserveSelection());

        searchField.setToolTipText(text.apply("catalog.search.tooltip"));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                applyFilterAndPreserveSelection();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                applyFilterAndPreserveSelection();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                applyFilterAndPreserveSelection();
            }
        });

        templateList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        templateList.setCellRenderer(new TemplateCellRenderer(text));
        templateList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingList) {
                selectionListener.accept(templateList.getSelectedValue());
            }
        });

        buildLayout();
        updateCountLabel();
    }

    /**
     * Replaces the catalog entries and reapplies the active scope and keyword filters.
     *
     * @param entries full catalog entries
     */
    public void setEntries(final List<TemplateEntry> entries) {
        this.allEntries = entries == null ? List.of() : List.copyOf(entries);
        applyFilterAndPreserveSelection();
    }

    /**
     * Returns all unfiltered entries currently loaded in the catalog.
     *
     * @return immutable list of catalog entries
     */
    public List<TemplateEntry> allEntries() {
        return allEntries;
    }

    /**
     * Returns the currently selected template entry, if any.
     *
     * @return selected template entry
     */
    public Optional<TemplateEntry> selectedTemplate() {
        return Optional.ofNullable(templateList.getSelectedValue());
    }

    /**
     * Selects the template with the given identifier if it is visible under the current filter.
     *
     * @param templateId template identifier to select
     */
    public void selectTemplateById(final String templateId) {
        if (templateId == null) {
            templateList.clearSelection();
            return;
        }
        for (int i = 0; i < listModel.size(); i++) {
            if (templateId.equals(listModel.get(i).id())) {
                templateList.setSelectedIndex(i);
                templateList.ensureIndexIsVisible(i);
                return;
            }
        }
    }

    /**
     * Returns whether a template with the given identifier is currently visible under the active
     * filter.
     *
     * @param templateId template identifier to check
     * @return {@code true} if visible in the list
     */
    public boolean containsVisibleTemplate(final String templateId) {
        if (templateId == null) {
            return false;
        }
        for (int i = 0; i < listModel.size(); i++) {
            if (templateId.equals(listModel.get(i).id())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Restores selection to the given template identifier without triggering the selection
     * listener.
     *
     * @param templateId template identifier to restore
     */
    public void restoreSelectionSilently(final String templateId) {
        if (templateId == null) {
            return;
        }
        updatingList = true;
        try {
            for (int i = 0; i < listModel.size(); i++) {
                if (templateId.equals(listModel.get(i).id())) {
                    templateList.setSelectedIndex(i);
                    templateList.ensureIndexIsVisible(i);
                    return;
                }
            }
        } finally {
            updatingList = false;
        }
    }

    /**
     * Sets the active scope filter programmatically.
     *
     * @param filter desired scope filter
     */
    public void setScopeFilter(final ScopeFilter filter) {
        final ScopeFilter target = filter == null ? ScopeFilter.ALL : filter;
        for (int i = 0; i < scopeCombo.getItemCount(); i++) {
            if (scopeCombo.getItemAt(i).filter() == target) {
                scopeCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    /**
     * Sets the keyword search query programmatically.
     *
     * @param query search text
     */
    public void setSearchText(final String query) {
        searchField.setText(query == null ? "" : query);
    }

    /**
     * Returns the number of templates currently visible after filtering.
     *
     * @return visible template count
     */
    public int visibleCount() {
        return listModel.size();
    }

    private void buildLayout() {
        final JPanel top = new JPanel(new BorderLayout(0, 6));
        top.setOpaque(false);

        final JPanel scopeRow = new JPanel(new BorderLayout(6, 0));
        scopeRow.setOpaque(false);
        final JLabel scopeLabel = new JLabel(text.apply("catalog.scope.label"));
        scopeRow.add(scopeLabel, BorderLayout.WEST);
        scopeRow.add(scopeCombo, BorderLayout.CENTER);

        final JPanel searchRow = new JPanel(new BorderLayout(6, 0));
        searchRow.setOpaque(false);
        final JLabel searchLabel = new JLabel(text.apply("catalog.search.label"));
        searchRow.add(searchLabel, BorderLayout.WEST);
        searchRow.add(searchField, BorderLayout.CENTER);

        top.add(scopeRow, BorderLayout.NORTH);
        top.add(searchRow, BorderLayout.SOUTH);

        add(top, BorderLayout.NORTH);

        final JScrollPane scrollPane = new JScrollPane(templateList);
        scrollPane.setBorder(BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()));
        add(scrollPane, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        footer.setOpaque(false);
        countLabel.setForeground(TurboismThemeTokens.textMuted());
        footer.add(countLabel);
        add(footer, BorderLayout.SOUTH);
    }

    private void applyFilterAndPreserveSelection() {
        final TemplateEntry previous = templateList.getSelectedValue();
        final String previousId = previous == null ? null : previous.id();
        final ScopeFilterItem selectedScopeItem = (ScopeFilterItem) scopeCombo.getSelectedItem();
        final ScopeFilter scopeFilter = selectedScopeItem == null ? ScopeFilter.ALL : selectedScopeItem.filter();
        final List<TemplateEntry> filtered =
                TemplateCatalogFilter.filter(allEntries, scopeFilter, searchField.getText());

        updatingList = true;
        int restoredIndex = -1;
        try {
            listModel.clear();
            for (int i = 0; i < filtered.size(); i++) {
                final TemplateEntry entry = filtered.get(i);
                listModel.addElement(entry);
                if (previousId != null && previousId.equals(entry.id())) {
                    restoredIndex = i;
                }
            }
            if (restoredIndex >= 0) {
                templateList.setSelectedIndex(restoredIndex);
            } else if (!filtered.isEmpty()) {
                templateList.setSelectedIndex(0);
            } else {
                templateList.clearSelection();
            }
        } finally {
            updatingList = false;
        }
        updateCountLabel();
        final TemplateEntry current = templateList.getSelectedValue();
        if (!Objects.equals(previousId, current == null ? null : current.id())) {
            selectionListener.accept(current);
        }
    }

    private void updateCountLabel() {
        countLabel.setText(MessageFormat.format(text.apply("catalog.count"), listModel.size(), allEntries.size()));
    }

    private record ScopeFilterItem(ScopeFilter filter, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class TemplateCellRenderer extends DefaultListCellRenderer {

        private static final long serialVersionUID = 1L;
        private final transient Function<String, String> text;

        private TemplateCellRenderer(final Function<String, String> text) {
            this.text = text;
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final JLabel base =
                    (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (!(value instanceof TemplateEntry entry)) {
                return base;
            }
            final String scopeText = entry.scope() == Scope.LOCAL
                    ? text.apply("catalog.badge.local")
                    : text.apply("catalog.badge.official");
            final String author = entry.author().isBlank() ? text.apply("catalog.author.unknown") : entry.author();
            final String description =
                    entry.description().isBlank() ? text.apply("catalog.description.empty") : entry.description();
            final String meta =
                    MessageFormat.format(text.apply("catalog.item.meta"), scopeText, author, entry.attachmentCount());

            final JPanel cell = new JPanel(new BorderLayout(0, 2));
            cell.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
            cell.setBackground(base.getBackground());
            cell.setOpaque(true);

            final JLabel titleLabel = new JLabel(entry.name());
            titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD));
            titleLabel.setForeground(base.getForeground());

            final JLabel metaLabel = new JLabel(meta);
            metaLabel.setFont(metaLabel.getFont().deriveFont(metaLabel.getFont().getSize2D() - 1f));
            metaLabel.setForeground(isSelected ? base.getForeground() : TurboismThemeTokens.textMuted());

            final JLabel descLabel = new JLabel(description);
            descLabel.setFont(descLabel.getFont().deriveFont(descLabel.getFont().getSize2D() - 1f));
            descLabel.setForeground(isSelected ? base.getForeground() : TurboismThemeTokens.textMuted());

            cell.add(titleLabel, BorderLayout.NORTH);
            cell.add(metaLabel, BorderLayout.CENTER);
            cell.add(descLabel, BorderLayout.SOUTH);
            return cell;
        }
    }
}
