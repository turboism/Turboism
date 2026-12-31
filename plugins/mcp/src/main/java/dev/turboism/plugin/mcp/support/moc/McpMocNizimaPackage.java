package dev.turboism.plugin.mcp.support.moc;

import dev.turboism.plugin.digest.PluginSha256;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Deterministic bounded packaging for {@code NIZIMA} dual-resolution three-bundle MOC3 exports
 * ({@code export.zip}, {@code preview.zip}, and {@code original.zip}).
 */
public final class McpMocNizimaPackage {
    private static final String PATH_EXPRESSIONS_PREFIX = "expressions/";
    private static final String PATH_EXPRESSION_SUFFIX = ".exp3.json";
    private static final String PATH_MANIFEST = "export-manifest.json";
    private static final String MIME_JSON = "application/json";
    private static final String MIME_ZIP = "application/zip";

    /**
     * Packaged outer NIZIMA archive bytes, immutable manifest, and SHA-256 digest.
     *
     * @param bytes deterministic outer ZIP bytes
     * @param manifest immutable manifest map
     * @param sha256 lowercase hex SHA-256 of {@code bytes}
     */
    public record BuiltArchive(byte[] bytes, Map<String, Object> manifest, String sha256) {}

    /**
     * Callbacks supplied by the caller so this sub-package remains acyclic with respect to
     * {@code dev.turboism.plugin.mcp.support}.
     *
     * @param modelJsonBuilder merges native model JSON with normalized file references
     * @param canonicalJson serializes maps into canonical UTF-8 JSON bytes
     * @param sha256 computes lowercase hex SHA-256 digests
     * @param expressionNameValidator validates expression stems
     */
    public record SupportCallbacks(
            BiFunction<Optional<String>, Map<String, Object>, Map<String, Object>> modelJsonBuilder,
            Function<Map<String, Object>, byte[]> canonicalJson,
            Function<byte[], String> sha256,
            Function<String, String> expressionNameValidator) {}

    /**
     * Pre-validated inputs for building the deterministic outer {@code MOC_NIZIMA_PACKAGE} archive.
     *
     * @param export native MOC3 export payload
     * @param bundle present NIZIMA companion bundle
     * @param mainEncodedTextures encoded PNG bytes for {@code export.zip}
     * @param previewEncodedTextures encoded PNG bytes for {@code preview.zip}
     * @param archiveByteLimit maximum permitted byte size per archive
     * @param maxArchiveLimit absolute maximum permitted byte size
     * @param state bound source document/model state
     * @param sourceHash deterministic source metadata digest
     * @param mocVersion Core-inspected MOC3 version
     * @param projectedSettings projected settings map for the manifest
     * @param physicsJson optional bundled physics JSON
     * @param expressions optional bundled expressions map
     * @param poseJson optional bundled pose JSON
     * @param fidelityReportPath manifest path for the fidelity report
     * @param fidelityBytes canonical UTF-8 fidelity report bytes
     * @param fidelitySummary manifest fidelity summary map
     * @param exportZipPath entry path for {@code export.zip}
     * @param previewZipPath entry path for {@code preview.zip}
     * @param originalZipPath entry path for {@code original.zip}
     */
    public record Request(
            CubismMocExport export,
            CubismMocExport.NizimaBundle bundle,
            byte[][] mainEncodedTextures,
            byte[][] previewEncodedTextures,
            int archiveByteLimit,
            int maxArchiveLimit,
            Map<String, Object> state,
            String sourceHash,
            MocVersion mocVersion,
            Map<String, Object> projectedSettings,
            String physicsJson,
            Map<String, String> expressions,
            String poseJson,
            String fidelityReportPath,
            byte[] fidelityBytes,
            Map<String, Object> fidelitySummary,
            String exportZipPath,
            String previewZipPath,
            String originalZipPath) {}

    /** Thrown when an inner or outer NIZIMA archive exceeds the configured byte budget. */
    public static final class ArchiveBudgetExceededException extends IOException {}

    private McpMocNizimaPackage() {}

