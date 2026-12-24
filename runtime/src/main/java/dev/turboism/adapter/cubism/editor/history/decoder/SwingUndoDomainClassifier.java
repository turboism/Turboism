package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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

    public static final String UNKNOWN_DOMAIN = "SWING.UNKNOWN";
    public static final String COMPOUND_DOMAIN = "SWING.COMPOUND";
    public static final String BRIDGE_DOMAIN = "SWING.BRIDGE";

    private static final String PHYSICS_PREFIX = "cubism.editor-swing-history.physics.";
    private static final String TEMPLATE_PREFIX = "cubism.editor-swing-history.template.";
    private static final String SCENE_BLENDING_PREFIX = "cubism.editor-swing-history.scene-blending.";
    private static final String ATLAS_PREFIX = "cubism.editor-swing-history.atlas.";
    private static final String MOVIE_PREFIX = "cubism.editor-swing-history.movie-track.";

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

    private static String domainForAlias(final String alias) {
        if (alias.startsWith(EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX)) {
            final String rest = alias.substring(EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX.length());
            final int dot = rest.indexOf('.');
            if (dot > 0) {
                return "SWING." + normalizeSlug(rest.substring(0, dot));
            }
            return null;
        }
        if (alias.startsWith(PHYSICS_PREFIX)) {
            return "SWING.PHYSICS";
        }
        if (alias.startsWith(TEMPLATE_PREFIX)) {
            return "SWING.TEMPLATE";
        }
        if (alias.startsWith(SCENE_BLENDING_PREFIX)) {
            return "SWING.SCENE_BLENDING";
        }
        if (alias.startsWith(ATLAS_PREFIX)) {
            return "SWING.ATLAS_EDITOR";
        }
        if (alias.startsWith(MOVIE_PREFIX)) {
            return "SWING.MOVIE_TRACK";
        }
        if (EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS.equals(alias)) {
            return COMPOUND_DOMAIN;
        }
        if (EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS.equals(alias)) {
            return BRIDGE_DOMAIN;
        }
        return null;
    }

    private static String normalizeSlug(final String slug) {
        return slug.replace('-', '_').toUpperCase(Locale.ROOT);
    }
}
