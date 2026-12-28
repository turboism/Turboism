package dev.turboism.shell.market;

import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.RowFilter;

/** Filter dropdown population, category localization, and table row filtering for Plugin Market. */
public final class MarketFilterSupport {

    private static final String CATEGORY_KEY_PREFIX = "plugin.category.";

    private MarketFilterSupport() {}

    public enum StatusMode {
        ALL,
        INSTALLED,
        UPDATE_AVAILABLE,
        NOT_INSTALLED
    }

    public record CategoryOption(String slug, String label) {
        public static CategoryOption all(final String allLabel) {
            return new CategoryOption(null, allLabel);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record FilterCriteria(
            StatusMode statusMode,
            String searchLower,
            CategoryOption selectedCategory,
            String selectedTag,
            String selectedAuthor,
            int runtimeIndex,
            String allText) {}

    public static String localizeCategory(final PluginLocalization i18n, final String slug) {
        if (slug == null || slug.isBlank()) {
            return "-";
        }
        final String key = CATEGORY_KEY_PREFIX + slug;
        if (i18n.contains(key)) {
            final String localized = i18n.text(key);
            if (!key.equals(localized)) {
                return localized;
            }
        }
        return slug;
    }

    public static void populateFilterDropdowns(
            final PluginLocalization i18n,
            final PluginCatalog catalog,
            final JComboBox<CategoryOption> categoryCombo,
            final JComboBox<String> tagCombo,
            final JComboBox<String> authorCombo) {
        final Set<String> categories = new HashSet<>();
        final Set<String> tags = new HashSet<>();
        final Set<String> authors = new HashSet<>();

        for (CatalogPlugin p : catalog.plugins()) {
            authors.add(p.author());
            for (CatalogRelease r : p.releases()) {
                categories.add(r.category());
                tags.addAll(r.tags());
            }
        }

        final String allText = i18n.text("market.state.all");
        updateCategoryCombo(i18n, categoryCombo, categories, allText);
        updateCombo(tagCombo, tags, allText);
        updateCombo(authorCombo, authors, allText);
    }

    private static void updateCategoryCombo(
            final PluginLocalization i18n,
            final JComboBox<CategoryOption> categoryCombo,
            final Set<String> categorySlugs,
            final String allText) {
        final CategoryOption selected = (CategoryOption) categoryCombo.getSelectedItem();
        final String selectedSlug = selected != null ? selected.slug() : null;
        final List<CategoryOption> options = new ArrayList<>();
        for (final String slug : categorySlugs) {
            options.add(new CategoryOption(slug, localizeCategory(i18n, slug)));
        }
        options.sort(Comparator.comparing(CategoryOption::label, String.CASE_INSENSITIVE_ORDER));
        options.add(0, CategoryOption.all(allText));
        categoryCombo.setModel(new DefaultComboBoxModel<>(options.toArray(CategoryOption[]::new)));
        if (selectedSlug != null) {
            for (final CategoryOption option : options) {
                if (selectedSlug.equals(option.slug())) {
                    categoryCombo.setSelectedItem(option);
                    return;
                }
            }
        }
        categoryCombo.setSelectedIndex(0);
    }

    private static void updateCombo(final JComboBox<String> combo, final Set<String> items, final String allText) {
        final String selected = (String) combo.getSelectedItem();
        final List<String> sorted = new ArrayList<>(items);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        sorted.add(0, allText);
        combo.setModel(new DefaultComboBoxModel<>(sorted.toArray(String[]::new)));
        if (selected != null && sorted.contains(selected)) {
            combo.setSelectedItem(selected);
        } else {
            combo.setSelectedIndex(0);
        }
    }

    public static <M> RowFilter<M, Integer> createRowFilter(
            final IntFunction<CatalogPlugin> pluginLookup,
            final IntFunction<PluginMarketStatus> statusLookup,
            final Locale currentLocale,
            final FilterCriteria criteria) {
        return new RowFilter<>() {
            @Override
            public boolean include(final Entry<? extends M, ? extends Integer> entry) {
                final CatalogPlugin plugin = pluginLookup.apply(entry.getIdentifier());
                final PluginMarketStatus status = statusLookup.apply(entry.getIdentifier());

                final boolean isInstalled = status.installedVersion().isPresent()
                        || status.type() == StatusType.INSTALLED
                        || status.type() == StatusType.UPDATE_AVAILABLE
                        || status.type() == StatusType.LOAD_FAILED;

                if (criteria.statusMode() == StatusMode.INSTALLED && !isInstalled) {
                    return false;
                }
                if (criteria.statusMode() == StatusMode.UPDATE_AVAILABLE
                        && status.type() != StatusType.UPDATE_AVAILABLE) {
                    return false;
                }
                if (criteria.statusMode() == StatusMode.NOT_INSTALLED && isInstalled) {
                    return false;
                }
                if (criteria.runtimeIndex() > 0) {
                    final boolean isPython = status.targetRelease()
                            .map(CatalogRelease::isPython)
                            .orElseGet(() -> plugin.releases()
                                    .get(plugin.releases().size() - 1)
                                    .isPython());
                    if (criteria.runtimeIndex() == 1 && isPython) {
                        return false;
                    }
                    if (criteria.runtimeIndex() == 2 && !isPython) {
                        return false;
                    }
                }
                if (criteria.selectedAuthor() != null
                        && !criteria.allText().equals(criteria.selectedAuthor())
                        && !plugin.author().equals(criteria.selectedAuthor())) {
                    return false;
                }
                if (criteria.selectedCategory() != null
                        && criteria.selectedCategory().slug() != null) {
                    final String slug = criteria.selectedCategory().slug();
                    final boolean catMatches = plugin.releases().stream()
                            .anyMatch(r -> r.category().equals(slug));
                    if (!catMatches) return false;
                }
                if (criteria.selectedTag() != null && !criteria.allText().equals(criteria.selectedTag())) {
                    final String tag = criteria.selectedTag();
                    final boolean tagMatches =
                            plugin.releases().stream().anyMatch(r -> r.tags().contains(tag));
                    if (!tagMatches) return false;
                }
                if (!criteria.searchLower().isEmpty()) {
                    final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
                    final String haystack = (plugin.id() + " " + plugin.slug() + " " + loc.name() + " "
                                    + loc.summary() + " " + plugin.author() + " "
                                    + String.join(" ", plugin.releases().get(0).tags()))
                            .toLowerCase(currentLocale);
                    if (!haystack.contains(criteria.searchLower())) {
                        return false;
                    }
                }
                return true;
            }
        };
    }
}