    /**
     * Builds a deterministic bounded {@code MOC_NIZIMA_PACKAGE} outer archive containing
     * {@code export.zip}, {@code preview.zip}, {@code original.zip},
     * {@code export-fidelity-report.json}, and {@code export-manifest.json}.
     *
     * @param request pre-validated NIZIMA packaging request
     * @param callbacks caller-provided JSON/digest/validation helpers
     * @return packaged archive bytes, manifest, and SHA-256 digest
     * @throws IOException if writing the archive fails or exceeds the byte budget
     */
    public static BuiltArchive build(Request request, SupportCallbacks callbacks) throws IOException {
        CubismMocExport export = request.export();
        CubismMocExport.NizimaBundle bundle = request.bundle();
        byte[] moc = export.moc3();
        String modelName = sanitizeNizimaModelName(bundle.modelName());
        String sourceFileName = validateNizimaSourceFileName(bundle.sourceFileName());

        var omitted = new ArrayList<>(
                List.of("physics", "motions", "expressions", "pose", "displayInfo", "eyeBlink/lipSyncGroups"));
        if (export.displayInfoJson().isPresent()
                && !export.displayInfoJson().get().isBlank()) {
            omitted.remove("displayInfo");
        }
        String effectivePhysicsJson =
                request.physicsJson() != null && !request.physicsJson().isBlank()
                        ? request.physicsJson()
                        : export.physicsJson().orElse(null);
        if (effectivePhysicsJson != null && !effectivePhysicsJson.isBlank()) {
            omitted.remove("physics");
        }
        if (request.poseJson() != null && !request.poseJson().isBlank()) {
            omitted.remove("pose");
        }
        if (!request.expressions().isEmpty()) {
            omitted.remove("expressions");
        }

        int outerInitialCapacity = estimateOuterCapacity(
                request.mainEncodedTextures(),
                request.previewEncodedTextures(),
                bundle.sourceCmo3Bytes().length,
                moc.length,
                request.fidelityBytes().length,
                request.archiveByteLimit());
        var out = new BoundedOutput(request.archiveByteLimit(), request.maxArchiveLimit(), outerInitialCapacity, false);
        var entries = new ArrayList<Map<String, Object>>();
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            BoundedOutput exportZip = buildNizimaInnerBundleZip(
                    modelName,
                    moc,
                    request.mainEncodedTextures(),
                    export,
                    export.modelJson(),
                    effectivePhysicsJson,
                    request.poseJson(),
                    request.expressions(),
                    request.archiveByteLimit(),
                    request.maxArchiveLimit(),
                    callbacks);
            writeStoredBoundedEntry(zip, request.exportZipPath(), exportZip);
            entries.add(metadata(request.exportZipPath(), MIME_ZIP, exportZip.size(), exportZip.sha256Hex()));
            exportZip = null;

            BoundedOutput previewZip = buildNizimaInnerBundleZip(
                    modelName,
                    moc,
                    request.previewEncodedTextures(),
                    export,
                    bundle.previewModelJson(),
                    effectivePhysicsJson,
                    request.poseJson(),
                    request.expressions(),
                    request.archiveByteLimit(),
                    request.maxArchiveLimit(),
                    callbacks);
            writeStoredBoundedEntry(zip, request.previewZipPath(), previewZip);
            entries.add(metadata(request.previewZipPath(), MIME_ZIP, previewZip.size(), previewZip.sha256Hex()));
            previewZip = null;

            BoundedOutput originalZip = buildNizimaOriginalZip(
                    sourceFileName, bundle.sourceCmo3Bytes(), request.archiveByteLimit(), request.maxArchiveLimit());
            writeStoredBoundedEntry(zip, request.originalZipPath(), originalZip);
            entries.add(metadata(request.originalZipPath(), MIME_ZIP, originalZip.size(), originalZip.sha256Hex()));
            originalZip = null;

            writeDeflatedEntry(zip, request.fidelityReportPath(), request.fidelityBytes());
            entries.add(metadata(request.fidelityReportPath(), MIME_JSON, request.fidelityBytes(), callbacks.sha256()));
            var manifestMap = new LinkedHashMap<String, Object>();
            manifestMap.put("schemaVersion", 1);
            manifestMap.put("format", "MOC_NIZIMA_PACKAGE");
            manifestMap.put("sourceState", request.state());
            manifestMap.put("sourceHash", request.sourceHash());
            manifestMap.put("settings", request.projectedSettings());
            manifestMap.put("artifacts", List.copyOf(entries));
            manifestMap.put(
                    "mocValidation", Map.of("version", request.mocVersion().name(), "consistency", "CONSISTENT"));
            manifestMap.put("fidelitySummary", request.fidelitySummary());
            manifestMap.put("fullCharacterDelivery", false);
            manifestMap.put("omittedAssets", List.copyOf(omitted));
            var manifest = Collections.unmodifiableMap(manifestMap);
            writeDeflatedEntry(zip, PATH_MANIFEST, callbacks.canonicalJson().apply(manifest));
            zip.finish();
            return new BuiltArchive(out.toByteArray(), manifest, out.sha256Hex());
        }
    }

    private static BoundedOutput buildNizimaInnerBundleZip(
            String modelName,
            byte[] moc,
            byte[][] encodedTextures,
            CubismMocExport export,
            Optional<String> nativeModelJson,
            String effectivePhysicsJson,
            String poseJson,
            Map<String, String> expressions,
            int archiveByteLimit,
            int maxArchiveLimit,
            SupportCallbacks callbacks)
            throws IOException {
        String mocPath = modelName + ".moc3";
        String modelJsonPath = modelName + ".model3.json";
        String displayInfoPath = modelName + ".cdi3.json";
        String physicsPath = modelName + ".physics3.json";
        String userDataPath = modelName + ".userdata3.json";
        String trackCursorPath = modelName + ".ctc3.json";
        String posePath = modelName + ".pose3.json";
        int initialCapacity = estimateInnerBundleCapacity(encodedTextures, moc.length, archiveByteLimit);
        var out = new BoundedOutput(archiveByteLimit, maxArchiveLimit, initialCapacity, true);
        var references = new ArrayList<String>(encodedTextures.length);
        var fileRefs = new LinkedHashMap<String, Object>();
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            writeDeflatedEntry(zip, mocPath, moc);
            for (int i = 0; i < encodedTextures.length; i++) {
                String path = String.format(Locale.ROOT, "textures/texture_%02d.png", i);
                writeStoredEntry(zip, path, encodedTextures[i]);
                references.add(path);
            }
            fileRefs.put("Moc", mocPath);
            fileRefs.put("Textures", List.copyOf(references));
            if (export.displayInfoJson().isPresent()
                    && !export.displayInfoJson().get().isBlank()) {
                writeDeflatedEntry(
                        zip, displayInfoPath, export.displayInfoJson().get().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("DisplayInfo", displayInfoPath);
            }
            if (effectivePhysicsJson != null && !effectivePhysicsJson.isBlank()) {
                writeDeflatedEntry(zip, physicsPath, effectivePhysicsJson.getBytes(StandardCharsets.UTF_8));
                fileRefs.put("Physics", physicsPath);
            }
            if (export.userDataJson().isPresent()
                    && !export.userDataJson().get().isBlank()) {
                writeDeflatedEntry(
                        zip, userDataPath, export.userDataJson().get().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("UserData", userDataPath);
            }
            if (export.trackCursorJson().isPresent()
                    && !export.trackCursorJson().get().isBlank()) {
                writeDeflatedEntry(
                        zip, trackCursorPath, export.trackCursorJson().get().getBytes(StandardCharsets.UTF_8));
                fileRefs.put("TrackCursorInfo", trackCursorPath);
            }
            if (poseJson != null && !poseJson.isBlank()) {
                writeDeflatedEntry(zip, posePath, poseJson.getBytes(StandardCharsets.UTF_8));
                fileRefs.put("Pose", posePath);
            }
            if (!expressions.isEmpty()) {
                var sortedExpressions = new TreeMap<>(expressions);
                var expressionRefs = new ArrayList<Map<String, Object>>();
                for (var exp : sortedExpressions.entrySet()) {
                    String name = callbacks.expressionNameValidator().apply(exp.getKey());
                    String expJson = exp.getValue();
                    if (expJson == null || expJson.isBlank()) {
                        throw new IllegalArgumentException("Expression JSON must not be blank");
                    }
                    String path = PATH_EXPRESSIONS_PREFIX + name + PATH_EXPRESSION_SUFFIX;
                    writeDeflatedEntry(zip, path, expJson.getBytes(StandardCharsets.UTF_8));
                    expressionRefs.add(Map.of("Name", name, "File", path));
                }
                if (!expressionRefs.isEmpty()) {
                    fileRefs.put("Expressions", List.copyOf(expressionRefs));
                }
            }
            var model = callbacks.modelJsonBuilder().apply(nativeModelJson, fileRefs);
            writeDeflatedEntry(zip, modelJsonPath, callbacks.canonicalJson().apply(model));
            zip.finish();
            return out;
        }
    }

    private static BoundedOutput buildNizimaOriginalZip(
            String sourceFileName, byte[] cmo3Bytes, int archiveByteLimit, int maxArchiveLimit) throws IOException {
        int initialCapacity = clampCapacity((long) cmo3Bytes.length + 512L, archiveByteLimit);
        var out = new BoundedOutput(archiveByteLimit, maxArchiveLimit, initialCapacity, true);
        try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            writeStoredEntry(zip, sourceFileName, cmo3Bytes);
            zip.finish();
            return out;
        }
    }

    private static void writeDeflatedEntry(ZipOutputStream zip, String path, byte[] bytes) throws IOException {
        var entry = new ZipEntry(path);
        entry.setMethod(ZipEntry.DEFLATED);
        entry.setTime(0);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void writeStoredEntry(ZipOutputStream zip, String path, byte[] bytes) throws IOException {
        var crc = new CRC32();
        crc.update(bytes);
        var entry = new ZipEntry(path);
        entry.setTime(0);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(bytes.length);
        entry.setCompressedSize(bytes.length);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void writeStoredBoundedEntry(ZipOutputStream zip, String path, BoundedOutput payload)
            throws IOException {
        int size = payload.size();
        var entry = new ZipEntry(path);
        entry.setTime(0);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(size);
        entry.setCompressedSize(size);
        entry.setCrc(payload.crc32Value());
        zip.putNextEntry(entry);
        payload.writeTo(zip);
        zip.closeEntry();
    }

    private static Map<String, Object> metadata(
            String path, String mime, byte[] bytes, Function<byte[], String> sha256) {
        return metadata(path, mime, bytes.length, sha256.apply(bytes));
    }

    private static Map<String, Object> metadata(String path, String mime, int byteLength, String sha256) {
        var result = new LinkedHashMap<String, Object>();
        result.put("path", path);
        result.put("mimeType", mime);
        result.put("byteLength", byteLength);
        result.put("sha256", sha256);
        result.put("textureIndex", null);
        result.put("width", null);
        result.put("height", null);
        return Collections.unmodifiableMap(result);
    }

    private static int estimateInnerBundleCapacity(byte[][] encodedTextures, int mocLength, int archiveByteLimit) {
        long estimate = 4096L + (mocLength / 2L);
        for (byte[] png : encodedTextures) {
            estimate += png.length + 128L;
        }
        return clampCapacity(estimate, archiveByteLimit);
    }

    private static int estimateOuterCapacity(
            byte[][] mainEncodedTextures,
            byte[][] previewEncodedTextures,
            int cmo3Length,
            int mocLength,
            int fidelityLength,
            int archiveByteLimit) {
        long estimate = 8192L + (long) cmo3Length + (long) mocLength + (fidelityLength / 2L);
        for (byte[] png : mainEncodedTextures) {
            estimate += png.length + 128L;
        }
        for (byte[] png : previewEncodedTextures) {
            estimate += png.length + 128L;
        }
        return clampCapacity(estimate, archiveByteLimit);
    }

    private static int clampCapacity(long estimate, int limit) {
        if (limit <= 0) {
            return 32;
        }
        long clamped = Math.max(32L, Math.min(estimate, limit));
        return (int) Math.min(clamped, Integer.MAX_VALUE);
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

    private static final class DirectByteArrayOutputStream extends ByteArrayOutputStream {
        DirectByteArrayOutputStream(int initialCapacity) {
            super(initialCapacity);
        }

        int rawCount() {
            return count;
        }

        void writeToStream(OutputStream target) throws IOException {
            target.write(buf, 0, count);
        }

        byte[] toOwnedByteArray() {
            return buf.length == count ? buf : Arrays.copyOf(buf, count);
        }
    }

    private static final class BoundedOutput extends OutputStream {
        private final DirectByteArrayOutputStream bytes;
        private final int limit;
        private final MessageDigest sha256 = PluginSha256.digest();
        private final CRC32 crc32;
        private String cachedSha256Hex;

        BoundedOutput(int limit, int maxArchiveLimit, int initialCapacity, boolean trackCrc32) {
            if (limit < 1 || limit > maxArchiveLimit) throw new IllegalArgumentException();
            this.limit = limit;
            this.bytes = new DirectByteArrayOutputStream(Math.max(32, Math.min(initialCapacity, limit)));
            this.crc32 = trackCrc32 ? new CRC32() : null;
        }

        @Override
        public void write(int value) throws IOException {
            if (bytes.rawCount() >= limit) throw new ArchiveBudgetExceededException();
            bytes.write(value);
            sha256.update((byte) value);
            if (crc32 != null) {
                crc32.update(value);
            }
        }

        @Override
        public void write(byte[] value, int off, int length) throws IOException {
            Objects.checkFromIndexSize(off, length, value.length);
            if ((long) bytes.rawCount() + length > limit) throw new ArchiveBudgetExceededException();
            if (length == 0) {
                return;
            }
            bytes.write(value, off, length);
            sha256.update(value, off, length);
            if (crc32 != null) {
                crc32.update(value, off, length);
            }
        }

        int size() {
            return bytes.rawCount();
        }

        long crc32Value() {
            if (crc32 == null) {
                throw new IllegalStateException("CRC-32 tracking was not enabled for this buffer.");
            }
            return crc32.getValue();
        }

        String sha256Hex() {
            if (cachedSha256Hex == null) {
                cachedSha256Hex = PluginSha256.hex(sha256);
            }
            return cachedSha256Hex;
        }

        void writeTo(OutputStream target) throws IOException {
            bytes.writeToStream(target);
        }

        byte[] toByteArray() {
            return bytes.toOwnedByteArray();
        }
    }
}
