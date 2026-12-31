package dev.turboism.plugin.mcp.support;

import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityLoss;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityReport;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelitySummary;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.zip.*;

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

    private static final int MAX_ENCODE_WORKERS = 8;
    private static final int ENCODE_QUEUE_CAPACITY = 256;
    private static final int ENCODE_WORKER_COUNT =
            Math.max(1, Math.min(MAX_ENCODE_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final AtomicInteger ENCODE_THREAD_SEQUENCE = new AtomicInteger(1);
    private static final ExecutorService SHARED_ENCODE_LANE = new ThreadPoolExecutor(
            ENCODE_WORKER_COUNT,
            ENCODE_WORKER_COUNT,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(ENCODE_QUEUE_CAPACITY),
            runnable -> {
                Thread thread =
                        new Thread(runnable, "turboism-mcp-moc-png-" + ENCODE_THREAD_SEQUENCE.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            });

    @FunctionalInterface
    interface TexturePngEncoder {
        byte[] encode(CubismExportTexture texture, int archiveByteLimit, boolean allowParallelStrips)
                throws IOException;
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
    /** Archive entry path for the persisted cross-version fidelity report. */
    public static final String PATH_FIDELITY_REPORT = "export-fidelity-report.json";

    private static final String PATH_MANIFEST = "export-manifest.json";
    /** Archive entry path for the main-resolution NIZIMA bundle. */
    public static final String PATH_NIZIMA_EXPORT_ZIP = "export.zip";
    /** Archive entry path for the preview-resolution NIZIMA bundle. */
    public static final String PATH_NIZIMA_PREVIEW_ZIP = "preview.zip";
    /** Archive entry path for the original {@code .cmo3} NIZIMA bundle. */
    public static final String PATH_NIZIMA_ORIGINAL_ZIP = "original.zip";

    private static final String MIME_OCTET_STREAM = "application/octet-stream";
    private static final String MIME_PNG = "image/png";
    private static final String MIME_JSON = "application/json";
    private static final String MIME_ZIP = "application/zip";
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
    private static final String KEY_NIZIMA_MODEL_NAME = "nizimaModelName";
    private static final String KEY_NIZIMA_PREVIEW_TEXTURE_SCALE = "nizimaPreviewTextureScale";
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
            KEY_NIZIMA_MODEL_NAME,
            KEY_NIZIMA_PREVIEW_TEXTURE_SCALE,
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
        String nizimaModelName = parseNizimaModelName(row.get(KEY_NIZIMA_MODEL_NAME));
        int nizimaPreviewTextureScale = parsePreviewTextureScale(row.get(KEY_NIZIMA_PREVIEW_TEXTURE_SCALE));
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
                exportType,
                nizimaModelName,
                nizimaPreviewTextureScale);
    }

    private static String parseNizimaModelName(Object raw) {
        if (raw == null) {
            return CubismMocExportSettings.DEFAULT_NIZIMA_MODEL_NAME;
        }
        if (!(raw instanceof String name) || name.isBlank() || name.length() > 128) {
            throw new IllegalArgumentException();
        }
        return name.trim();
    }

    private static int parsePreviewTextureScale(Object raw) {
        if (raw == null) {
            return CubismMocExportSettings.DEFAULT_NIZIMA_PREVIEW_TEXTURE_SCALE;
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
        if (s.exportType().orElse(null) == CubismMocExportType.NIZIMA
                || !CubismMocExportSettings.DEFAULT_NIZIMA_MODEL_NAME.equals(s.nizimaModelName())
                || s.nizimaPreviewTextureScale() != CubismMocExportSettings.DEFAULT_NIZIMA_PREVIEW_TEXTURE_SCALE) {
            result.put(KEY_NIZIMA_MODEL_NAME, s.nizimaModelName());
            result.put(KEY_NIZIMA_PREVIEW_TEXTURE_SCALE, s.nizimaPreviewTextureScale());
        }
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
        return build(export, budgets, state, sourceHash, mocVersion, physicsJson, expressions, poseJson, null);
    }

    /**
     * Builds a deterministic bounded MOC3 static package archive including
     * {@code export-fidelity-report.json} and {@code export-manifest.json}.
     *
     * @param export the native MOC3 export payload
     * @param budgets byte and pixel budgets
     * @param state bound source document/model state
     * @param sourceHash deterministic source metadata digest
     * @param mocVersion Core-inspected MOC3 version
     * @param physicsJson optional physics JSON content
     * @param expressions optional expression name-to-JSON map
     * @param poseJson optional pose JSON content
     * @param fidelityReport optional cross-version fidelity report (defaults to lossless when null)
     * @return packaged archive bytes, manifest, and SHA-256 digest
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
            String poseJson,
            RuntimeExportFidelityReport fidelityReport)
            throws IOException {
        var effectiveAssets = new BundledAssets(physicsJson, expressions, poseJson);
        if (mocVersion == null || mocVersion == MocVersion.UNKNOWN) {
            throw new IllegalArgumentException("Valid Core-inspected MocVersion is required.");
        }
        RuntimeExportFidelityReport effectiveFidelity = fidelityReport != null
                ? fidelityReport
                : RuntimeExportFidelityReport.lossless(mocFormatFromVersion(mocVersion));
        if (export.settings().exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA) {
            return buildNizima(export, budgets, state, sourceHash, mocVersion, effectiveAssets, effectiveFidelity);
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
            List<CubismExportTexture> textures = export.textures();
            byte[][] encodedTextures = encodeTextures(textures, budgets.archiveBytes());
            for (int i = 0; i < textures.size(); i++) {
                var texture = textures.get(i);
                String path = String.format(Locale.ROOT, "textures/texture_%02d.png", i);
                byte[] png = encodedTextures[i];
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
            byte[] fidelityBytes = json(buildFidelityReportJson(effectiveFidelity));
            entry(zip, PATH_FIDELITY_REPORT, fidelityBytes);
            entries.add(metadata(PATH_FIDELITY_REPORT, MIME_JSON, fidelityBytes, null, null, null));
            var manifestMap = new LinkedHashMap<String, Object>();
            manifestMap.put("schemaVersion", 1);
            manifestMap.put("format", "MOC_STATIC_PACKAGE");
            manifestMap.put("sourceState", state);
            manifestMap.put("sourceHash", sourceHash);
            manifestMap.put("settings", project(export.settings()));
            manifestMap.put("artifacts", List.copyOf(entries));
            manifestMap.put("mocValidation", Map.of("version", mocVersion.name(), "consistency", "CONSISTENT"));
            manifestMap.put("fidelitySummary", buildManifestFidelitySummary(effectiveFidelity.summary()));
            manifestMap.put("fullCharacterDelivery", false);
            manifestMap.put("omittedAssets", List.copyOf(omitted));
            var manifest = Collections.unmodifiableMap(manifestMap);
            entry(zip, PATH_MANIFEST, json(manifest));
            zip.finish();
            byte[] bytes = out.toByteArray();
            return new Archive(bytes, manifest, hash(bytes));
        }
    }

    private static Archive buildNizima(
            CubismMocExport export,
            Budgets budgets,
            Map<String, Object> state,
            String sourceHash,
            MocVersion mocVersion,
            BundledAssets effectiveAssets,
            RuntimeExportFidelityReport effectiveFidelity)
            throws IOException {
        CubismNizimaExportBundle bundle = export.nizimaBundle()
                .orElseThrow(() -> new IllegalArgumentException("NIZIMA export requires a present nizimaBundle."));
        byte[] moc = export.moc3();
        if (moc.length > budgets.mocBytes()
                || moc.length > MAX_MOC
                || export.textures().isEmpty()
                || bundle.previewTextures().isEmpty()) {
            throw new Budget();
        }
        long pixels = 0;
        for (var texture : export.textures()) {
            pixels += (long) texture.width() * texture.height();
        }
        for (var texture : bundle.previewTextures()) {
            pixels += (long) texture.width() * texture.height();
        }
        if (pixels > budgets.pixels() || pixels > MAX_PIXELS) {
            throw new Budget();
        }
        String modelName = sanitizeNizimaModelName(bundle.modelName());
        String sourceFileName = validateNizimaSourceFileName(bundle.sourceFileName());
        byte[][] mainEncodedTextures = encodeTextures(export.textures(), budgets.archiveBytes());
        byte[][] previewEncodedTextures = encodeTextures(bundle.previewTextures(), budgets.archiveBytes());

        var omitted = new ArrayList<>(
                List.of("physics", "motions", "expressions", "pose", "displayInfo", "eyeBlink/lipSyncGroups"));
        if (export.displayInfoJson().isPresent()
                && !export.displayInfoJson().get().isBlank()) {
            omitted.remove("displayInfo");
        }
        String effectivePhysicsJson = effectiveAssets.physicsJson() != null
                        && !effectiveAssets.physicsJson().isBlank()
                ? effectiveAssets.physicsJson()
                : export.physicsJson().orElse(null);
        if (effectivePhysicsJson != null && !effectivePhysicsJson.isBlank()) {
            omitted.remove("physics");
        }
        if (effectiveAssets.poseJson() != null && !effectiveAssets.poseJson().isBlank()) {
            omitted.remove("pose");
        }
        if (!effectiveAssets.expressions().isEmpty()) {
            omitted.remove("expressions");
        }

        byte[] exportZipBytes = buildNizimaInnerBundleZip(
                modelName,
                moc,
                mainEncodedTextures,
                export,
                export.modelJson(),
                effectivePhysicsJson,
                effectiveAssets,
                budgets.archiveBytes());
        byte[] previewZipBytes = buildNizimaInnerBundleZip(
                modelName,
                moc,
                previewEncodedTextures,
                export,
                bundle.previewModelJson(),
                effectivePhysicsJson,
                effectiveAssets,
                budgets.archiveBytes());
        byte[] originalZipBytes =
                buildNizimaOriginalZip(sourceFileName, bundle.sourceCmo3Bytes(), budgets.archiveBytes());

        var out = new Bounded(budgets.archiveBytes());
        var entries = new ArrayList<Map<String, Object>>();
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            entry(zip, PATH_NIZIMA_EXPORT_ZIP, exportZipBytes);
            entries.add(metadata(PATH_NIZIMA_EXPORT_ZIP, MIME_ZIP, exportZipBytes, null, null, null));
            entry(zip, PATH_NIZIMA_PREVIEW_ZIP, previewZipBytes);
            entries.add(metadata(PATH_NIZIMA_PREVIEW_ZIP, MIME_ZIP, previewZipBytes, null, null, null));
            entry(zip, PATH_NIZIMA_ORIGINAL_ZIP, originalZipBytes);
            entries.add(metadata(PATH_NIZIMA_ORIGINAL_ZIP, MIME_ZIP, originalZipBytes, null, null, null));
            byte[] fidelityBytes = json(buildFidelityReportJson(effectiveFidelity));
            entry(zip, PATH_FIDELITY_REPORT, fidelityBytes);
            entries.add(metadata(PATH_FIDELITY_REPORT, MIME_JSON, fidelityBytes, null, null, null));
            var manifestMap = new LinkedHashMap<String, Object>();
            manifestMap.put("schemaVersion", 1);
            manifestMap.put("format", "MOC_NIZIMA_PACKAGE");
            manifestMap.put("sourceState", state);
            manifestMap.put("sourceHash", sourceHash);
            manifestMap.put("settings", project(export.settings()));
            manifestMap.put("artifacts", List.copyOf(entries));
            manifestMap.put("mocValidation", Map.of("version", mocVersion.name(), "consistency", "CONSISTENT"));
            manifestMap.put("fidelitySummary", buildManifestFidelitySummary(effectiveFidelity.summary()));
            manifestMap.put("fullCharacterDelivery", false);
            manifestMap.put("omittedAssets", List.copyOf(omitted));
            var manifest = Collections.unmodifiableMap(manifestMap);
            entry(zip, PATH_MANIFEST, json(manifest));
            zip.finish();
            byte[] bytes = out.toByteArray();
            return new Archive(bytes, manifest, hash(bytes));
        }
    }

    private static byte[] buildNizimaInnerBundleZip(
            String modelName,
            byte[] moc,
            byte[][] encodedTextures,
            CubismMocExport export,
            Optional<String> nativeModelJson,
            String effectivePhysicsJson,
            BundledAssets effectiveAssets,
            int archiveByteLimit)
            throws IOException {
        String mocPath = modelName + ".moc3";
        String modelJsonPath = modelName + ".model3.json";
        String displayInfoPath = modelName + ".cdi3.json";
        String physicsPath = modelName + ".physics3.json";
        String userDataPath = modelName + ".userdata3.json";
        String trackCursorPath = modelName + ".ctc3.json";
        String posePath = modelName + ".pose3.json";
        var out = new Bounded(archiveByteLimit);
        var references = new ArrayList<String>(encodedTextures.length);
        var fileRefs = new LinkedHashMap<String, Object>();
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            entry(zip, mocPath, moc);
            for (int i = 0; i < encodedTextures.length; i++) {
                String path = String.format(Locale.ROOT, "textures/texture_%02d.png", i);
                entry(zip, path, encodedTextures[i]);
                references.add(path);
            }
            fileRefs.put("Moc", mocPath);
            fileRefs.put("Textures", List.copyOf(references));
            if (export.displayInfoJson().isPresent()
                    && !export.displayInfoJson().get().isBlank()) {
                entry(zip, displayInfoPath, export.displayInfoJson().get().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("DisplayInfo", displayInfoPath);
            }
            if (effectivePhysicsJson != null && !effectivePhysicsJson.isBlank()) {
                entry(zip, physicsPath, effectivePhysicsJson.getBytes(StandardCharsets.UTF_8));
                fileRefs.put("Physics", physicsPath);
            }
            if (export.userDataJson().isPresent()
                    && !export.userDataJson().get().isBlank()) {
                entry(zip, userDataPath, export.userDataJson().get().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("UserData", userDataPath);
            }
            if (export.trackCursorJson().isPresent()
                    && !export.trackCursorJson().get().isBlank()) {
                entry(zip, trackCursorPath, export.trackCursorJson().get().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("TrackCursorInfo", trackCursorPath);
            }
            if (effectiveAssets.poseJson() != null
                    && !effectiveAssets.poseJson().isBlank()) {
                entry(zip, posePath, effectiveAssets.poseJson().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("Pose", posePath);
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
                    entry(zip, path, expJson.getBytes(StandardCharsets.UTF_8));
                    expressionRefs.add(Map.of("Name", name, "File", path));
                }
                if (!expressionRefs.isEmpty()) {
                    fileRefs.put("Expressions", List.copyOf(expressionRefs));
                }
            }
            var model = buildModelJson(nativeModelJson, fileRefs);
            entry(zip, modelJsonPath, json(model));
            zip.finish();
            return out.toByteArray();
        }
    }

    private static byte[] buildNizimaOriginalZip(String sourceFileName, byte[] cmo3Bytes, int archiveByteLimit)
            throws IOException {
        var out = new Bounded(archiveByteLimit);
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            entry(zip, sourceFileName, cmo3Bytes);
            zip.finish();
            return out.toByteArray();
        }
    }

    private static String sanitizeNizimaModelName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return CubismMocExportSettings.DEFAULT_NIZIMA_MODEL_NAME;
        }
        String cleaned = rawName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return CubismMocExportSettings.DEFAULT_NIZIMA_MODEL_NAME;
        }
        return cleaned;
    }

    private static String validateNizimaSourceFileName(String rawFileName) {
        if (rawFileName == null
                || rawFileName.isBlank()
                || rawFileName.contains("/")
                || rawFileName.contains("\\")
                || rawFileName.indexOf('\0') >= 0
                || ".".equals(rawFileName)
                || "..".equals(rawFileName)
                || !rawFileName.toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
            throw new IllegalArgumentException("Invalid NIZIMA source .cmo3 leaf filename.");
        }
        return rawFileName;
    }

    private static Map<String, Object> buildFidelityReportJson(RuntimeExportFidelityReport report) {
        var summary = report.summary();
        var summaryMap = new LinkedHashMap<String, Object>();
        summaryMap.put("lossless", summary.lossless());
        summaryMap.put("totalLossCount", summary.totalLossCount());
        summaryMap.put("bakedCount", summary.bakedCount());
        summaryMap.put("approximatedCount", summary.approximatedCount());
        summaryMap.put("droppedCount", summary.droppedCount());

        var sortedLosses = new ArrayList<>(report.losses());
        sortedLosses.sort(RuntimeExportFidelityLoss.CANONICAL_ORDER);
        var lossRows = new ArrayList<Map<String, Object>>(sortedLosses.size());
        for (var loss : sortedLosses) {
            var row = new LinkedHashMap<String, Object>();
            row.put("stage", loss.stage().id());
            row.put("objectId", loss.objectId());
            row.put("objectKind", loss.objectKind());
            row.put("objectName", loss.objectName());
            row.put("feature", loss.feature());
            row.put("requiredFormat", loss.requiredFormat().name());
            row.put("targetFormat", loss.targetFormat().name());
            row.put("handling", loss.handling().id());
            row.put("note", loss.note());
            row.put("suggestion", loss.suggestion());
            lossRows.add(Collections.unmodifiableMap(row));
        }

        var doc = new LinkedHashMap<String, Object>();
        doc.put("schemaVersion", 1);
        doc.put("targetFormat", report.targetFormat().name());
        doc.put("summary", Collections.unmodifiableMap(summaryMap));
        doc.put("losses", List.copyOf(lossRows));
        return Collections.unmodifiableMap(doc);
    }

    private static Map<String, Object> buildManifestFidelitySummary(RuntimeExportFidelitySummary summary) {
        var map = new LinkedHashMap<String, Object>();
        map.put("lossless", summary.lossless());
        map.put("totalLossCount", summary.totalLossCount());
        map.put("bakedCount", summary.bakedCount());
        map.put("approximatedCount", summary.approximatedCount());
        map.put("droppedCount", summary.droppedCount());
        map.put("reportPath", PATH_FIDELITY_REPORT);
        return Collections.unmodifiableMap(map);
    }

    private static CubismMocFormat mocFormatFromVersion(MocVersion version) {
        return switch (version) {
            case V3_0 -> CubismMocFormat.V3_00_00;
            case V3_3 -> CubismMocFormat.V3_03_00;
            case V4_0 -> CubismMocFormat.V4_00_00;
            case V4_2 -> CubismMocFormat.V4_02_00;
            case V5_0 -> CubismMocFormat.V5_00_00;
            case V5_3 -> CubismMocFormat.V5_03_00;
            case UNKNOWN -> throw new IllegalArgumentException("Unknown MocVersion");
        };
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

    static byte[][] encodeTextures(List<CubismExportTexture> textures, int archiveByteLimit) throws IOException {
        return encodeTextures(textures, archiveByteLimit, McpMocPackage::png);
    }

    static byte[][] encodeTextures(List<CubismExportTexture> textures, int archiveByteLimit, TexturePngEncoder encoder)
            throws IOException {
        Objects.requireNonNull(textures, "textures");
        Objects.requireNonNull(encoder, "encoder");
        int count = textures.size();
        byte[][] results = new byte[count][];
        if (count == 0) {
            return results;
        }
        if (count == 1 || ENCODE_WORKER_COUNT == 1) {
            for (int i = 0; i < count; i++) {
                results[i] = encoder.encode(textures.get(i), archiveByteLimit, true);
            }
            return results;
        }

        List<CompletableFuture<byte[]>> futures = new ArrayList<>(count);
        AtomicReferenceArray<Future<?>> submittedTasks = new AtomicReferenceArray<>(count);
        AtomicBoolean batchFailed = new AtomicBoolean(false);
        AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        for (int i = 0; i < count; i++) {
            futures.add(new CompletableFuture<>());
        }

        for (int i = 0; i < count; i++) {
            if (Thread.currentThread().isInterrupted()) {
                batchFailed.set(true);
                cancelAll(futures, submittedTasks);
                throw new InterruptedIOException("PNG texture encoding interrupted");
            }
            if (batchFailed.get()) {
                futures.get(i).cancel(true);
                continue;
            }
            CubismExportTexture texture = textures.get(i);
            CompletableFuture<byte[]> completion = futures.get(i);
            Runnable task = () -> {
                if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                    completion.cancel(true);
                    Thread.interrupted();
                    return;
                }
                try {
                    byte[] encoded = encoder.encode(texture, archiveByteLimit, false);
                    completion.complete(encoded);
                } catch (ThreadDeath | VirtualMachineError fatal) {
                    recordEncodeFailure(fatal, firstFailure, batchFailed, futures, submittedTasks, completion);
                    throw fatal;
                } catch (Throwable failure) {
                    recordEncodeFailure(failure, firstFailure, batchFailed, futures, submittedTasks, completion);
                    if (failure instanceof Error error) {
                        throw error;
                    }
                } finally {
                    Thread.interrupted();
                }
            };
            try {
                Future<?> submitted = SHARED_ENCODE_LANE.submit(task);
                submittedTasks.set(i, submitted);
                if (batchFailed.get()) {
                    submitted.cancel(true);
                    cancelAll(futures, submittedTasks);
                }
            } catch (RejectedExecutionException saturated) {
                try {
                    byte[] encoded = encoder.encode(texture, archiveByteLimit, false);
                    completion.complete(encoded);
                } catch (ThreadDeath | VirtualMachineError fatal) {
                    recordEncodeFailure(fatal, firstFailure, batchFailed, futures, submittedTasks, completion);
                    throw fatal;
                } catch (Throwable failure) {
                    recordEncodeFailure(failure, firstFailure, batchFailed, futures, submittedTasks, completion);
                    if (failure instanceof Error error) {
                        throw error;
                    }
                }
            }
        }

        for (int i = 0; i < count; i++) {
            try {
                results[i] = futures.get(i).get();
            } catch (InterruptedException interrupted) {
                batchFailed.set(true);
                cancelAll(futures, submittedTasks);
                Thread.currentThread().interrupt();
                InterruptedIOException io = new InterruptedIOException("PNG texture encoding interrupted");
                io.initCause(interrupted);
                throw io;
            } catch (ExecutionException wrapped) {
                batchFailed.set(true);
                cancelAll(futures, submittedTasks);
                Throwable root = firstFailure.get();
                throw unwrapEncodeFailure(root != null ? root : wrapped.getCause());
            } catch (CancellationException cancelled) {
                batchFailed.set(true);
                cancelAll(futures, submittedTasks);
                Throwable root = firstFailure.get();
                throw unwrapEncodeFailure(root != null ? root : cancelled);
            }
        }
        return results;
    }

    private static byte[] png(CubismExportTexture texture, int limit, boolean allowParallelStrips) throws IOException {
        var out = new Bounded(limit);
        texture.writePng(out, allowParallelStrips);
        return out.toByteArray();
    }

    private static void recordEncodeFailure(
            Throwable failure,
            AtomicReference<Throwable> firstFailure,
            AtomicBoolean batchFailed,
            List<CompletableFuture<byte[]>> futures,
            AtomicReferenceArray<Future<?>> submittedTasks,
            CompletableFuture<byte[]> completion) {
        if (firstFailure.compareAndSet(null, failure)) {
            batchFailed.set(true);
            cancelAll(futures, submittedTasks);
        }
        completion.completeExceptionally(failure);
    }

    private static void cancelAll(
            List<CompletableFuture<byte[]>> futures, AtomicReferenceArray<Future<?>> submittedTasks) {
        for (CompletableFuture<byte[]> future : futures) {
            future.cancel(true);
        }
        for (int i = 0; i < submittedTasks.length(); i++) {
            Future<?> submitted = submittedTasks.get(i);
            if (submitted != null) {
                submitted.cancel(true);
            }
        }
    }

    private static IOException unwrapEncodeFailure(Throwable cause) {
        if (cause == null) {
            return new IOException("PNG texture encoding failed");
        }
        if (cause instanceof Error error) {
            throw error;
        }
        if (cause instanceof IOException io) {
            return io;
        }
        if (cause instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new IOException("PNG texture encoding failed: " + cause.getMessage(), cause);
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
