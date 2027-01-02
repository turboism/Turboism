package dev.turboism.adapter.cubism.editor.model;

import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.TempFiles;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.core.io.png.FastPngEncoder;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Package-private filesystem, template library scanning, metadata JSON, and path validation
 * helpers for {@link NativeModelTemplateBridge}.
 */
final class ModelTemplateFileSupport {

    static final String LOCAL_PREFIX = "local:";
    static final String OFFICIAL_PREFIX = "official:";
    static final String CMO3_SUFFIX = ".cmo3";
    static final String JSON_SUFFIX = ".json";
    static final String PNG_SUFFIX = ".png";
    static final String THUMBNAIL_FILE = "thumbnail.png";
    static final String TEMP_EXPORT_PREFIX = ".turboism-template-export-";

    private static final int MAX_NAME_LENGTH = 120;
    private static final Pattern INVALID_NAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    private static final String KEY_FORMAT_VERSION = "FormatVersion";
    private static final String KEY_MODEL_VERSION = "ModelVersion";
    private static final String KEY_NAME = "Name";
    private static final String KEY_BASE_MODEL = "BaseModel";
    private static final String KEY_THUMBNAIL = "Thumbnail";
    private static final String KEY_DESCRIPTION = "Description";
    private static final String KEY_AUTHOR = "Author";
    private static final String KEY_ATTACHMENTS = "AttachmentFiles";

    static final String INVALID_NAME = "Template name must be nonblank and contain only safe filename characters";
    static final String TEMPLATE_NOT_FOUND = "The requested model template does not exist";

    private ModelTemplateFileSupport() {}

