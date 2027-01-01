package dev.turboism.plugin.modeltemplateworkbench.domain;

import dev.turboism.sdk.cubism.template.ModelTemplateService.Scope;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure filtering logic for the model template catalog by storage scope and search keyword.
 */
public final class TemplateCatalogFilter {

    /** Scope filter options for browsing the model template catalog. */
    public enum ScopeFilter {
        /** Include both local and official templates. */
        ALL,
        /** Include only user-managed local templates. */
        LOCAL,
        /** Include only read-only official templates. */
        OFFICIAL;

        /**
         * Tests whether the given template scope matches this filter.
         *
         * @param scope template storage scope
         * @return {@code true} if the scope matches this filter
         */
        public boolean matches(final Scope scope) {
            if (scope == null) {
                return false;
            }
            return switch (this) {
                case ALL -> true;
                case LOCAL -> scope == Scope.LOCAL;
                case OFFICIAL -> scope == Scope.OFFICIAL;
            };
        }
    }

    private TemplateCatalogFilter() {}

    /**
     * Filters template entries by scope and case-insensitive keyword matching across name, id,
     * author, and description.
     *
     * @param entries full template list
     * @param scopeFilter scope filter to apply
     * @param keyword optional search text; blank or {@code null} matches all entries
     * @return immutable filtered list preserving input order
     */
    public static List<TemplateEntry> filter(
            final List<TemplateEntry> entries, final ScopeFilter scopeFilter, final String keyword) {
        Objects.requireNonNull(entries, "entries");
        final ScopeFilter effectiveScope = scopeFilter == null ? ScopeFilter.ALL : scopeFilter;
        final String normalizedKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return entries.stream()
                .filter(Objects::nonNull)
                .filter(entry -> effectiveScope.matches(entry.scope()))
                .filter(entry -> matchesKeyword(entry, normalizedKeyword))
                .toList();
    }

    private static boolean matchesKeyword(final TemplateEntry entry, final String normalizedKeyword) {
        if (normalizedKeyword.isEmpty()) {
            return true;
        }
        return containsIgnoreCase(entry.name(), normalizedKeyword)
                || containsIgnoreCase(entry.id(), normalizedKeyword)
                || containsIgnoreCase(entry.author(), normalizedKeyword)
                || containsIgnoreCase(entry.description(), normalizedKeyword);
    }

    private static boolean containsIgnoreCase(final String value, final String normalizedKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedKeyword);
    }
}
