package dev.turboism.plugin.mcp.support;

import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Owned official bytes to a bounded deterministic archive. No host/file access or dynamic paths. */
public final class McpMocPackage {
    /** Cross-package constant or field for max moc. */
    public static final int MAX_ARCHIVE = 128 * 1024 * 1024, MAX_MOC = 64 * 1024 * 1024;
    /** Cross-package constant or field for max pixels. */
    public static final long MAX_PIXELS = CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS;

    /** Cross-package type {@code Budgets}. */
    public record Budgets(int mocBytes, int archiveBytes, long pixels) {}

    /** Cross-package type {@code Archive}. */
    public record Archive(byte[] bytes, Map<String, Object> manifest, String sha256) {}

    /** Cross-package type {@code BundledAssets}. */
    public record BundledAssets(String physicsJson, Map<String, String> expressions, String poseJson) {
        /**
         * Creates a new {@code BundledAssets} instance.
         *
         * @param physicsJson the physics json
         * @param expressions the expressions
         * @param poseJson the pose json
         */
        public BundledAssets {
            expressions = expressions == null ? Map.of() : Map.copyOf(expressions);
        }

        static BundledAssets empty() {
            return new BundledAssets(null, Map.of(), null);
        }
    }

    private static final String PATH_MOC = "model.moc3";
    private static final String PATH_MODEL_JSON = "model.model3.json";
    private static final String PATH_DISPLAY_INFO = "model.cdi3.json";
    private static final String PATH_PHYSICS = "model.physics3.json";
    private static final String PATH_USER_DATA = "model.userdata3.json";
    private static final String PATH_TRACK_CURSOR = "model.ctc3.json";
    private static final String PATH_POSE = "model.pose3.json";
    private static final String PATH_EXPRESSIONS_PREFIX = "expressions/";
    private static final String PATH_EXPRESSION_SUFFIX = ".exp3.json";
    private static final String PATH_MANIFEST = "export-manifest.json";
    private static final String MIME_OCTET_STREAM = "application/octet-stream";
    private static final String MIME_PNG = "image/png";
    private static final String MIME_JSON = "application/json";
    private static final Set<String> REQUIRED_SETTINGS_KEYS = Set.of(
            "originX",
            "originY",
            "pixelsPerUnit",
            "includeInvisibleParts",
            "includeSketchParts",
            "includeInvisibleMeshes",
            "includeInvisibleAliases",
            "extendEdgeColors");
    private static final String KEY_TARGET_FORMAT = "targetFormat";
    private static final String KEY_INCLUDE_USER_DATA_JSON = "includeUserDataJson";
    private static final String KEY_INCLUDE_HIT_AREAS = "includeHitAreas";
    private static final String KEY_TEXTURE_SCALE = "textureScale";
    private static final String KEY_IGNORE_PHYSICS_FPS = "ignorePhysicsFps";
    private static final String KEY_INCLUDE_ART_MESH_NAMES_IN_DISPLAY_INFO = "includeArtMeshNamesInDisplayInfo";
    private static final String KEY_INCLUDE_TRACK_CURSOR_JSON = "includeTrackCursorJson";
    private static final String KEY_EXPORT_TYPE = "exportType";
    private static final Set<String> ALLOWED_SETTINGS_KEYS = Set.of(
            "originX",
            "originY",
            "pixelsPerUnit",
            "includeInvisibleParts",
            "includeSketchParts",
            "includeInvisibleMeshes",
            "includeInvisibleAliases",
            "extendEdgeColors",
            "includeArtMeshDisplayInfo",
            KEY_INCLUDE_ART_MESH_NAMES_IN_DISPLAY_INFO,
            KEY_INCLUDE_USER_DATA_JSON,
            KEY_INCLUDE_HIT_AREAS,
            KEY_INCLUDE_TRACK_CURSOR_JSON,
            KEY_IGNORE_PHYSICS_FPS,
            KEY_TEXTURE_SCALE,
            KEY_EXPORT_TYPE,
            KEY_TARGET_FORMAT);

    /**
     * Handles settings.
     *
     * @param raw the raw
     * @return the result
     */
    public static CubismMocExportSettings settings(Object raw) {
        return settings(raw, false, false, false);
    }