    static List<ModelTemplateService.TemplateEntry> scanLibraries(final Path localRoot, final Path officialRoot) {
        final ArrayList<ModelTemplateService.TemplateEntry> entries = new ArrayList<>();
        scanScope(localRoot, ModelTemplateService.Scope.LOCAL, entries);
        scanScope(officialRoot, ModelTemplateService.Scope.OFFICIAL, entries);
        entries.sort(Comparator.comparing(ModelTemplateService.TemplateEntry::scope)
                .thenComparing(ModelTemplateService.TemplateEntry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    static boolean deleteLocalTemplate(final Path localRoot, final String safeName) throws IOException {
        final Path dir = resolveChildDirectory(localRoot, safeName);
        if (!Files.exists(dir)) {
            return false;
        }
        deleteDirectoryRecursively(dir);
        return true;
    }

    static String validateTemplateName(final String name) {
        if (name == null) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        final String trimmed = name.trim();
        if (trimmed.isEmpty()
                || trimmed.length() > MAX_NAME_LENGTH
                || ".".equals(trimmed)
                || "..".equals(trimmed)
                || trimmed.contains("..")
                || INVALID_NAME_CHARS.matcher(trimmed).find()) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        return trimmed;
    }

    static boolean writeThumbnailBytes(final Path targetPng, final byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return false;
        }
        try {
            Files.write(targetPng, bytes);
            return true;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    static boolean encodeAndWriteThumbnail(final CapturedThumbnailSnapshot snapshot, final Path targetPng) {
        if (snapshot == null) {
            return false;
        }
        try {
            final byte[] bytes = encodeThumbnailBytes(snapshot);
            if (bytes == null || bytes.length == 0) {
                return false;
            }
            Files.write(targetPng, bytes);
            return true;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static byte[] encodeThumbnailBytes(final CapturedThumbnailSnapshot snapshot) throws IOException {
        final BufferedImage image = snapshot.image();
        if (image != null) {
            final byte[] fastEncoded = FastPngEncoder.encodeLosslessIfSupported(image);
            if (fastEncoded != null && fastEncoded.length > 0) {
                return fastEncoded;
            }
            final ByteArrayOutputStream fallback = new ByteArrayOutputStream();
            if (ImageIO.write(image, "png", fallback)) {
                final byte[] imageIoBytes = fallback.toByteArray();
                if (imageIoBytes.length > 0) {
                    return imageIoBytes;
                }
            }
        }
        final byte[] preCaptured = snapshot.fallbackPngBytes();
        return preCaptured != null && preCaptured.length > 0 ? preCaptured : null;
    }

    static void finalizeExportedBundle(
            final NativeModelTemplateBridge.ExportTarget target,
            final Path stagedModel,
            final Path stagedThumbnail,
            final boolean hasThumbnail)
            throws IOException {
        Path modelToClean = stagedModel;
        Path thumbToClean = stagedThumbnail;
        Path stagedMetadata = null;
        try {
            final Path fileName = target.modelFile().getFileName();
            final String baseModelFileName =
                    fileName == null ? target.templateName() + CMO3_SUFFIX : fileName.toString();
            stagedMetadata = createStagedSiblingFile(target.metadataFile(), JSON_SUFFIX);
            writeMetadataJson(
                    stagedMetadata,
                    target.templateName(),
                    baseModelFileName,
                    hasThumbnail ? THUMBNAIL_FILE : "",
                    "",
                    "");
            if (!Files.isRegularFile(stagedMetadata) || Files.size(stagedMetadata) <= 0L) {
                throw new IOException("Model template metadata JSON was not written");
            }
            moveAtomicallyWithFallback(modelToClean, target.modelFile());
            modelToClean = null;
            if (hasThumbnail) {
                moveAtomicallyWithFallback(thumbToClean, target.thumbnailFile());
                thumbToClean = null;
            } else {
                Files.deleteIfExists(target.thumbnailFile());
            }
            moveAtomicallyWithFallback(stagedMetadata, target.metadataFile());
            stagedMetadata = null;
        } finally {
            deleteQuietly(modelToClean);
            deleteQuietly(thumbToClean);
            deleteQuietly(stagedMetadata);
        }
    }

    static void writeMetadataJson(
            final Path target,
            final String name,
            final String baseModelFileName,
            final String thumbnailFileName,
            final String description,
            final String author)
            throws IOException {
        final LinkedHashMap<String, Object> doc = new LinkedHashMap<>();
        doc.put(KEY_FORMAT_VERSION, 0);
        doc.put(KEY_MODEL_VERSION, 0);
        doc.put(KEY_NAME, name);
        doc.put(KEY_BASE_MODEL, baseModelFileName);
        doc.put(KEY_THUMBNAIL, thumbnailFileName == null ? "" : thumbnailFileName);
        doc.put(KEY_DESCRIPTION, description == null ? "" : description);
        doc.put(KEY_AUTHOR, author == null ? "" : author);
        doc.put(KEY_ATTACHMENTS, List.of());
        Files.writeString(target, Json.stringify(doc), StandardCharsets.UTF_8);
    }

    static ParsedTemplateId parseTemplateId(final String templateId) {
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        final ModelTemplateService.Scope scope;
        final String dirName;
        if (templateId.startsWith(OFFICIAL_PREFIX)) {
            scope = ModelTemplateService.Scope.OFFICIAL;
            dirName = validateTemplateName(templateId.substring(OFFICIAL_PREFIX.length()));
        } else if (templateId.startsWith(LOCAL_PREFIX)) {
            scope = ModelTemplateService.Scope.LOCAL;
            dirName = validateTemplateName(templateId.substring(LOCAL_PREFIX.length()));
        } else {
            scope = ModelTemplateService.Scope.LOCAL;
            dirName = validateTemplateName(templateId);
        }
        final String canonicalId =
                (scope == ModelTemplateService.Scope.LOCAL ? LOCAL_PREFIX : OFFICIAL_PREFIX) + dirName;
        return new ParsedTemplateId(scope, dirName, canonicalId);
    }

    static ResolvedTemplateFile resolveTemplateFile(
            final NativeModelTemplateResolver.ResolvedDirectories dirs, final String templateId)
            throws ReflectiveOperationException {
        return resolveTemplateFile(dirs, parseTemplateId(templateId));
    }

    static ResolvedTemplateFile resolveTemplateFile(
            final NativeModelTemplateResolver.ResolvedDirectories dirs, final ParsedTemplateId parsedId)
            throws ReflectiveOperationException {
        final Path root = parsedId.scope() == ModelTemplateService.Scope.LOCAL
                ? toPath(NativeModelTemplateBridge.invoke(dirs.localDirMethod(), dirs.singleton()))
                : (dirs.officialDirMethod() == null
                        ? null
                        : toPath(NativeModelTemplateBridge.invoke(dirs.officialDirMethod(), dirs.singleton())));
        if (root == null || !Files.isDirectory(root)) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        final Path dir = resolveChildDirectory(root, parsedId.dirName());
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        final DiscoveredTemplate discovered = inspectTemplateDirectory(dir);
        if (discovered == null) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        return new ResolvedTemplateFile(
                parsedId.canonicalId(), discovered.modelPath().toFile());
    }

    static Path createStagedSiblingFile(final Path target, final String suffix) throws IOException {
        final Path parent = target.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new IOException("Export target has no parent directory: " + target);
        }
        return TempFiles.createPathIn(parent, TEMP_EXPORT_PREFIX, suffix);
    }

    static void moveAtomicallyWithFallback(final Path source, final Path target) throws IOException {
        DurableFile.at(target)
                .withOptions(WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED))
                .adopt(source);
    }

    static void deleteQuietly(final Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort temp cleanup.
        }
    }

    static Path ensureDirectory(final Path dir) throws IOException {
        if (dir == null) {
            throw new IllegalStateException(NativeModelTemplateBridge.UNAVAILABLE);
        }
        Files.createDirectories(dir);
        return dir;
    }

    static Path resolveChildDirectory(final Path root, final String safeName) {
        final Path normalizedRoot = root.toAbsolutePath().normalize();
        final Path child = normalizedRoot.resolve(safeName).normalize();
        if (!child.startsWith(normalizedRoot) || child.equals(normalizedRoot)) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        return child;
    }

    static void deleteDirectoryRecursively(final Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            final List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    static Path toPath(final Object value) {
        return value instanceof File file ? file.toPath() : null;
    }

    private static void scanScope(
            final Path root,
            final ModelTemplateService.Scope scope,
            final List<ModelTemplateService.TemplateEntry> out) {
        if (root == null || !Files.isDirectory(root)) {
            return;
        }
        final String prefix = scope == ModelTemplateService.Scope.LOCAL ? LOCAL_PREFIX : OFFICIAL_PREFIX;
        try (Stream<Path> children = Files.list(root)) {
            for (Path child : children.filter(Files::isDirectory).toList()) {
                final DiscoveredTemplate discovered = inspectTemplateDirectory(child);
                if (discovered == null) {
                    continue;
                }
                final String dirName = child.getFileName().toString();
                out.add(new ModelTemplateService.TemplateEntry(
                        prefix + dirName,
                        discovered.name(),
                        scope,
                        discovered.author(),
                        discovered.description(),
                        discovered.hasThumbnail(),
                        discovered.attachmentCount()));
            }
        } catch (IOException ignored) {
            // Unreadable template directory degrades to empty scope list.
        }
    }

    private static DiscoveredTemplate inspectTemplateDirectory(final Path dir) {
        try (Stream<Path> files = Files.list(dir)) {
            final List<Path> regularFiles = files.filter(Files::isRegularFile).toList();
            for (Path file : regularFiles) {
                final String fileName = file.getFileName().toString();
                if (!fileName.toLowerCase().endsWith(JSON_SUFFIX)) {
                    continue;
                }
                final Map<String, ?> parsed = parseJsonObject(file);
                if (parsed == null) {
                    continue;
                }
                final String baseModel = stringField(parsed, KEY_BASE_MODEL);
                if (baseModel.isBlank()) {
                    continue;
                }
                final Path modelPath = dir.resolve(baseModel).normalize();
                if (!modelPath.startsWith(dir) || !Files.isRegularFile(modelPath)) {
                    continue;
                }
                final String displayName = stringField(parsed, KEY_NAME);
                final String thumb = stringField(parsed, KEY_THUMBNAIL);
                final boolean hasThumb = !thumb.isBlank()
                        && dir.resolve(thumb).normalize().startsWith(dir)
                        && Files.isRegularFile(dir.resolve(thumb).normalize());
                final Object attachments = parsed.get(KEY_ATTACHMENTS);
                final int attachmentCount = attachments instanceof List<?> list ? list.size() : 0;
                return new DiscoveredTemplate(
                        displayName.isBlank() ? dir.getFileName().toString() : displayName,
                        stringField(parsed, KEY_AUTHOR),
                        stringField(parsed, KEY_DESCRIPTION),
                        modelPath,
                        hasThumb,
                        attachmentCount);
            }
            for (Path file : regularFiles) {
                if (file.getFileName().toString().toLowerCase().endsWith(CMO3_SUFFIX)) {
                    final String dirName = dir.getFileName().toString();
                    return new DiscoveredTemplate(
                            dirName, "", "", file, Files.isRegularFile(dir.resolve(THUMBNAIL_FILE)), 0);
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private static Map<String, ?> parseJsonObject(final Path file) {
        try {
            return Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static String stringField(final Map<String, ?> map, final String key) {
        final Object value = map.get(key);
        return value instanceof String text ? text : "";
    }

    private record DiscoveredTemplate(
            String name,
            String author,
            String description,
            Path modelPath,
            boolean hasThumbnail,
            int attachmentCount) {}

    record ParsedTemplateId(ModelTemplateService.Scope scope, String dirName, String canonicalId) {}

    record ResolvedTemplateFile(String canonicalId, File modelFile) {}

    record CapturedThumbnailSnapshot(BufferedImage image, byte[] fallbackPngBytes) {}
}
