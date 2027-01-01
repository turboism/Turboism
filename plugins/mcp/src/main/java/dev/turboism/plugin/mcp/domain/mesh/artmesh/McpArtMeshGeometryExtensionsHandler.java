package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain.*;
import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryParsers.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.AutoMeshPreset;
import dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** ArtMesh extension, smoothing, lock, and auto-mesh preset handlers for {@link McpArtMeshGeometryDomain}. */
public final class McpArtMeshGeometryExtensionsHandler {

    private static final Set<String> GET_EXTENSIONS_ARGS = Set.of("artMeshId");
    private static final Set<String> SET_SMOOTHING_ARGS = Set.of("artMeshId", "enabled", "divisions", "useEdgeRefine");
    private static final Set<String> SET_MESH_LOCK_ARGS = Set.of("artMeshId", "meshLocked");
    private static final Set<String> SET_STORED_AUTO_MESH_OPTIONS_ARGS = Set.of(
            "artMeshId",
            "preset",
            "outerDensity",
            "innerDensity",
            "margin",
            "innerMargin",
            "minMargin",
            "densityScale",
            "minBoundsPt",
            "thresholdAlpha");
    private static final Set<String> APPLY_AUTO_MESH_PRESET_ARGS = Set.of("artMeshId", "presetName");

    private final McpArtMeshGeometryDomain domain;

    McpArtMeshGeometryExtensionsHandler(final McpArtMeshGeometryDomain domain) {
        this.domain = domain;
    }

