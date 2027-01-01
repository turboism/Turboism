package dev.turboism.plugin.mcp.domain.mesh.deformer;

import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.WarpDeformer.BezierGrid;
import java.util.*;

/** Keeps conversion grids, Bezier handles and rotation forms independent of common source properties. */
public final class McpDeformerInspector {
    /** Constant or field for part. */
    public static final String PART = "partId";
    /** Constant or field for parent. */
    public static final String PARENT = "parentDeformerId";
    /** Constant or field for angle. */
    public static final String ANGLE = "angle";
    /** Constant or field for base. */
    public static final String BASE = "baseAngle";
    /** Constant or field for scale. */
    public static final String SCALE = "scale";
    /** Constant or field for columns. */
    public static final String COLUMNS = "columns";
    /** Constant or field for rows. */
    public static final String ROWS = "rows";
    /** Constant or field for bezier columns. */
    public static final String BEZIER_COLUMNS = "bezierColumns";
    /** Constant or field for bezier rows. */
    public static final String BEZIER_ROWS = "bezierRows";
    /** Constant or field for level. */
    public static final String LEVEL = "bezierEditLevel";
    /** Constant or field for mode. */
    public static final String MODE = "bezierEditType";
    /** Constant or field for confirm. */
    public static final String CONFIRM = "confirmGlobalSetting";

    private static final String MODE_ERROR = "Send only bezierEditType for one Warp with confirmGlobalSetting true";
    private static final int SINGLE = 1;
    private static final int MODE_LIMIT = 32;
    /** Constant or field for divisions. */
    public static final Map<String, Object> DIVISIONS =
            Map.of("type", "integer", "minimum", BezierGrid.MIN, "maximum", BezierGrid.MAX);
    /** Constant or field for scale schema. */
    public static final Map<String, Object> SCALE_SCHEMA = Map.of("type", "number", "exclusiveMinimum", 0);
    /** Constant or field for level schema. */
    public static final Map<String, Object> LEVEL_SCHEMA =
            Map.of("type", "integer", "enum", List.of(BezierGrid.PRIMARY, BezierGrid.SECONDARY));

    private static final String LEVELS = "bezierLevels";
    private static final String WARP = "warp_deformer";
    private static final String ROOT = "[Root]";
    private static final String INVALID = "Invalid deformer property: ";
    private static final String NO_LEVEL = "The Warp lacks the requested Bezier edit level";
    private static final String NEED_DIMENSION = "Specify bezierColumns or bezierRows with bezierEditLevel";
    private static final int APPEND = -1;
    private static final int ID_LIMIT = 4096;
    private static final Set<String> ROTATION_FIELDS = Set.of(ANGLE, BASE, SCALE);
    private static final Set<String> WARP_FIELDS = Set.of(COLUMNS, ROWS, BEZIER_COLUMNS, BEZIER_ROWS, LEVEL);

    private McpDeformerInspector() {}

