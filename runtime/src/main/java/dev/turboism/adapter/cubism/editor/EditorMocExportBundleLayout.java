package dev.turboism.adapter.cubism.editor;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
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

    private static final String MOC_SUFFIX = ".moc3";
    private static final String MODEL_JSON_SUFFIX = ".model3.json";
    private static final String PHYSICS_JSON_SUFFIX = ".physics3.json";
    private static final String DISPLAY_INFO_JSON_SUFFIX = ".cdi3.json";
    private static final String USER_DATA_JSON_SUFFIX = ".userdata3.json";
    private static final String MOTION_SYNC_JSON_SUFFIX = ".motionsync3.json";
    private static final String TRACK_CURSOR_JSON_SUFFIX = ".ctc3.json";
    private static final String NIZIMA_TEXTURE_DIR = "textures";

    private final String baseName;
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
            final String textureDirectoryName,
            final List<String> texturePaths,
            final Optional<String> modelJsonPath,
            final Optional<String> physicsJsonPath,
            final Optional<String> displayInfoJsonPath,
            final Optional<String> userDataJsonPath,
            final Optional<String> motionSyncJsonPath,
            final Optional<String> trackCursorJsonPath) {
        this.baseName = baseName;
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
        Objects.requireNonNull(export, "export");
        return of(
                rawBaseName,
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
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(textures, "textures");
        final String baseName = sanitizeBaseName(rawBaseName);
        final CubismMocExportType exportType = settings.exportType().orElse(CubismMocExportType.SDK);
        final int textureDirSize =
                textures.isEmpty() ? DEFAULT_TEXTURE_DIR_SIZE : textures.get(0).width();
        final String textureDirName =
                exportType == CubismMocExportType.NIZIMA ? NIZIMA_TEXTURE_DIR : baseName + "." + textureDirSize;
        final List<String> texturePaths = new ArrayList<>(textures.size());
        for (int i = 0; i < textures.size(); i++) {
            texturePaths.add(String.format(Locale.ROOT, "%s/texture_%02d.png", textureDirName, i));
        }
        return new EditorMocExportBundleLayout(
                baseName,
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
     * Normalizes a logical model identity or stem into a safe bundle base name.
     *
     * @param rawBaseName raw identity or stem, possibly {@code null} or blank
     * @return sanitized base name, never blank, {@code "."}, or {@code ".."}
     */
    public static String sanitizeBaseName(final String rawBaseName) {
        if (rawBaseName == null || rawBaseName.isBlank()) {
            return DEFAULT_BASE_NAME;
        }
        final String cleaned = rawBaseName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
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
     * Resolves a canonical forward-slash relative bundle path against {@code bundleRoot}.
     *
     * @param bundleRoot target bundle root directory
     * @param relativePath canonical relative path produced by this layout
     * @return resolved path under {@code bundleRoot}
     */
    public static Path resolve(final Path bundleRoot, final String relativePath) {
        Objects.requireNonNull(bundleRoot, "bundleRoot");
        Objects.requireNonNull(relativePath, "relativePath");
        Path resolved = bundleRoot;
        for (String segment : relativePath.split("/")) {
            if (!segment.isEmpty()) {
                resolved = resolved.resolve(segment);
            }
        }
        return resolved;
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
     * Returns the canonical {@code .moc3} filename.
     *
     * @return {@code <baseName>.moc3}
     */
    public String mocFileName() {
        return baseName + MOC_SUFFIX;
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