    /**
     * Handles settings.
     *
     * @param raw the raw
     * @param includePhysicsJson the include physics json
     * @param includeUserDataJson the include user data json
     * @param includeHitAreas the include hit areas
     * @return the result
     */
    public static CubismMocExportSettings settings(
            Object raw, boolean includePhysicsJson, boolean includeUserDataJson, boolean includeHitAreas) {
        if (!(raw instanceof Map<?, ?> row)
                || !row.keySet().containsAll(REQUIRED_SETTINGS_KEYS)
                || !ALLOWED_SETTINGS_KEYS.containsAll(row.keySet())) {
            throw new IllegalArgumentException();
        }
        boolean includeDisplayInfo =
                row.containsKey("includeArtMeshDisplayInfo") && bool(row.get("includeArtMeshDisplayInfo"));
        boolean includeArtMeshNamesInDisplayInfo = !row.containsKey(KEY_INCLUDE_ART_MESH_NAMES_IN_DISPLAY_INFO)
                || bool(row.get(KEY_INCLUDE_ART_MESH_NAMES_IN_DISPLAY_INFO));
        boolean effectiveUserData = includeUserDataJson
                || (row.containsKey(KEY_INCLUDE_USER_DATA_JSON) && bool(row.get(KEY_INCLUDE_USER_DATA_JSON)));
        boolean effectiveHitAreas =
                includeHitAreas || (row.containsKey(KEY_INCLUDE_HIT_AREAS) && bool(row.get(KEY_INCLUDE_HIT_AREAS)));
        boolean includeTrackCursorJson =
                row.containsKey(KEY_INCLUDE_TRACK_CURSOR_JSON) && bool(row.get(KEY_INCLUDE_TRACK_CURSOR_JSON));
        boolean ignorePhysicsFps = row.containsKey(KEY_IGNORE_PHYSICS_FPS) && bool(row.get(KEY_IGNORE_PHYSICS_FPS));
        int textureScale = parseTextureScale(row.get(KEY_TEXTURE_SCALE));
        Optional<CubismMocExportType> exportType = parseExportType(row.get(KEY_EXPORT_TYPE));
        Optional<CubismMocFormat> targetFormat = parseTargetFormat(row.get(KEY_TARGET_FORMAT));
        return new CubismMocExportSettings(
                number(row.get("originX")),
                number(row.get("originY")),
                number(row.get("pixelsPerUnit")),
                bool(row.get("includeInvisibleParts")),
                bool(row.get("includeSketchParts")),
                bool(row.get("includeInvisibleMeshes")),
                bool(row.get("includeInvisibleAliases")),
                bool(row.get("extendEdgeColors")),
                includeDisplayInfo,
                targetFormat,
                true,
                includePhysicsJson,
                false,
                effectiveUserData,
                effectiveHitAreas,
                textureScale,
                ignorePhysicsFps,
                includeArtMeshNamesInDisplayInfo,
                includeTrackCursorJson,
                exportType);
    }