    /**
     * Handles change global mode.
     *
     * @param model model
     * @param id id
     * @param patch patch
     * @param count count
     * @param confirm confirm
     */
    public static void changeGlobalMode(
            CubismModel model, String id, Map<String, Object> patch, int count, Object confirm) {
        if (!Boolean.TRUE.equals(confirm)
                || count != SINGLE
                || patch.size() != SINGLE
                || !(model.deformers().find(new DeformerId(id)) instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException(MODE_ERROR);
        }
        var mode = WarpDeformer.BezierEditType.valueOf(McpDomainSupport.text(patch.get(MODE), MODE_LIMIT));
        warp.setGlobalBezierEditType(mode);
    }

    /**
     * Handles read.
     *
     * @param d d
     * @param out out
     */
    public static void read(Deformer d, Map<String, Object> out) {
        observe(() -> d.parentPartId().ifPresent(id -> out.put(PART, id.value())));
        observe(() ->
                out.put(PARENT, d.parentDeformerId().map(DeformerId::value).orElse(ROOT)));
        if (d instanceof RotationDeformer rotation) {
            observe(() -> out.put(BASE, rotation.baseAngle()));
            observe(() -> {
                var form = rotation.form();
                out.put(ANGLE, form.angle());
                out.put(SCALE, form.scale());
            });
        } else if (d instanceof WarpDeformer warp) {
            observe(() -> out.put(MODE, warp.globalBezierEditType().name()));
            observe(() -> {
                var grid = warp.grid();
                out.put(COLUMNS, grid.columns());
                out.put(ROWS, grid.rows());
            });
            var levels = new ArrayList<Map<String, Integer>>();
            for (int level : List.of(BezierGrid.PRIMARY, BezierGrid.SECONDARY)) {
                observe(() -> warp.bezierGrid(level).ifPresent(grid -> {
                    var fields = Map.of(LEVEL, level, BEZIER_COLUMNS, grid.columns(), BEZIER_ROWS, grid.rows());
                    levels.add(fields);
                    if (level == BezierGrid.PRIMARY) out.putAll(fields);
                }));
            }
            if (!levels.isEmpty()) out.put(LEVELS, List.copyOf(levels));
        }
    }

    private static void observe(Runnable read) {
        try {
            read.run();
        } catch (RuntimeException unavailable) {
            // Older hosts can omit individual Inspector fields without losing common appearance data.
        }
    }

    /**
     * Handles handles.
     *
     * @param key key
     * @return result of handles
     */
    public static boolean handles(String key) {
        return PART.equals(key) || PARENT.equals(key) || ROTATION_FIELDS.contains(key) || WARP_FIELDS.contains(key);
    }

    /**
     * Handles apply.
     *
     * @param model model
     * @param d d
     * @param id id
     * @param patch patch
     */
    public static void apply(CubismModel model, Deformer d, String id, Map<String, Object> patch) {
        for (String key : patch.keySet()) {
            if (ROTATION_FIELDS.contains(key) && !(d instanceof RotationDeformer)
                    || WARP_FIELDS.contains(key) && !(d instanceof WarpDeformer)) {
                throw new IllegalArgumentException(INVALID + key);
            }
        }
        if (patch.containsKey(PART)) {
            var part = new PartId(McpDomainSupport.text(patch.get(PART), ID_LIMIT));
            if (!d.parentPartId().equals(Optional.of(part)))
                d.setParent(model.parts().find(part), APPEND);
        }
        if (patch.containsKey(PARENT)) {
            String parent = McpDomainSupport.text(patch.get(PARENT), ID_LIMIT);
            Optional<DeformerId> target = ROOT.equals(parent) ? Optional.empty() : Optional.of(new DeformerId(parent));
            if (!d.parentDeformerId().equals(target)) d.setTargetDeformer(target);
        }
        if (d instanceof RotationDeformer rotation) {
            if (patch.containsKey(BASE)) rotation.setBaseAngle(number(patch, BASE));
            if (patch.containsKey(ANGLE) || patch.containsKey(SCALE)) {
                var old = rotation.form();
                rotation.replaceForm(new RotationDeformerForm(
                        patch.containsKey(ANGLE) ? number(patch, ANGLE) : old.angle(),
                        old.originX(),
                        old.originY(),
                        patch.containsKey(SCALE) ? number(patch, SCALE) : old.scale(),
                        old.reflectedX(),
                        old.reflectedY()));
            }
        } else if (d instanceof WarpDeformer warp) {
            if (patch.containsKey(ROWS) || patch.containsKey(COLUMNS)) {
                var grid = warp.grid();
                McpKeyformWriteDomain.executeSubdivideWarp(
                        model,
                        WARP,
                        id,
                        Map.of(
                                ROWS,
                                patch.getOrDefault(ROWS, grid.rows()),
                                COLUMNS,
                                patch.getOrDefault(COLUMNS, grid.columns())));
            }
            if (patch.containsKey(BEZIER_COLUMNS) || patch.containsKey(BEZIER_ROWS)) {
                int level = integer(patch, LEVEL, BezierGrid.PRIMARY);
                var old = warp.bezierGrid(level).orElseThrow(() -> new IllegalArgumentException(NO_LEVEL));
                warp.replaceBezierGrid(new BezierGrid(
                        level, integer(patch, BEZIER_COLUMNS, old.columns()), integer(patch, BEZIER_ROWS, old.rows())));
            } else if (patch.containsKey(LEVEL)) {
                throw new IllegalArgumentException(NEED_DIMENSION);
            }
        }
    }

    private static int integer(Map<String, Object> patch, String key, int fallback) {
        Object value = patch.getOrDefault(key, fallback);
        if (value instanceof Number n && n.doubleValue() == n.intValue()) return n.intValue();
        throw new IllegalArgumentException(INVALID + key);
    }

    private static float number(Map<String, Object> patch, String key) {
        if (patch.get(key) instanceof Number n && Float.isFinite(n.floatValue())) return n.floatValue();
        throw new IllegalArgumentException(INVALID + key);
    }
}
