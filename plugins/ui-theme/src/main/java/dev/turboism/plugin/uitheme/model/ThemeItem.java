package dev.turboism.plugin.uitheme.model;

import java.util.Objects;

/**
 * Immutable presentation row for one theme entry in the manager list and detail table.
 *
 * @param id the id
 * @param name the name
 * @param kind the kind
 * @param version the version
 * @param baseLabel the base label
 * @param description the description
 * @param author the author
 * @param url the url
 * @param active whether active is enabled
 */
public record ThemeItem(
        String id,
        String name,
        ThemeKind kind,
        String version,
        String baseLabel,
        String description,
        String author,
        String url,
        boolean active) {

    /**
     * Creates a new {@code ThemeItem} instance.
     *
     * @param id the id
     * @param name the name
     * @param kind the kind
     * @param version the version
     * @param baseLabel the base label
     * @param description the description
     * @param author the author
     * @param url the url
     * @param active whether active is enabled
     */
    public ThemeItem {
        id = Objects.requireNonNull(id, "id");
        name = Objects.requireNonNull(name, "name");
        kind = Objects.requireNonNull(kind, "kind");
        version = version == null || version.isBlank() ? "-" : version;
        baseLabel = baseLabel == null || baseLabel.isBlank() ? "-" : baseLabel;
        description = description == null || description.isBlank() ? "-" : description;
        author = author == null || author.isBlank() ? "-" : author;
        url = url == null ? "" : url.trim();
    }

    /**
     * Convenience constructor defaulting {@code active} to {@code false}.
     *
     * @param id the id
     * @param name the name
     * @param kind the kind
     * @param version the version
     * @param baseLabel the base label
     * @param description the description
     * @param author the author
     * @param url the url
     */
    public ThemeItem(
            final String id,
            final String name,
            final ThemeKind kind,
            final String version,
            final String baseLabel,
            final String description,
            final String author,
            final String url) {
        this(id, name, kind, version, baseLabel, description, author, url, false);
    }

    /**
     * Returns {@code true} if this theme can be exported as a package.
     *
     * @return {@code true} if can export
     */
    public boolean canExport() {
        return kind != ThemeKind.NATIVE;
    }

    /**
     * Returns {@code true} if this theme is a user custom theme that can be deleted.
     *
     * @return {@code true} if can delete
     */
    public boolean canDelete() {
        return kind == ThemeKind.CUSTOM;
    }
}