    Map<String, Object> getExtensions(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!GET_EXTENSIONS_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final Drawable drawable = domain.context().model().drawables().find(new ArtMeshId(artMeshId));
            final ArtMeshSmoothingSettings smoothing = drawable.smoothing();
            final boolean meshLocked = drawable.meshLocked();
            final boolean objectLocked = drawable.locked();
            final NativeAutoMeshOptions storedOptions = drawable.storedAutoMeshOptions();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("smoothing", smoothingToMap(smoothing));
            out.put("meshLocked", meshLocked);
            out.put("objectLocked", objectLocked);
            out.put("storedAutoMeshOptions", McpArtMeshGeometryEditHandler.optionsToMap(storedOptions));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    Map<String, Object> setSmoothing(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!SET_SMOOTHING_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            if (!(args.get("enabled") instanceof Boolean enabled)) {
                throw new IllegalArgumentException("enabled must be a boolean");
            }
            final Drawable drawable = domain.context().model().drawables().find(new ArtMeshId(artMeshId));
            final ArtMeshSmoothingSettings current = drawable.smoothing();
            final int divisions = parseOptionalInt(
                    args.get("divisions"), current.divisions(), 1, ArtMeshSmoothingSettings.MAX_DIVISIONS, "divisions");
            final boolean useEdgeRefine =
                    parseOptionalBoolean(args.get("useEdgeRefine"), current.useEdgeRefine(), "useEdgeRefine");
            final ArtMeshSmoothingSettings updated = new ArtMeshSmoothingSettings(enabled, divisions, useEdgeRefine);
            drawable.setSmoothing(updated);
            final ArtMeshSmoothingSettings after = drawable.smoothing();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("smoothing", smoothingToMap(after));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    Map<String, Object> setMeshLock(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!SET_MESH_LOCK_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            if (!(args.get("meshLocked") instanceof Boolean meshLocked)) {
                throw new IllegalArgumentException("meshLocked must be a boolean");
            }
            final Drawable drawable = domain.context().model().drawables().find(new ArtMeshId(artMeshId));
            drawable.setMeshLocked(meshLocked);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("meshLocked", drawable.meshLocked());
            out.put("objectLocked", drawable.locked());
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    Map<String, Object> setStoredAutoMeshOptions(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!SET_STORED_AUTO_MESH_OPTIONS_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final Drawable drawable = domain.context().model().drawables().find(new ArtMeshId(artMeshId));
            final NativeAutoMeshOptions base = args.get("preset") != null
                    ? NativeAutoMeshOptions.forPreset(McpDomainSupport.text(args.get("preset"), MAX_PRESET_LENGTH))
                    : drawable.storedAutoMeshOptions();
            final int outerDensity =
                    parseOptionalInt(args.get("outerDensity"), base.outerDensity(), 1, 10000, "outerDensity");
            final int innerDensity =
                    parseOptionalInt(args.get("innerDensity"), base.innerDensity(), 0, 10000, "innerDensity");
            final int margin = parseOptionalInt(args.get("margin"), base.margin(), 0, 10000, "margin");
            final int innerMargin =
                    parseOptionalInt(args.get("innerMargin"), base.innerMargin(), 0, 10000, "innerMargin");
            final int minMargin = parseOptionalInt(args.get("minMargin"), base.minMargin(), 0, 10000, "minMargin");
            final float densityScale = (float)
                    parseOptionalDouble(args.get("densityScale"), base.densityScale(), 0.0001, 1000.0, "densityScale");
            final int minBoundsPt =
                    parseOptionalInt(args.get("minBoundsPt"), base.minBoundsPt(), 0, 10000, "minBoundsPt");
            final int thresholdAlpha =
                    parseOptionalInt(args.get("thresholdAlpha"), base.thresholdAlpha(), 0, 255, "thresholdAlpha");
            final NativeAutoMeshOptions updated = new NativeAutoMeshOptions(
                    outerDensity,
                    innerDensity,
                    margin,
                    innerMargin,
                    minMargin,
                    densityScale,
                    minBoundsPt,
                    thresholdAlpha);
            drawable.setStoredAutoMeshOptions(updated);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("options", McpArtMeshGeometryEditHandler.optionsToMap(drawable.storedAutoMeshOptions()));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    Map<String, Object> listAutoMeshPresets(final Map<String, Object> args) {
        try {
            if (!args.isEmpty()) {
                throw new IllegalArgumentException(
                        "Unexpected argument: " + args.keySet().iterator().next());
            }
            final AutoMeshPresetCatalog catalog = domain.context().model().autoMeshPresets();
            final List<AutoMeshPreset> defaults = catalog.defaultPresets();
            final List<AutoMeshPreset> users = catalog.userPresets();
            final var defaultRows = new ArrayList<Map<String, Object>>(defaults.size());
            for (AutoMeshPreset preset : defaults) {
                defaultRows.add(presetToMap(preset));
            }
            final var userRows = new ArrayList<Map<String, Object>>(users.size());
            for (AutoMeshPreset preset : users) {
                userRows.add(presetToMap(preset));
            }
            final var allRows = new ArrayList<Map<String, Object>>(defaultRows.size() + userRows.size());
            allRows.addAll(defaultRows);
            allRows.addAll(userRows);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("defaultPresets", Collections.unmodifiableList(defaultRows));
            out.put("userPresets", Collections.unmodifiableList(userRows));
            out.put("presets", Collections.unmodifiableList(allRows));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    Map<String, Object> applyAutoMeshPreset(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!APPLY_AUTO_MESH_PRESET_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final String presetName = McpDomainSupport.text(args.get("presetName"), MAX_ID_LENGTH);
            final CubismModel model = domain.context().model();
            final Drawable drawable = model.drawables().find(new ArtMeshId(artMeshId));
            model.autoMeshPresets().applyTo(drawable, presetName);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("presetName", presetName);
            out.put("options", McpArtMeshGeometryEditHandler.optionsToMap(drawable.storedAutoMeshOptions()));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private static Map<String, Object> smoothingToMap(final ArtMeshSmoothingSettings smoothing) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("enabled", smoothing.enabled());
        map.put("divisions", smoothing.divisions());
        map.put("useEdgeRefine", smoothing.useEdgeRefine());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> presetToMap(final AutoMeshPreset preset) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("name", preset.name());
        map.put("builtIn", preset.builtIn());
        map.put("options", McpArtMeshGeometryEditHandler.optionsToMap(preset.options()));
        return Collections.unmodifiableMap(map);
    }
}
