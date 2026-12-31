package dev.turboism.adapter.cubism.editor;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.sdk.cubism.model.CubismNizimaExportBundle;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared internal layout contract for embedded Cubism model export bundles.
 *
 * <p>Provides a single source of truth for canonical relative paths used both when generating
 * {@code .model3.json} {@code FileReferences} entries and when materializing bundle files to disk
 * or staging directories.</p>
 */
public final class EditorMocExportBundleLayout {
    /** Fallback model base name when the caller identity or filename is blank or invalid. */
    public static final String DEFAULT_BASE_NAME = "model";

    /** Fallback texture directory width segment when no texture pages are present. */
    public static final int DEFAULT_TEXTURE_DIR_SIZE = 2048;

    /** Canonical archive filename for the main-resolution NIZIMA bundle. */
    public static final String NIZIMA_EXPORT_ZIP = "export.zip";

    /** Canonical archive filename for the preview-resolution NIZIMA bundle. */
    public static final String NIZIMA_PREVIEW_ZIP = "preview.zip";

    /** Canonical archive filename for the original {@code .cmo3} NIZIMA bundle. */
    public static final String NIZIMA_ORIGINAL_ZIP = "original.zip";

    private static final String MOC_SUFFIX = ".moc3";
    private static final String MODEL_JSON_SUFFIX = ".model3.json";
    private static final String PHYSICS_JSON_SUFFIX = ".physics3.json";
    private static final String DISPLAY_INFO_JSON_SUFFIX = ".cdi3.json";
    private static final String USER_DATA_JSON_SUFFIX = ".userdata3.json";
    private static final String MOTION_SYNC_JSON_SUFFIX = ".motionsync3.json";
    private static final String TRACK_CURSOR_JSON_SUFFIX = ".ctc3.json";
    private static final String NIZIMA_TEXTURE_DIR = "textures";
    private static final String TEXTURE_PATH_FORMAT = "%s/texture_%02d.png";
    private static final String INVALID_BASE_NAME_CHARS_REGEX = "[^A-Za-z0-9._-]";
    private static final String SANITIZED_CHAR_REPLACEMENT = "_";
    private static final String CURRENT_DIR_SEGMENT = ".";
    private static final String PARENT_DIR_SEGMENT = "..";
    private static final String TEXTURE_DIR_SEPARATOR = ".";
    private static final String PATH_SEPARATOR = "/";
    private static final String BACKSLASH = "\\";
    private static final char NUL_CHAR = '\0';

    private final String baseName;
    private final String mocFileName;
    private final String textureDirectoryName;
    private final List<String> texturePaths;
    private final Optional<String> modelJsonPath;
    private final Optional<String> physicsJsonPath;
    private final Optional<String> displayInfoJsonPath;
    private final Optional<String> userDataJsonPath;
    private final Optional<String> motionSyncJsonPath;
    private final Optional<String> trackCursorJsonPath;

    private EditorMocExportBundleLayout(
            final String baseName,
            final String mocFileName,
            final String textureDirectoryName,
            final List<String> texturePaths,
            final Optional<String> modelJsonPath,
            final Optional<String> physicsJsonPath,
            final Optional<String> displayInfoJsonPath,
            final Optional<String> userDataJsonPath,
            final Optional<String> motionSyncJsonPath,
            final Optional<String> trackCursorJsonPath) {
        this.baseName = baseName;
        this.mocFileName = mocFileName;
        this.textureDirectoryName = textureDirectoryName;
        this.texturePaths = texturePaths;
        this.modelJsonPath = modelJsonPath;
        this.physicsJsonPath = physicsJsonPath;
        this.displayInfoJsonPath = displayInfoJsonPath;
        this.userDataJsonPath = userDataJsonPath;
        this.motionSyncJsonPath = motionSyncJsonPath;
        this.trackCursorJsonPath = trackCursorJsonPath;
    }

