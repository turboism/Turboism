package dev.turboism.adapter.cubism.weaving;

import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads reviewed target-class tables from the adapter's resource directory.
 *
 * <p>Each table names, per reviewed Cubism Editor version, the host classes a hook
 * rewrites or reads. The whole-artifact identity in {@code ReviewedHostArtifacts} plus the
 * per-hook method-shape gates admit the bytes; this table only scopes which classes a hook
 * may touch, so a hook never inspects a class outside its reviewed contract.</p>
 *
 * <p>The parser and cache live in {@link ReviewedResourceTable}, which sits in
 * {@code mapping.verification} below every consumer layer. This class stays as the adapter
 * facing name because hooks in the adapter and its siblings already read their facts
 * through it, and the resource directory is an adapter-owned layout detail.</p>
 *
 * <p>Compact and legacy flat shapes resolve to the same immutable
 * {@code Map<version, List<className>>}, and an optional {@code values} block supplies the
 * named per-version strings such as an obfuscated owner or a rewritten member name. A hook
 * family therefore reads its per-version obfuscation from the table instead of restating
 * version ranges in Java. Malformed input fails closed with an
 * {@link IllegalStateException}.</p>
 *
 * <p>Every hook loads its table during static initialization, so the parsed result is
 * cached per table name: one resource read and one parse per table for the whole JVM
 * lifetime.</p>
 */
public final class TargetClassTable {

    private TargetClassTable() {}

    /**
     * Loads a target-class table from a classpath JSON resource.
     *
     * @param name the resource base name without path prefix or extension, e.g. {@code "mesh-mirror"}
     * @return an immutable {@code Map<version, List<className>>} in reviewed-version order
     * @throws IllegalStateException if the resource is missing or malformed
     */
    public static Map<String, List<String>> load(final String name) {
        return ReviewedResourceTable.load(name);
    }

    /**
     * Loads a table and returns the named values one version declares.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @return the declared value ids in file order, empty when the table declares none
     * @throws IllegalStateException if the resource is missing, malformed, or lacks the version
     */
    public static Map<String, String> values(final String name, final String version) {
        return ReviewedResourceTable.values(name, version);
    }

    /**
     * Loads a table and returns one named value for one version.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @param id the value id the table declares
     * @return the declared value
     * @throws IllegalStateException if the table or the version does not declare {@code id}
     */
    public static String value(final String name, final String version, final String id) {
        return ReviewedResourceTable.value(name, version, id);
    }

    /**
     * Loads a table and returns one named boolean for one version.
     *
     * <p>A flag states exactly {@code "true"} or {@code "false"}, so a mistyped flag refuses the
     * hook that reads it instead of silently reading as false.</p>
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @param id the flag id the table declares
     * @return the declared flag
     * @throws IllegalStateException if the table, the version, or the flag value is not declared
     */
    public static boolean flag(final String name, final String version, final String id) {
        return ReviewedResourceTable.flag(name, version, id);
    }

    /**
     * Loads a table and returns one named value for the oldest reviewed version.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param id the value id the table declares
     * @return the value the baseline row declares
     * @throws IllegalStateException if the table or the baseline row does not declare {@code id}
     */
    public static String baselineValue(final String name, final String id) {
        return ReviewedResourceTable.baselineValue(name, id);
    }

    /**
     * Loads a table and returns the single distinct non-null value declared for {@code id} across
     * all reviewed versions.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param id the value id the table declares
     * @return the unique non-null value declared across reviewed versions
     * @throws IllegalStateException if no reviewed version declares {@code id} or multiple distinct values exist
     */
    public static String uniqueValue(final String name, final String id) {
        return ReviewedResourceTable.uniqueValue(name, id);
    }

    /**
     * Loads a table and returns the target classes one version declares.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @return the declared internal names, in file order
     * @throws IllegalStateException if the resource is missing, malformed, or lacks the version
     */
    public static List<String> classes(final String name, final String version) {
        return ReviewedResourceTable.classes(name, version);
    }

    /**
     * Loads a shared host symbol for one reviewed Cubism Editor version.
     *
     * @param version the Cubism Editor version key
     * @param id the value id the {@code host-symbols} table declares
     * @return the declared host symbol for {@code version}
     * @throws IllegalStateException if the table, version, or {@code id} is not declared
     */
    public static String hostSymbol(final String version, final String id) {
        return ReviewedResourceTable.hostSymbol(version, id);
    }

    /**
     * Returns the immutable set of reviewed Cubism versions supported by a table.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @return an immutable set of supported Cubism version strings in reviewed order
     * @throws IllegalStateException if the resource is missing, malformed, or declares an
     *     unreviewed {@code supportedSince} version
     */
    public static Set<String> supportedVersions(final String name) {
        return ReviewedResourceTable.supportedVersions(name);
    }

    /**
     * Returns the immutable set of reviewed Cubism versions from a table-declared
     * {@code supportedSince} value key onward.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param sinceValueId the value id whose baseline value names the first supported version
     * @return an immutable set of supported Cubism version strings in reviewed order
     * @throws IllegalStateException if the table, value id, or declared version is invalid
     */
    public static Set<String> supportedVersions(final String name, final String sinceValueId) {
        return ReviewedResourceTable.supportedVersions(name, sinceValueId);
    }
}
