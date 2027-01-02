package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * Classifies Swing {@code UndoableEdit} instances into normalized domain tokens using only the
 * verified {@code editor-swing-history} selector catalog.
 *
 * <p>No obfuscated host class name is hardcoded here: every {@code ownerInternalName -> domain}
 * mapping is derived dynamically from {@link VerifiedMemberResolver#verifiedSelectors()}.</p>
 */
public final class SwingUndoDomainClassifier {

    /** Fallback domain token for unrecognized Swing {@code UndoableEdit} classes. */
    public static final String UNKNOWN_DOMAIN = "SWING.UNKNOWN";
    /** Domain token for Swing compound edits. */
    public static final String COMPOUND_DOMAIN = "SWING.COMPOUND";
    /** Domain token for native-to-Swing bridge wrapper edits. */
    public static final String BRIDGE_DOMAIN = "SWING.BRIDGE";
    /** Domain token for nested Swing {@code UndoManager} edits. */
    public static final String MANAGER_DOMAIN = "SWING.MANAGER";

    private static final String FAMILY_PREFIX = EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX.substring(
            0, EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX.indexOf("domain."));

    private static final Map<VerifiedMemberResolver, Map<String, String>> CACHE = new WeakHashMap<>();

    private SwingUndoDomainClassifier() {}

    /**
     * Classifies one Swing {@code UndoableEdit} instance into a normalized {@code HistoryTarget}
     * type token (e.g. {@code SWING.PHYSICS}, {@code SWING.ATLAS_EDITOR}, {@code SWING.MOVIE_TRACK}).
     *
     * @param resolver verified {@code editor-swing-history} resolver
     * @param edit host {@code UndoableEdit} instance
     * @return normalized uppercase domain token
     */
    public static String classify(final VerifiedMemberResolver resolver, final Object edit) {
        Objects.requireNonNull(resolver, "resolver");
        if (edit == null) {
            return UNKNOWN_DOMAIN;
        }
        return classifyInternalName(resolver, edit.getClass().getName().replace('.', '/'));
    }

    /**
     * Classifies a JVM internal class name against the verified selector map.
     *
     * @param resolver verified {@code editor-swing-history} resolver
     * @param internalName JVM internal class name (slash-separated)
     * @return normalized uppercase domain token
     */
    public static String classifyInternalName(final VerifiedMemberResolver resolver, final String internalName) {
        Objects.requireNonNull(resolver, "resolver");
        if (internalName == null || internalName.isBlank()) {
            return UNKNOWN_DOMAIN;
        }
        final Map<String, String> index = domainIndex(resolver);
        return index.getOrDefault(internalName, UNKNOWN_DOMAIN);
    }

    /**
     * Returns the immutable {@code ownerInternalName -> domainToken} map derived from the verified
     * selectors of {@code resolver}.
     *
     * @param resolver verified {@code editor-swing-history} resolver
     * @return immutable map from JVM internal class name to normalized domain token
     */
    public static Map<String, String> domainIndex(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        synchronized (CACHE) {
            final Map<String, String> cached = CACHE.get(resolver);
            if (cached != null) {
                return cached;
            }
        }
        final Map<String, String> built = buildIndex(resolver);
        synchronized (CACHE) {
            CACHE.put(resolver, built);
        }
        return built;
    }

    private static Map<String, String> buildIndex(final VerifiedMemberResolver resolver) {
        final Map<String, String> map = new HashMap<>();
        for (final StaticSelector selector : resolver.verifiedSelectors()) {
            if (selector.kind() != StaticSelector.Kind.CLASS) {
                continue;
            }
            final String alias = selector.alias();
            final String domain = domainForAlias(alias);
            if (domain != null) {
                map.putIfAbsent(selector.ownerInternalName(), domain);
            }
        }
        return Map.copyOf(map);
    }

    static String domainForAlias(final String alias) {
        if (alias.startsWith(EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX)) {
            final String rest = alias.substring(EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX.length());
            final int dot = rest.indexOf('.');
            if (dot > 0) {
                return "SWING." + normalizeSlug(rest.substring(0, dot));
            }
            return null;
        }
        if (EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS.equals(alias)) {
            return COMPOUND_DOMAIN;
        }
        if (EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS.equals(alias)) {
            return BRIDGE_DOMAIN;
        }
        if (EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS.equals(alias)) {
            return MANAGER_DOMAIN;
        }
        if (alias.startsWith(FAMILY_PREFIX)) {
            final String rest = alias.substring(FAMILY_PREFIX.length());
            final int dot = rest.indexOf('.');
            if (dot > 0) {
                return switch (rest.substring(0, dot)) {
                    case "physics" -> "SWING.PHYSICS";
                    case "template" -> "SWING.TEMPLATE";
                    case "scene-blending" -> "SWING.SCENE_BLENDING";
                    case "atlas" -> "SWING.ATLAS_EDITOR";
                    case "movie-track" -> "SWING.MOVIE_TRACK";
                    default -> null;
                };
            }
        }
        return null;
    }

    private static String normalizeSlug(final String slug) {
        return slug.replace('-', '_').toUpperCase(Locale.ROOT);
    }
}