    /**
     * Computes the canonical bundle layout from an explicit export result.
     *
     * @param rawBaseName unsanitized logical model identity or file stem
     * @param export owned MOC export result
     * @return canonical bundle layout matching the export's settings, textures, and present sidecars
     */
    public static EditorMocExportBundleLayout fromExport(final String rawBaseName, final CubismMocExport export) {
        return fromExport(rawBaseName, null, export);
    }

    /**
     * Computes the canonical bundle layout from an explicit export result and target MOC leaf filename.
     *
     * @param rawBaseName unsanitized logical model identity or file stem
     * @param mocFileName optional exact target leaf filename (e.g. {@code My Model.moc3}); when {@code null},
     *     defaults to {@code <sanitizedBaseName>.moc3}
     * @param export owned MOC export result
     * @return canonical bundle layout matching the export's settings, textures, and present sidecars
     */
    public static EditorMocExportBundleLayout fromExport(
            final String rawBaseName, final String mocFileName, final CubismMocExport export) {
        Objects.requireNonNull(export, "export");
        return of(
                rawBaseName,
                mocFileName,
                export.settings(),
                export.textures(),
                export.modelJson().isPresent(),
                export.physicsJson().isPresent(),
                export.displayInfoJson().isPresent(),
                export.userDataJson().isPresent(),
                export.motionSyncJson().isPresent(),
                export.trackCursorJson().isPresent());
    }

    /**
     * Computes the canonical bundle layout from explicit settings, textures, and sidecar presence flags.
     *
     * @param rawBaseName unsanitized logical model identity or file stem
     * @param settings export settings controlling {@link CubismMocExportType}
     * @param textures exported texture pages in MOC texture-index order
     * @param hasModelJson whether {@code .model3.json} is present
     * @param hasPhysicsJson whether {@code .physics3.json} is present
     * @param hasDisplayInfoJson whether {@code .cdi3.json} is present
     * @param hasUserDataJson whether {@code .userdata3.json} is present
     * @param hasMotionSyncJson whether {@code .motionsync3.json} is present
     * @param hasTrackCursorJson whether {@code .ctc3.json} is present
     * @return canonical bundle layout
     */
    public static EditorMocExportBundleLayout of(
            final String rawBaseName,
            final CubismMocExportSettings settings,
            final List<CubismExportTexture> textures,
            final boolean hasModelJson,
            final boolean hasPhysicsJson,
            final boolean hasDisplayInfoJson,
            final boolean hasUserDataJson,
            final boolean hasMotionSyncJson,
            final boolean hasTrackCursorJson) {
        return of(
                rawBaseName,
                null,
                settings,
                textures,
                hasModelJson,
                hasPhysicsJson,
                hasDisplayInfoJson,
                hasUserDataJson,
                hasMotionSyncJson,
                hasTrackCursorJson);
    }

