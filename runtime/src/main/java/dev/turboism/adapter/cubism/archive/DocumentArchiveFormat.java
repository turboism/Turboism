package dev.turboism.adapter.cubism.archive;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Classification and path-mapping rules for standard Cubism document/runtime formats
 * ({@code .cmo3}, {@code .can3}, {@code .moc3}) and Turboism standalone formats
 * ({@code .tcmo3}, {@code .tcan3}, {@code .tmoc3}).
 */
public enum DocumentArchiveFormat {
    /** Standard Cubism model project archive. */
    CMO3(".cmo3", Kind.MODEL, false),
    /** Standard Cubism animation project archive. */
    CAN3(".can3", Kind.ANIMATION, false),
    /** Standard Cubism runtime model binary. */
    MOC3(".moc3", Kind.RUNTIME_MODEL, false),
    /** Turboism standalone model project archive. */
    TCMO3(".tcmo3", Kind.MODEL, true),
    /** Turboism standalone animation project archive. */
    TCAN3(".tcan3", Kind.ANIMATION, true),
    /** Turboism standalone self-contained runtime archive (Form A). */
    TMOC3(".tmoc3", Kind.RUNTIME_MODEL, true);

    /** Logical document category. */
    public enum Kind {
        /** Model authoring document. */
        MODEL,
        /** Animation authoring document. */
        ANIMATION,
        /** Exported runtime model package or binary. */
        RUNTIME_MODEL
    }

    private final String extension;
    private final Kind kind;
    private final boolean standalone;

    DocumentArchiveFormat(final String extension, final Kind kind, final boolean standalone) {
        this.extension = extension;
        this.kind = kind;
        this.standalone = standalone;
    }

    /**
     * Returns the lowercase file extension including the leading dot.
     *
     * @return lowercase extension with leading dot
     */
    public String extension() {
        return extension;
    }

    /**
     * Returns the logical document kind.
     *
     * @return logical document kind
     */
    public Kind kind() {
        return kind;
    }

    /**
     * Returns {@code true} for {@code .tcmo3}, {@code .tcan3}, and {@code .tmoc3}.
     *
     * @return {@code true} when standalone
     */
    public boolean isStandalone() {
        return standalone;
    }

    /**
     * Returns the standalone counterpart format for this format.
     *
     * @return standalone counterpart format
     */
    public DocumentArchiveFormat standaloneEquivalent() {
        return switch (this) {
            case CMO3, TCMO3 -> TCMO3;
            case CAN3, TCAN3 -> TCAN3;
            case MOC3, TMOC3 -> TMOC3;
        };
    }

    /**
     * Returns the standard Cubism counterpart format for this format.
     *
     * @return standard Cubism counterpart format
     */
    public DocumentArchiveFormat standardEquivalent() {
        return switch (this) {
            case CMO3, TCMO3 -> CMO3;
            case CAN3, TCAN3 -> CAN3;
            case MOC3, TMOC3 -> MOC3;
        };
    }

    /**
     * Detects the format of {@code path} from its file name suffix (case-insensitive).
     *
     * @param path candidate file path
     * @return detected format, or empty when unrecognized
     */
    public static Optional<DocumentArchiveFormat> fromPath(final Path path) {
        if (path == null || path.getFileName() == null) {
            return Optional.empty();
        }
        return fromFileName(path.getFileName().toString());
    }

    /**
     * Detects the format of {@code file} from its file name suffix (case-insensitive).
     *
     * @param file candidate file
     * @return detected format, or empty when unrecognized
     */
    public static Optional<DocumentArchiveFormat> fromFile(final File file) {
        if (file == null) {
            return Optional.empty();
        }
        return fromFileName(file.getName());
    }

    /**
     * Detects the format from a file name (case-insensitive).
     *
     * @param fileName candidate file name
     * @return detected format, or empty when unrecognized
     */
    public static Optional<DocumentArchiveFormat> fromFileName(final String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return Optional.empty();
        }
        final String lower = fileName.toLowerCase(Locale.ROOT);
        for (final DocumentArchiveFormat format : values()) {
            if (lower.endsWith(format.extension)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns {@code true} when {@code file} is a standalone model archive ({@code .tcmo3}).
     *
     * @param file candidate file
     * @return {@code true} when {@code file} ends with {@code .tcmo3}
     */
    public static boolean isStandaloneModelFile(final File file) {
        return fromFile(file).filter(format -> format == TCMO3).isPresent();
    }

    /**
     * Returns {@code true} when {@code file} is a standalone animation archive ({@code .tcan3}).
     *
     * @param file candidate file
     * @return {@code true} when {@code file} ends with {@code .tcan3}
     */
    public static boolean isStandaloneAnimationFile(final File file) {
        return fromFile(file).filter(format -> format == TCAN3).isPresent();
    }

    /**
     * Returns {@code true} when {@code file} is a standalone project archive ({@code .tcmo3} or {@code .tcan3}).
     *
     * @param file candidate file
     * @return {@code true} when {@code file} is a standalone project archive
     */
    public static boolean isStandaloneProjectFile(final File file) {
        return fromFile(file)
                .filter(format -> format == TCMO3 || format == TCAN3)
                .isPresent();
    }

    /**
     * Returns {@code true} when {@code path} can be opened as a model or animation project archive.
     *
     * @param path candidate path
     * @return {@code true} when {@code path} is an openable model or animation archive
     */
    public static boolean isOpenableProjectArchive(final Path path) {
        return fromPath(path)
                .filter(format -> format.kind() == Kind.MODEL || format.kind() == Kind.ANIMATION)
                .isPresent();
    }

    /**
     * Resolves the effective target save/export path for {@code requestedPath} given the
     * {@code useStandaloneFormat} setting.
     *
     * <p>When {@code useStandaloneFormat} is {@code true}, {@code .cmo3} maps to {@code .tcmo3},
     * {@code .can3} maps to {@code .tcan3}, and {@code .moc3} maps to {@code .tmoc3}. When
     * {@code false}, {@code requestedPath} is returned unchanged so standard formats stay untouched
     * and existing standalone files retain their path.</p>
     *
     * @param requestedPath requested output path
     * @param useStandaloneFormat whether Turboism standalone format is enabled
     * @return resolved output path
     */
    public static Path resolveSavePath(final Path requestedPath, final boolean useStandaloneFormat) {
        Objects.requireNonNull(requestedPath, "requestedPath");
        if (!useStandaloneFormat) {
            return requestedPath;
        }
        final Optional<DocumentArchiveFormat> detected = fromPath(requestedPath);
        if (detected.isEmpty() || detected.get().isStandalone()) {
            return requestedPath;
        }
        final DocumentArchiveFormat source = detected.get();
        final DocumentArchiveFormat target = source.standaloneEquivalent();
        final String fileName = requestedPath.getFileName().toString();
        final String baseName = fileName.substring(0, fileName.length() - source.extension.length());
        final Path parent = requestedPath.getParent();
        final String rewritten = baseName + target.extension;
        return parent == null ? Path.of(rewritten) : parent.resolve(rewritten);
    }
}
