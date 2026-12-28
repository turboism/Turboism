package dev.turboism.adapter.cubism.optimization.atlas.image;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One reviewed host target for the atlas tile-bbox scratch shrink: the class whose private
 * per-image alpha workaround is replaced.
 *
 * <p>Cubism carries the same workaround under different class names across versions — it is
 * {@code com/live2d/util/f/g} on 5.3.x and {@code com/live2d/util/e/g} on 5.2.03 — with an
 * instruction-identical private kernel calling the same byte-identical {@code jp.noids.*}
 * helpers. The shared shape gate in {@link AtlasTileBboxPatcher} admits both; the reviewed
 * class per generation comes from the {@code atlas-tile-bbox} target-class table. A class name
 * the table does not list fails closed.</p>
 *
 * @param internalName the internal name
 * @param className the class name
 * @param hostLabel the host label
 */
public record AtlasTileBboxTarget(String internalName, String className, String hostLabel) {

    private static final String TABLE = "atlas-tile-bbox";

    /** Every reviewed target, in reviewed-version order. */
    static final AtlasTileBboxTarget[] REVIEWED = reviewedTargets();

    AtlasTileBboxTarget(final String internalName, final String hostLabel) {
        this(internalName, internalName.replace('/', '.'), hostLabel);
    }

    /**
     * Creates a new {@code AtlasTileBboxTarget} instance.
     *
     * @param internalName the internal name
     * @param className the class name
     * @param hostLabel the host label
     */
    public AtlasTileBboxTarget {
        Objects.requireNonNull(internalName, "internalName");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(hostLabel, "hostLabel");
    }

    /** The reviewed target for an internal class name, or {@code null} when unsupported. */
    static AtlasTileBboxTarget reviewed(final String internalName) {
        for (final AtlasTileBboxTarget target : REVIEWED) {
            if (target.internalName().equals(internalName)) return target;
        }
        return null;
    }

    /**
     * Derives one target per reviewed class from the shared table.
     *
     * <p>The table states one class per reviewed version, so a version that renames the
     * workaround adds a row instead of a constant, and the diagnostic label is the reviewed span
     * that carries the class rather than a second hand-kept range.</p>
     */
    private static AtlasTileBboxTarget[] reviewedTargets() {
        final Map<String, List<String>> versionsByClass = new LinkedHashMap<>();
        TargetClassTable.load(TABLE).forEach((version, classes) -> {
            if (classes.size() != 1) {
                throw new IllegalStateException(
                        "target class table '" + TABLE + "' must name exactly one class for " + version);
            }
            versionsByClass
                    .computeIfAbsent(classes.get(0), name -> new ArrayList<>())
                    .add(version);
        });
        final List<AtlasTileBboxTarget> targets = new ArrayList<>(versionsByClass.size());
        versionsByClass.forEach(
                (internalName, versions) -> targets.add(new AtlasTileBboxTarget(internalName, spanOf(versions))));
        return targets.toArray(AtlasTileBboxTarget[]::new);
    }

    private static String spanOf(final List<String> versions) {
        final String first = versions.get(0);
        final String last = versions.get(versions.size() - 1);
        return first.equals(last) ? first : first + "-" + last;
    }
}