    /**
     * Computes the canonical bundle layout from explicit settings, textures, sidecar presence flags,
     * and an optional exact target MOC leaf filename.
     *
     * @param rawBaseName unsanitized logical model identity or file stem
     * @param rawMocFileName optional exact target leaf filename; when {@code null}, defaults to
     *     {@code <sanitizedBaseName>.moc3}
     * @param settings export settings controlling {@link CubismMocExportType}
     * @param textures exported texture pages in MOC texture-index order
     * @param hasModelJson whether {@code .model3.json} is present
     * @param hasPhysicsJson whether {@code .physics3.json} is present
     * @param hasDisplayInfoJson whether {@code .cdi3.json} is present
     * @param hasUserDataJson whether {@code .userdata3.json} is present
     * @param hasMotionSyncJson whether {@code .motionsync3.json} is present
     * @param hasTrackCursorJson whether {@code .ctc3.json} is present
     * @return canonical bundle layout
     */
    public static EditorMocExportBundleLayout of(
            final String rawBaseName,
            final String rawMocFileName,
            final CubismMocExportSettings settings,
            final List<CubismExportTexture> textures,
            final boolean hasModelJson,
            final boolean hasPhysicsJson,
            final boolean hasDisplayInfoJson,
            final boolean hasUserDataJson,
            final boolean hasMotionSyncJson,
            final boolean hasTrackCursorJson) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(textures, "textures");
        final String baseName = sanitizeBaseName(rawBaseName);
        final String mocFileName = resolveMocFileName(rawMocFileName, baseName);
        final CubismMocExportType exportType = settings.exportType().orElse(CubismMocExportType.SDK);
        final int textureDirSize =
                textures.isEmpty() ? DEFAULT_TEXTURE_DIR_SIZE : textures.get(0).width();
        final String textureDirName = exportType == CubismMocExportType.NIZIMA
                ? NIZIMA_TEXTURE_DIR
                : baseName + TEXTURE_DIR_SEPARATOR + textureDirSize;
        final List<String> texturePaths = new ArrayList<>(textures.size());
        for (int i = 0; i < textures.size(); i++) {
            texturePaths.add(String.format(Locale.ROOT, TEXTURE_PATH_FORMAT, textureDirName, i));
        }
        return new EditorMocExportBundleLayout(
                baseName,
                mocFileName,
                textureDirName,
                List.copyOf(texturePaths),
                hasModelJson ? Optional.of(baseName + MODEL_JSON_SUFFIX) : Optional.empty(),
                hasPhysicsJson ? Optional.of(baseName + PHYSICS_JSON_SUFFIX) : Optional.empty(),
                hasDisplayInfoJson ? Optional.of(baseName + DISPLAY_INFO_JSON_SUFFIX) : Optional.empty(),
                hasUserDataJson ? Optional.of(baseName + USER_DATA_JSON_SUFFIX) : Optional.empty(),
                hasMotionSyncJson ? Optional.of(baseName + MOTION_SYNC_JSON_SUFFIX) : Optional.empty(),
                hasTrackCursorJson ? Optional.of(baseName + TRACK_CURSOR_JSON_SUFFIX) : Optional.empty());
    }

    /**
     * Resolves the sanitized NIZIMA logical model name from {@code settings}.
     *
     * @param settings export settings containing {@link CubismMocExportSettings#nizimaModelName()}
     * @return sanitized model name, defaulting to {@link #DEFAULT_BASE_NAME}
     */
    public static String resolveNizimaModelName(final CubismMocExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        return sanitizeBaseName(settings.nizimaModelName());
    }

    /**
     * Computes the canonical three-bundle layout ({@code export.zip}, {@code preview.zip}, {@code original.zip})
     * for a {@link CubismMocExportType#NIZIMA} export result.
     *
     * @param export owned NIZIMA MOC export result with a present {@link CubismMocExport#nizimaBundle()}
     * @return canonical three-bundle NIZIMA layout
     * @throws IllegalArgumentException if {@code export} does not carry a {@link CubismNizimaExportBundle}
     */
    public static NizimaThreeBundleLayout forNizima(final CubismMocExport export) {
        Objects.requireNonNull(export, "export");
        final CubismNizimaExportBundle bundle = export.nizimaBundle()
                .orElseThrow(() ->
                        new IllegalArgumentException("NIZIMA three-bundle layout requires a present nizimaBundle."));
        final String modelName = sanitizeBaseName(bundle.modelName());
        final EditorMocExportBundleLayout mainLayout = of(
                modelName,
                null,
                export.settings(),
                export.textures(),
                export.modelJson().isPresent(),
                export.physicsJson().isPresent(),
                export.displayInfoJson().isPresent(),
                export.userDataJson().isPresent(),
                export.motionSyncJson().isPresent(),
                export.trackCursorJson().isPresent());
        final EditorMocExportBundleLayout previewLayout = of(
                modelName,
                null,
                export.settings(),
                bundle.previewTextures(),
                bundle.previewModelJson().isPresent(),
                export.physicsJson().isPresent(),
                export.displayInfoJson().isPresent(),
                export.userDataJson().isPresent(),
                export.motionSyncJson().isPresent(),
                export.trackCursorJson().isPresent());
        return new NizimaThreeBundleLayout(
                modelName, mainLayout, previewLayout, resolveOriginalCmo3EntryName(bundle.sourceFileName()));
    }

    private static String resolveOriginalCmo3EntryName(final String rawFileName) {
        Objects.requireNonNull(rawFileName, "sourceFileName");
        if (rawFileName.isBlank()
                || rawFileName.contains(PATH_SEPARATOR)
                || rawFileName.contains(BACKSLASH)
                || rawFileName.indexOf(NUL_CHAR) >= 0
                || CURRENT_DIR_SEGMENT.equals(rawFileName)
                || PARENT_DIR_SEGMENT.equals(rawFileName)
                || !rawFileName.toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
            throw new IllegalArgumentException("Invalid NIZIMA source .cmo3 leaf filename: " + rawFileName);
        }
        return rawFileName;
    }

    /**
     * Canonical three-bundle archive layout for native {@link CubismMocExportType#NIZIMA} exports.
     *
     * @param modelName sanitized NIZIMA logical model name used inside {@code export.zip} and {@code preview.zip}
     * @param mainLayout canonical internal layout for {@code export.zip}
     * @param previewLayout canonical internal layout for {@code preview.zip}
     * @param originalCmo3EntryName validated leaf {@code .cmo3} entry filename inside {@code original.zip}
     */
    public record NizimaThreeBundleLayout(
            String modelName,
            EditorMocExportBundleLayout mainLayout,
            EditorMocExportBundleLayout previewLayout,
            String originalCmo3EntryName) {

        /**
         * Creates a validated three-bundle NIZIMA layout.
         *
         * @param modelName sanitized NIZIMA logical model name
         * @param mainLayout canonical internal layout for {@code export.zip}
         * @param previewLayout canonical internal layout for {@code preview.zip}
         * @param originalCmo3EntryName validated leaf {@code .cmo3} entry filename inside {@code original.zip}
         */
        public NizimaThreeBundleLayout {
            Objects.requireNonNull(modelName, "modelName");
            Objects.requireNonNull(mainLayout, "mainLayout");
            Objects.requireNonNull(previewLayout, "previewLayout");
            originalCmo3EntryName = resolveOriginalCmo3EntryName(originalCmo3EntryName);
        }

        /**
         * Returns the canonical main archive filename ({@code export.zip}).
         *
         * @return {@code "export.zip"}
         */
        public String exportZipName() {
            return NIZIMA_EXPORT_ZIP;
        }

        /**
         * Returns the canonical preview archive filename ({@code preview.zip}).
         *
         * @return {@code "preview.zip"}
         */
        public String previewZipName() {
            return NIZIMA_PREVIEW_ZIP;
        }

        /**
         * Returns the canonical original-source archive filename ({@code original.zip}).
         *
         * @return {@code "original.zip"}
         */
        public String originalZipName() {
            return NIZIMA_ORIGINAL_ZIP;
        }

        /**
         * Maps every present optional companion JSON payload for {@code preview.zip} to its canonical relative path,
         * substituting {@link CubismNizimaExportBundle#previewModelJson()} for {@code .model3.json}.
         *
         * @param export owned NIZIMA MOC export result
         * @return unmodifiable insertion-ordered map of canonical relative filename to JSON text
         */
        public Map<String, String> companionJsonFilesForPreview(final CubismMocExport export) {
            Objects.requireNonNull(export, "export");
            final CubismNizimaExportBundle bundle = export.nizimaBundle()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Preview companion JSON mapping requires a present nizimaBundle."));
            final Map<String, String> files = new LinkedHashMap<>();
            putIfPresent(files, previewLayout.modelJsonPath(), bundle.previewModelJson());
            putIfPresent(files, previewLayout.physicsJsonPath(), export.physicsJson());
            putIfPresent(files, previewLayout.displayInfoJsonPath(), export.displayInfoJson());
            putIfPresent(files, previewLayout.userDataJsonPath(), export.userDataJson());
            putIfPresent(files, previewLayout.motionSyncJsonPath(), export.motionSyncJson());
            putIfPresent(files, previewLayout.trackCursorJsonPath(), export.trackCursorJson());
            return Collections.unmodifiableMap(files);
        }
    }

    /**
     * Normalizes a logical model identity or stem into a safe bundle base name.
     *
     * @param rawBaseName raw identity or stem, possibly {@code null} or blank
     * @return sanitized base name, never blank, {@code "."}, or {@code ".."}
     */
    public static String sanitizeBaseName(final String rawBaseName) {
        if (rawBaseName == null || rawBaseName.isBlank()) {
            return DEFAULT_BASE_NAME;
        }
        final String cleaned = rawBaseName.replaceAll(INVALID_BASE_NAME_CHARS_REGEX, SANITIZED_CHAR_REPLACEMENT);
        if (cleaned.isBlank() || CURRENT_DIR_SEGMENT.equals(cleaned) || PARENT_DIR_SEGMENT.equals(cleaned)) {
            return DEFAULT_BASE_NAME;
        }
        return cleaned;
    }

    /**
     * Derives a sanitized bundle base name from a target {@code .moc3} path.
     *
     * @param targetFile target {@code .moc3} file path
     * @return sanitized base name without trailing {@code .moc3} suffix
     */
    public static String deriveBaseNameFromMocPath(final Path targetFile) {
        Objects.requireNonNull(targetFile, "targetFile");
        final Path fileName = targetFile.getFileName();
        if (fileName == null) {
            return DEFAULT_BASE_NAME;
        }
        String name = fileName.toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(MOC_SUFFIX)) {
            name = name.substring(0, name.length() - MOC_SUFFIX.length());
        }
        return sanitizeBaseName(name);
    }

    /**
     * Resolves a canonical forward-slash relative bundle path against {@code bundleRoot},
     * failing closed on empty, {@code .}, {@code ..}, backslash, NUL, or root-escaping paths.
     *
     * @param bundleRoot target bundle root directory
     * @param relativePath canonical relative path produced by this layout
     * @return normalized resolved path strictly inside {@code bundleRoot}
     * @throws IllegalArgumentException if {@code relativePath} is empty, malformed, or escapes {@code bundleRoot}
     */
    public static Path resolve(final Path bundleRoot, final String relativePath) {
        Objects.requireNonNull(bundleRoot, "bundleRoot");
        Objects.requireNonNull(relativePath, "relativePath");
        if (relativePath.isEmpty() || relativePath.contains(BACKSLASH) || relativePath.indexOf(NUL_CHAR) >= 0) {
            throw new IllegalArgumentException("Invalid relative bundle path: " + relativePath);
        }
        final Path normalizedRoot = bundleRoot.normalize();
        Path resolved = normalizedRoot;
        final String[] segments = relativePath.split(PATH_SEPARATOR, -1);
        for (String segment : segments) {
            if (segment.isEmpty()
                    || CURRENT_DIR_SEGMENT.equals(segment)
                    || PARENT_DIR_SEGMENT.equals(segment)
                    || segment.contains(BACKSLASH)) {
                throw new IllegalArgumentException("Invalid segment in relative bundle path: " + relativePath);
            }
            resolved = resolved.resolve(segment);
        }
        final Path normalizedResolved = resolved.normalize();
        final Path absoluteRoot = normalizedRoot.toAbsolutePath().normalize();
        final Path absoluteResolved = normalizedResolved.toAbsolutePath().normalize();
        if (!normalizedResolved.startsWith(normalizedRoot)
                || normalizedResolved.equals(normalizedRoot)
                || !absoluteResolved.startsWith(absoluteRoot)
                || absoluteResolved.equals(absoluteRoot)) {
            throw new IllegalArgumentException("Relative bundle path escapes bundle root: " + relativePath);
        }
        return normalizedResolved;
    }

    private static String resolveMocFileName(final String rawMocFileName, final String baseName) {
        if (rawMocFileName == null) {
            return baseName + MOC_SUFFIX;
        }
        if (rawMocFileName.isBlank()
                || rawMocFileName.contains(PATH_SEPARATOR)
                || rawMocFileName.contains(BACKSLASH)
                || rawMocFileName.indexOf(NUL_CHAR) >= 0
                || CURRENT_DIR_SEGMENT.equals(rawMocFileName)
                || PARENT_DIR_SEGMENT.equals(rawMocFileName)) {
            throw new IllegalArgumentException("Invalid MOC leaf filename: " + rawMocFileName);
        }
        return rawMocFileName;
    }

    /**
     * Returns the sanitized bundle base name.
     *
     * @return sanitized base name
     */
    public String baseName() {
        return baseName;
    }

    /**
     * Returns the {@code .moc3} leaf filename referenced by {@code FileReferences.Moc}.
     *
     * @return bound target leaf filename, or {@code <baseName>.moc3} when no explicit target leaf was supplied
     */
    public String mocFileName() {
        return mocFileName;
    }

    /**
     * Returns the canonical texture directory name relative to the bundle root.
     *
     * @return {@code textures} for {@link CubismMocExportType#NIZIMA}, or {@code <baseName>.<width>} for SDK
     */
    public String textureDirectoryName() {
        return textureDirectoryName;
    }

    /**
     * Returns the canonical forward-slash relative paths for all exported texture pages in index order.
     *
     * @return unmodifiable list of texture relative paths
     */
    public List<String> texturePaths() {
        return texturePaths;
    }

    /**
     * Returns the canonical {@code .model3.json} relative path when present.
     *
     * @return optional relative path
     */
    public Optional<String> modelJsonPath() {
        return modelJsonPath;
    }

    /**
     * Returns the canonical {@code .physics3.json} relative path when present.
     *
     * @return optional relative path
     */
    public Optional<String> physicsJsonPath() {
        return physicsJsonPath;
    }

    /**
     * Returns the canonical {@code .cdi3.json} relative path when present.
     *
     * @return optional relative path
     */
    public Optional<String> displayInfoJsonPath() {
        return displayInfoJsonPath;
    }

    /**
     * Returns the canonical {@code .userdata3.json} relative path when present.
     *
     * @return optional relative path
     */
    public Optional<String> userDataJsonPath() {
        return userDataJsonPath;
    }

    /**
     * Returns the canonical {@code .motionsync3.json} relative path when present.
     *
     * @return optional relative path
     */
    public Optional<String> motionSyncJsonPath() {
        return motionSyncJsonPath;
    }

    /**
     * Returns the canonical {@code .ctc3.json} relative path when present.
     *
     * @return optional relative path
     */
    public Optional<String> trackCursorJsonPath() {
        return trackCursorJsonPath;
    }

    /**
     * Maps every present optional companion JSON payload in {@code export} to its canonical relative filename.
     *
     * @param export owned MOC export result
     * @return unmodifiable insertion-ordered map of canonical relative filename to JSON text
     */
    public Map<String, String> companionJsonFiles(final CubismMocExport export) {
        Objects.requireNonNull(export, "export");
        final Map<String, String> files = new LinkedHashMap<>();
        putIfPresent(files, modelJsonPath, export.modelJson());
        putIfPresent(files, physicsJsonPath, export.physicsJson());
        putIfPresent(files, displayInfoJsonPath, export.displayInfoJson());
        putIfPresent(files, userDataJsonPath, export.userDataJson());
        putIfPresent(files, motionSyncJsonPath, export.motionSyncJson());
        putIfPresent(files, trackCursorJsonPath, export.trackCursorJson());
        return Collections.unmodifiableMap(files);
    }

    private static void putIfPresent(
            final Map<String, String> target, final Optional<String> path, final Optional<String> payload) {
        if (path.isPresent() && payload.isPresent()) {
            target.put(path.orElseThrow(), payload.orElseThrow());
        }
    }
}