    private static Optional<CubismMocFormat> parseTargetFormat(Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String name) || name.isBlank()) {
            throw new IllegalArgumentException();
        }
        return Optional.of(CubismMocFormat.valueOf(name.trim()));
    }

    private static Optional<CubismMocExportType> parseExportType(Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String name) || name.isBlank()) {
            throw new IllegalArgumentException();
        }
        return Optional.of(CubismMocExportType.valueOf(name.trim()));
    }

    private static int parseTextureScale(Object raw) {
        if (raw == null) {
            return CubismMocExportSettings.DEFAULT_TEXTURE_SCALE;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException();
        }
        double value = n.doubleValue();
        if (!Double.isFinite(value) || value != Math.rint(value)) {
            throw new IllegalArgumentException();
        }
        return n.intValue();
    }

    /**
     * Handles project.
     *
     * @param s the s
     * @return the result
     */
    public static Map<String, Object> project(CubismMocExportSettings s) {
        var result = new LinkedHashMap<String, Object>();
        result.put("originX", s.originX());
        result.put("originY", s.originY());
        result.put("pixelsPerUnit", s.pixelsPerUnit());
        result.put("includeInvisibleParts", s.includeInvisibleParts());
        result.put("includeSketchParts", s.includeSketchParts());
        result.put("includeInvisibleMeshes", s.includeInvisibleMeshes());
        result.put("includeInvisibleAliases", s.includeInvisibleAliases());
        result.put("extendEdgeColors", s.extendEdgeColors());
        result.put("includeArtMeshDisplayInfo", s.includeArtMeshDisplayInfo());
        result.put(KEY_INCLUDE_ART_MESH_NAMES_IN_DISPLAY_INFO, s.includeArtMeshNamesInDisplayInfo());
        result.put(KEY_INCLUDE_USER_DATA_JSON, s.includeUserDataJson());
        result.put(KEY_INCLUDE_HIT_AREAS, s.includeHitAreas());
        result.put(KEY_INCLUDE_TRACK_CURSOR_JSON, s.includeTrackCursorJson());
        result.put(KEY_IGNORE_PHYSICS_FPS, s.ignorePhysicsFps());
        result.put(KEY_TEXTURE_SCALE, s.textureScale());
        s.exportType().ifPresent(type -> result.put(KEY_EXPORT_TYPE, type.name()));
        s.targetFormat().ifPresent(format -> result.put(KEY_TARGET_FORMAT, format.name()));
        return Collections.unmodifiableMap(result);
    }

    /**
     * Handles build.
     *
     * @param export the export
     * @param budgets the budgets
     * @param state the state
     * @param sourceHash the source hash
     * @return the result
     * @throws IOException if packaging the archive fails
     */
    public static Archive build(CubismMocExport export, Budgets budgets, Map<String, Object> state, String sourceHash)
            throws IOException {
        return build(export, budgets, state, sourceHash, MocVersion.V5_3, null, Map.of(), null);
    }

    /**
     * Handles build.
     *
     * @param export the export
     * @param budgets the budgets
     * @param state the state
     * @param sourceHash the source hash
     * @param physicsJson the physics json
     * @return the result
     * @throws IOException if packaging the archive fails
     */
    public static Archive build(
            CubismMocExport export, Budgets budgets, Map<String, Object> state, String sourceHash, String physicsJson)
            throws IOException {
        return build(export, budgets, state, sourceHash, MocVersion.V5_3, physicsJson, Map.of(), null);
    }

    /**
     * Handles build.
     *
     * @param export the export
     * @param budgets the budgets
     * @param state the state
     * @param sourceHash the source hash
     * @param mocVersion the moc version
     * @param physicsJson the physics json
     * @return the result
     * @throws IOException if packaging the archive fails
     */
    public static Archive build(
            CubismMocExport export,
            Budgets budgets,
            Map<String, Object> state,
            String sourceHash,
            MocVersion mocVersion,
            String physicsJson)
            throws IOException {
        return build(export, budgets, state, sourceHash, mocVersion, physicsJson, Map.of(), null);
    }

    /**
     * Handles build.
     *
     * @param export the export
     * @param budgets the budgets
     * @param state the state
     * @param sourceHash the source hash
     * @param mocVersion the moc version
     * @param physicsJson the physics json
     * @param expressions the expressions
     * @param poseJson the pose json
     * @return the result
     * @throws IOException if packaging the archive fails
     */
    public static Archive build(
            CubismMocExport export,
            Budgets budgets,
            Map<String, Object> state,
            String sourceHash,
            MocVersion mocVersion,
            String physicsJson,
            Map<String, String> expressions,
            String poseJson)
            throws IOException {
        var effectiveAssets = new BundledAssets(physicsJson, expressions, poseJson);
        if (mocVersion == null || mocVersion == MocVersion.UNKNOWN) {
            throw new IllegalArgumentException("Valid Core-inspected MocVersion is required.");
        }
        byte[] moc = export.moc3();
        if (moc.length > budgets.mocBytes()
                || moc.length > MAX_MOC
                || export.textures().isEmpty()) throw new Budget();
        long pixels = 0;
        for (var texture : export.textures()) pixels += (long) texture.width() * texture.height();
        if (pixels > budgets.pixels() || pixels > MAX_PIXELS) throw new Budget();
        var out = new Bounded(budgets.archiveBytes());
        var entries = new ArrayList<Map<String, Object>>();
        var references = new ArrayList<String>();
        var fileRefs = new LinkedHashMap<String, Object>();
        var omitted = new ArrayList<>(
                List.of("physics", "motions", "expressions", "pose", "displayInfo", "eyeBlink/lipSyncGroups"));
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            entry(zip, PATH_MOC, moc);
            entries.add(metadata(PATH_MOC, MIME_OCTET_STREAM, moc, null, null, null));
            for (int i = 0; i < export.textures().size(); i++) {
                var texture = export.textures().get(i);
                String path = String.format(Locale.ROOT, "textures/texture_%02d.png", i);
                byte[] png = png(texture, budgets.archiveBytes());
                entry(zip, path, png);
                references.add(path);
                entries.add(metadata(path, MIME_PNG, png, i, texture.width(), texture.height()));
            }
            fileRefs.put("Moc", PATH_MOC);
            fileRefs.put("Textures", List.copyOf(references));
            if (export.displayInfoJson().isPresent()
                    && !export.displayInfoJson().get().isBlank()) {
                byte[] cdiBytes = export.displayInfoJson().get().getBytes(StandardCharsets.UTF_8);
                entry(zip, PATH_DISPLAY_INFO, cdiBytes);
                entries.add(metadata(PATH_DISPLAY_INFO, MIME_JSON, cdiBytes, null, null, null));
                fileRefs.put("DisplayInfo", PATH_DISPLAY_INFO);
                omitted.remove("displayInfo");
            }
            String effectivePhysicsJson = effectiveAssets.physicsJson() != null
                            && !effectiveAssets.physicsJson().isBlank()
                    ? effectiveAssets.physicsJson()
                    : export.physicsJson().orElse(null);
            if (effectivePhysicsJson != null && !effectivePhysicsJson.isBlank()) {
                byte[] physicsBytes = effectivePhysicsJson.getBytes(StandardCharsets.UTF_8);
                entry(zip, PATH_PHYSICS, physicsBytes);
                entries.add(metadata(PATH_PHYSICS, MIME_JSON, physicsBytes, null, null, null));
                fileRefs.put("Physics", PATH_PHYSICS);
                omitted.remove("physics");
            }
            if (export.userDataJson().isPresent()
                    && !export.userDataJson().get().isBlank()) {
                byte[] userDataBytes = export.userDataJson().get().getBytes(StandardCharsets.UTF_8);
                entry(zip, PATH_USER_DATA, userDataBytes);
                entries.add(metadata(PATH_USER_DATA, MIME_JSON, userDataBytes, null, null, null));
                fileRefs.put("UserData", PATH_USER_DATA);
            }
            if (export.trackCursorJson().isPresent()
                    && !export.trackCursorJson().get().isBlank()) {
                byte[] trackCursorBytes = export.trackCursorJson().get().getBytes(StandardCharsets.UTF_8);
                entry(zip, PATH_TRACK_CURSOR, trackCursorBytes);
                entries.add(metadata(PATH_TRACK_CURSOR, MIME_JSON, trackCursorBytes, null, null, null));
                fileRefs.put("TrackCursorInfo", PATH_TRACK_CURSOR);
            }
            if (effectiveAssets.poseJson() != null
                    && !effectiveAssets.poseJson().isBlank()) {
                byte[] poseBytes = effectiveAssets.poseJson().getBytes(StandardCharsets.UTF_8);
                entry(zip, PATH_POSE, poseBytes);
                entries.add(metadata(PATH_POSE, MIME_JSON, poseBytes, null, null, null));
                fileRefs.put("Pose", PATH_POSE);
                omitted.remove("pose");
            }
            if (!effectiveAssets.expressions().isEmpty()) {
                var sortedExpressions = new TreeMap<>(effectiveAssets.expressions());
                var expressionRefs = new ArrayList<Map<String, Object>>();
                for (var exp : sortedExpressions.entrySet()) {
                    String name = validateExpressionName(exp.getKey());
                    String expJson = exp.getValue();
                    if (expJson == null || expJson.isBlank()) {
                        throw new IllegalArgumentException("Expression JSON must not be blank");
                    }
                    String path = PATH_EXPRESSIONS_PREFIX + name + PATH_EXPRESSION_SUFFIX;
                    byte[] expBytes = expJson.getBytes(StandardCharsets.UTF_8);
                    entry(zip, path, expBytes);
                    entries.add(metadata(path, MIME_JSON, expBytes, null, null, null));
                    expressionRefs.add(Map.of("Name", name, "File", path));
                }
                if (!expressionRefs.isEmpty()) {
                    fileRefs.put("Expressions", List.copyOf(expressionRefs));
                    omitted.remove("expressions");
                }
            }
            var model = buildModelJson(export.modelJson(), fileRefs);
            byte[] modelBytes = json(model);
            entry(zip, PATH_MODEL_JSON, modelBytes);
            entries.add(metadata(PATH_MODEL_JSON, MIME_JSON, modelBytes, null, null, null));
            var manifest = Map.<String, Object>of(
                    "schemaVersion",
                    1,
                    "format",
                    "MOC_STATIC_PACKAGE",
                    "sourceState",
                    state,
                    "sourceHash",
                    sourceHash,
                    "settings",
                    project(export.settings()),
                    "artifacts",
                    List.copyOf(entries),
                    "mocValidation",
                    Map.of("version", mocVersion.name(), "consistency", "CONSISTENT"),
                    "fullCharacterDelivery",
                    false,
                    "omittedAssets",
                    List.copyOf(omitted));
            entry(zip, PATH_MANIFEST, json(manifest));
            zip.finish();
            byte[] bytes = out.toByteArray();
            return new Archive(bytes, manifest, hash(bytes));
        }
    }

    private static Map<String, Object> buildModelJson(Optional<String> nativeModelJson, Map<String, Object> fileRefs) {
        var normalizedRefs = Collections.unmodifiableMap(new LinkedHashMap<>(fileRefs));
        if (nativeModelJson.isEmpty()) {
            return Map.of("Version", 3, "FileReferences", normalizedRefs);
        }
        var parsed = Json.parseObject(nativeModelJson.get());
        var model = new LinkedHashMap<String, Object>();
        parsed.forEach(model::put);
        model.putIfAbsent("Version", 3);
        model.put("FileReferences", normalizedRefs);
        return Collections.unmodifiableMap(model);
    }

    private static byte[] png(CubismExportTexture texture, int limit) throws IOException {
        var image = new BufferedImage(texture.width(), texture.height(), BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, texture.width(), texture.height(), texture.argb(), 0, texture.width());
        var out = new Bounded(limit);
        var writers = ImageIO.getImageWritersByFormatName("png");
        if (!writers.hasNext()) throw new IOException("PNG encoder unavailable");
        var writer = writers.next();
        try (var stream = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.write(image);
            stream.flush();
        } finally {
            writer.dispose();
            image.flush();
        }
        return out.toByteArray();
    }

    private static void entry(ZipOutputStream zip, String path, byte[] bytes) throws IOException {
        var entry = new ZipEntry(path);
        entry.setTime(0);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static Map<String, Object> metadata(
            String path, String mime, byte[] bytes, Integer index, Integer width, Integer height) {
        var result = new LinkedHashMap<String, Object>();
        result.put("path", path);
        result.put("mimeType", mime);
        result.put("byteLength", bytes.length);
        result.put("sha256", hash(bytes));
        result.put("textureIndex", index);
        result.put("width", width);
        result.put("height", height);
        return Collections.unmodifiableMap(result);
    }

    private static byte[] json(Map<String, Object> value) {
        // McpDigests.canonical preserves Map<String, Object> shape for map inputs.
        @SuppressWarnings("unchecked")
        var sorted = (Map<String, Object>) McpDigests.canonical(value);
        return Json.stringify(sorted).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Handles hash.
     *
     * @param bytes the bytes
     * @return the result
     */
    public static String hash(byte[] bytes) {
        return McpDigests.sha256Hex(bytes);
    }

    /**
     * Handles validate expression name.
     *
     * @param raw the raw
     * @return the result
     */
    public static String validateExpressionName(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Expression name must not be null");
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()
                || trimmed.length() > 64
                || trimmed.contains("/")
                || trimmed.contains("\\")
                || trimmed.contains("..")
                || trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Expression name must be a safe non-blank stem");
        }
        return trimmed;
    }

    private static float number(Object value) {
        if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || !Float.isFinite(n.floatValue()))
            throw new IllegalArgumentException();
        return n.floatValue();
    }

    private static boolean bool(Object value) {
        if (!(value instanceof Boolean b)) throw new IllegalArgumentException();
        return b;
    }

    private static final class Bounded extends OutputStream {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final int limit;

        Bounded(int limit) {
            if (limit < 1 || limit > MAX_ARCHIVE) throw new IllegalArgumentException();
            this.limit = limit;
        }

        @Override
        public void write(int value) throws IOException {
            if (bytes.size() >= limit) throw new Budget();
            bytes.write(value);
        }

        @Override
        public void write(byte[] value, int off, int length) throws IOException {
            Objects.checkFromIndexSize(off, length, value.length);
            if ((long) bytes.size() + length > limit) throw new Budget();
            bytes.write(value, off, length);
        }

        byte[] toByteArray() {
            return bytes.toByteArray();
        }
    }

    /** Cross-package type {@code Budget}. */
    public static final class Budget extends IOException {}
}
