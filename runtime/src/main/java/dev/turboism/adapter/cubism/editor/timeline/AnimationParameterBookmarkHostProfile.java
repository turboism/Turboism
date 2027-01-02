package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable per-version host symbol profile for the Animator parameter bookmark slice, loaded
 * from {@code target-classes/animation-parameter-bookmark.json} through
 * {@link CubismVersionAdapter}.
 *
 * <p>The table declares the reviewed host classes the slice may touch plus every member name the
 * bridge calls. {@code IParameterBookmarkHolder#getLabelHandler()} is the one member whose owner
 * shifts between reviewed generations — it returns {@code adapters.k} up to {@code 5.1.03} and
 * {@code adapters.l} from {@code 5.2.00} — so each generation resolves the label handler class
 * from its own table row instead of from a Java constant. The three view-layer classes
 * ({@code CustomParameterBookmarkLabel}, {@code CustomParameterBookmarkGroupLabel},
 * {@code CustomParameterBookmarkLabelController}) are declared so the reviewed slice covers the
 * whole bookmark surface; the headless bridge refreshes through the native complete-pack update
 * those controllers are themselves driven by.</p>
 *
 * <p>Construction fails closed: an unadmitted generation, a malformed table, or a missing value
 * id stops binding before any host class loads.</p>
 */
final class AnimationParameterBookmarkHostProfile {

    static final String TABLE = "animation-parameter-bookmark";

    private static final CubismVersionAdapter<AnimationParameterBookmarkHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, AnimationParameterBookmarkHostProfile::new);

    private final String version;
    private final List<String> classes;
    private final Map<AnimationParameterBookmarkMember, String> symbols;

    private AnimationParameterBookmarkHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        this.version = facts.version();
        this.classes = facts.classes();
        final Map<AnimationParameterBookmarkMember, String> resolved =
                new EnumMap<>(AnimationParameterBookmarkMember.class);
        for (final AnimationParameterBookmarkMember member : AnimationParameterBookmarkMember.values()) {
            resolved.put(member, facts.value(member.key()));
        }
        this.symbols = Collections.unmodifiableMap(resolved);
    }

    /**
     * Resolves the reviewed host profile for one Cubism Editor version.
     *
     * @param cubismVersion exact reviewed Cubism Editor version string
     * @return the profile, or empty when the version is unreviewed or not admitted
     */
    static Optional<AnimationParameterBookmarkHostProfile> forVersion(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        return ADAPTER.forReviewedVersion(cubismVersion);
    }

    /**
     * Returns the reviewed Cubism Editor versions this profile supports.
     *
     * @return the admitted version list, oldest release first
     */
    static List<String> supportedVersions() {
        return ADAPTER.supportedVersions();
    }

    /**
     * Returns the exact reviewed Cubism Editor version this profile binds.
     *
     * @return the version text, such as {@code "5.3.05"}
     */
    String version() {
        return version;
    }

    /**
     * Returns the host classes this generation declares.
     *
     * @return the declared JVM internal names, in table order
     */
    List<String> classes() {
        return classes;
    }

    /**
     * Returns the internal name of the {@code IParameterBookmarkHolder} label handler class this
     * generation binds.
     *
     * @return the label handler internal name, {@code adapters/k} up to {@code 5.1.03} and
     *     {@code adapters/l} from {@code 5.2.00}
     */
    String labelHandlerClass() {
        return symbol(AnimationParameterBookmarkMember.LABEL_HANDLER_CLASS);
    }

    /**
     * Resolves one table-declared host member name.
     *
     * @param member the table id the bridge reads
     * @return the reviewed member name for this generation
     */
    String symbol(final AnimationParameterBookmarkMember member) {
        return symbols.get(Objects.requireNonNull(member, "member"));
    }
}
