package dev.turboism.config.optimization;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One declared native optimization, written down once instead of per consumer.
 *
 * <p>Every view the product derives from this declaration - the launcher field allowlist, the
 * {@code -D} override names, the settings row and its i18n keys, the diagnostics protocol that
 * proves installation, the hooks a kill switch can address - reads the fields here rather than
 * restating them. {@link OptimizationCatalog} refuses at first touch when two rows share an
 * identity.</p>
 *
 * <p>An entry that no settings page renders is {@link Access#DIAGNOSTIC_ONLY}: it has no config
 * key, no row and no i18n key, so {@link #key()}, {@link #contributionId()}, {@link #labelKey()}
 * and {@link #tooltipKey()} are empty and {@link #placement()} is absent.</p>
 *
 * <p>{@link #relations()} carries the cross-entry knowledge that used to live in contributor
 * {@code if} blocks, so one launch decision and one refusal code serve every hook that would
 * otherwise restate it.</p>
 *
 * @param key the key
 * @param contributionId the contribution id
 * @param access the access
 * @param overrideProperties the override properties
 * @param protocols the protocols
 * @param hookIds the hook ids
 * @param placement the placement
 * @param labelKey the label key
 * @param tooltipKey the tooltip key
 * @param relations the relations
 * @param referenceLink the reference link
 */
public record Optimization(
        /** {@code config.json} key; empty for a diagnostic-only probe. */
        String key,
        /** Settings row id, which is also the contribution id a tooltip lookup starts from. */
        String contributionId,
        /** Where the preference is persisted, or {@link Access#DIAGNOSTIC_ONLY}. */
        Access access,
        /** {@code -D} properties that force this entry, most authoritative first. */
        List<String> overrideProperties,
        /** Protocols whose install outcome proves this entry, in aggregation order. */
        List<String> protocols,
        /** Ids a kill switch or startup policy can address for the hooks that serve this entry. */
        Set<String> hookIds,
        /** The settings row to render, absent only for a diagnostic-only probe. */
        Optional<Placement> placement,
        /** Label key; explicit because the Atlas and mesh groups do not derive it. */
        String labelKey,
        /** Tooltip key; empty when the row has none. */
        String tooltipKey,
        /** Cross-entry dependencies, evaluated in declaration order. */
        List<Relation> relations,
        /** Optional external HTTPS reference shown beside the settings row. */
        Optional<ReferenceLink> referenceLink) {

    /**
     * Constructs an optimization declaration without an external reference link.
     *
     * @param key the key
     * @param contributionId the contribution id
     * @param access the access
     * @param overrideProperties the override properties
     * @param protocols the protocols
     * @param hookIds the hook ids
     * @param placement the placement
     * @param labelKey the label key
     * @param tooltipKey the tooltip key
     * @param relations the relations
     */
    public Optimization(
            final String key,
            final String contributionId,
            final Access access,
            final List<String> overrideProperties,
            final List<String> protocols,
            final Set<String> hookIds,
            final Optional<Placement> placement,
            final String labelKey,
            final String tooltipKey,
            final List<Relation> relations) {
        this(
                key,
                contributionId,
                access,
                overrideProperties,
                protocols,
                hookIds,
                placement,
                labelKey,
                tooltipKey,
                relations,
                Optional.empty());
    }

    /**
     * Creates a new {@code Optimization} instance.
     *
     * @param key the key
     * @param contributionId the contribution id
     * @param access the access
     * @param overrideProperties the override properties
     * @param protocols the protocols
     * @param hookIds the hook ids
     * @param placement the placement
     * @param labelKey the label key
     * @param tooltipKey the tooltip key
     * @param relations the relations
     * @param referenceLink the reference link
     */
    public Optimization {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(contributionId, "contributionId");
        Objects.requireNonNull(access, "access");
        overrideProperties = List.copyOf(Objects.requireNonNull(overrideProperties, "overrideProperties"));
        protocols = List.copyOf(Objects.requireNonNull(protocols, "protocols"));
        hookIds = Set.copyOf(Objects.requireNonNull(hookIds, "hookIds"));
        placement = Objects.requireNonNull(placement, "placement");
        Objects.requireNonNull(labelKey, "labelKey");
        Objects.requireNonNull(tooltipKey, "tooltipKey");
        relations = List.copyOf(Objects.requireNonNull(relations, "relations"));
        referenceLink = Objects.requireNonNull(referenceLink, "referenceLink");
        for (final Relation relation : relations) {
            if (!key.isEmpty() && relation.target().key().equals(key)) {
                throw new IllegalArgumentException("Native optimization " + key + " relates to itself");
            }
            if (access == Access.DIAGNOSTIC_ONLY && relation.kind() != Relation.Kind.DERIVED_FROM) {
                throw new IllegalArgumentException(
                        "Diagnostic-only probe " + protocols + " cannot " + relation.kind() + " another entry");
            }
        }
    }

    /** How the preference is persisted, which decides where a config writer puts it. */
    public enum Access {
        /** Nested in the {@code launcher} object, the same place the managed launcher reads it. */
        PERSISTED_LAUNCHER,
        /** A root-level boolean next to {@code safeMode}. */
        PERSISTED_ROOT,
        /** No persisted preference at all: the row only reports what its hook measured. */
        DIAGNOSTIC_ONLY
    }

    /**
     * One declared dependency between two entries, so the refusal it causes is a value instead of
     * a contributor's {@code if}.
     *
     * <p>{@code reasonCode} reproduces the user-visible refusal a contributor reported before the
     * relation was declared, byte-for-byte: {@code REQUIRES} refuses with
     * {@code <target key>-disabled}, {@code CONFLICTS} with {@code <target key>-enabled}, and
     * {@code DERIVED_FROM} never refuses because it only supplies the default of an entry that
     * persists no preference of its own. The canonical constructor refuses a code that disagrees
     * with its kind and target, so the literal cannot drift from the relation it explains.</p>
     *
     * @param kind how the target constrains this entry
     * @param target the declared entry the constraint reads
     * @param reasonCode the refusal code {@code REQUIRES} and {@code CONFLICTS} report, empty for
     *     {@code DERIVED_FROM}
     */
    public record Relation(Kind kind, Optimization target, String reasonCode) {

        /**
         * Creates a new {@code Relation} instance.
         *
         * @param kind the kind
         * @param target the target
         * @param reasonCode the reason code
         */
        public Relation {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(reasonCode, "reasonCode");
            if (target.key().isEmpty()) {
                throw new IllegalArgumentException(
                        "A relation cannot target the diagnostic-only probe " + target.protocols());
            }
            final String expected = expectedReasonCode(kind, target);
            if (!expected.equals(reasonCode)) {
                throw new IllegalArgumentException(kind + " " + target.key() + " must be reported as '" + expected
                        + "', not '" + reasonCode + "'");
            }
        }

        /** How the target constrains this entry. */
        public enum Kind {
            /** Installs only when the target is admitted as well. */
            REQUIRES,
            /** Refuses when the target is admitted as well. */
            CONFLICTS,
            /** Persists no preference of its own: defaults to on when any target is admitted. */
            DERIVED_FROM
        }

        /**
         * @return the refusal code this relation's kind and target imply
         *
         * @param kind the kind
         * @param target the target
         */
        public static String expectedReasonCode(final Kind kind, final Optimization target) {
            return switch (kind) {
                case REQUIRES -> target.key() + "-disabled";
                case CONFLICTS -> target.key() + "-enabled";
                case DERIVED_FROM -> "";
            };
        }
    }

    /**
     * The settings row a persisted entry renders as: section id plus render index.
     *
     * @param section the section
     * @param index the index
     */
    public record Placement(String section, int index) {
        /**
         * Creates a new {@code Placement} instance.
         *
         * @param section the section
         * @param index the index
         */
        public Placement {
            Objects.requireNonNull(section, "section");
        }
    }

    /**
     * Represents an external HTTPS reference link displayed beside a settings row.
     *
     * @param labelKey the label key
     * @param uri the uri
     */
    public record ReferenceLink(String labelKey, URI uri) {
        private static final String HTTPS_SCHEME = "https";

        /**
         * Creates a new {@code ReferenceLink} instance.
         *
         * @param labelKey the label key
         * @param uri the uri
         */
        public ReferenceLink {
            Objects.requireNonNull(labelKey, "labelKey");
            if (labelKey.isBlank()) {
                throw new IllegalArgumentException("referenceLink labelKey must not be blank");
            }
            Objects.requireNonNull(uri, "uri");
            final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!HTTPS_SCHEME.equals(scheme)
                    || uri.getHost() == null
                    || uri.getHost().isBlank()) {
                throw new IllegalArgumentException("referenceLink uri must use an absolute HTTPS URI");
            }
        }
    }

    /**
     * The property a user sets to force this entry, ignoring the persisted preference.
     *
     * @return the property
     */
    public String property() {
        return overrideProperties.isEmpty() ? "" : overrideProperties.get(0);
    }

    /**
     * {@code true} when this entry renders a settings row, i.e. it is persisted.
     *
     * @return {@code true} if persisted succeeds
     */
    public boolean persisted() {
        return access != Access.DIAGNOSTIC_ONLY;
    }
}
