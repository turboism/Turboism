package dev.turboism.adapter.cubism.archive;

import dev.turboism.adapter.cubism.optimization.EquivalentContract;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed host selectors for Cubism document archive extension hooks and standalone format
 * recognition across Cubism Editor 5.0.00 through 5.3.05.
 */
public record DocumentArchiveHostProfile(
        String editorVersion,
        String uuSerializeClass,
        String archiveReaderClass,
        String archiveWriterClass,
        String formatCheckOwner)
        implements EquivalentContract<DocumentArchiveHostProfile> {

    /** Startup policy kill-switch identifier for document archive extension hooks. */
    public static final String HOOK_ID = "cubism.document.archive-extension";

    /** Resource table name for document archive extension host mappings. */
    static final String TABLE = "document-archive-extension";

    private static final String FORMAT_CHECK_OWNER_KEY = "formatCheckOwner";
    private static final String FORMAT_CHECK_PROJECT_METHOD_KEY = "formatCheckProjectMethod";
    private static final String FORMAT_CHECK_MODEL_METHOD_KEY = "formatCheckModelMethod";
    private static final String FORMAT_CHECK_ANIMATION_METHOD_KEY = "formatCheckAnimationMethod";
    private static final String UU_SERIALIZE_OWNER_KEY = "uuSerializeOwner";
    private static final String UU_SERIALIZE_TO_FILE_METHOD_KEY = "uuSerializeToFileMethod";
    private static final String ARCHIVE_WRITER_OWNER_KEY = "archiveWriterOwner";
    private static final String ARCHIVE_WRITER_WRITE_METHOD_KEY = "archiveWriterWriteMethod";
    private static final String ARCHIVE_WRITER_VERIFY_AFTER_WRITE_METHOD_KEY = "archiveWriterVerifyAfterWriteMethod";
    private static final String ARCHIVE_READER_GET_FILE_METHOD_KEY = "archiveReaderGetFileByFilePathMethod";
    private static final String ARCHIVE_READER_CLASS = "com/live2d/serialize/archiver/ArchiveReader";
    private static final String FILE_CHECK_DESCRIPTOR = "(Ljava/io/File;Z)Z";
    private static final String SERIALIZE_TO_FILE_DESCRIPTOR = "(Ljava/io/File;Ljava/lang/Object;Z"
            + "Lcom/live2d/serialize/CompressOption;"
            + "Lcom/live2d/graphics/CWritableImage;"
            + "Ljava/util/HashMap;ZI)Z";
    private static final String ARCHIVE_WRITER_WRITE_DESCRIPTOR = "(Ljava/io/File;)V";
    private static final String ARCHIVE_WRITER_VERIFY_DESCRIPTOR = "(Ljava/io/File;)Z";
    private static final String ARCHIVE_READER_GET_FILE_DESCRIPTOR = "(Ljava/lang/String;)[B";

    /**
     * Validates all profile selector fields.
     *
     * @param editorVersion reviewed Cubism Editor version
     * @param uuSerializeClass internal name of {@code UUSerialize}
     * @param archiveReaderClass internal name of {@code ArchiveReader}
     * @param archiveWriterClass internal name of {@code ArchiveWriter}
     * @param formatCheckOwner internal name of the host file-format checker class
     */
    public DocumentArchiveHostProfile {
        Objects.requireNonNull(editorVersion, "editorVersion");
        Objects.requireNonNull(uuSerializeClass, "uuSerializeClass");
        Objects.requireNonNull(archiveReaderClass, "archiveReaderClass");
        Objects.requireNonNull(archiveWriterClass, "archiveWriterClass");
        Objects.requireNonNull(formatCheckOwner, "formatCheckOwner");
    }

    @Override
    public boolean sameContract(final DocumentArchiveHostProfile other) {
        return other != null
                && uuSerializeClass.equals(other.uuSerializeClass)
                && archiveReaderClass.equals(other.archiveReaderClass)
                && archiveWriterClass.equals(other.archiveWriterClass)
                && formatCheckOwner.equals(other.formatCheckOwner);
    }

    /**
     * Returns the reviewed profile for a reviewed Cubism Editor version.
     *
     * @param version Cubism Editor version string
     * @return matching host profile, or empty when unreviewed
     */
    public static Optional<DocumentArchiveHostProfile> forReviewedVersion(final String version) {
        Objects.requireNonNull(version, "version");
        if (!TargetClassTable.load(TABLE).containsKey(version)) {
            return Optional.empty();
        }
        return Optional.of(new DocumentArchiveHostProfile(
                version,
                TargetClassTable.value(TABLE, version, UU_SERIALIZE_OWNER_KEY),
                ARCHIVE_READER_CLASS,
                TargetClassTable.value(TABLE, version, ARCHIVE_WRITER_OWNER_KEY),
                TargetClassTable.value(TABLE, version, FORMAT_CHECK_OWNER_KEY)));
    }

    /**
     * Returns the reviewed profile for a verified Cubism host artifact digest.
     *
     * @param artifact host artifact digest
     * @return matching host profile, or empty when unreviewed
     */
    public static Optional<DocumentArchiveHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(DocumentArchiveHostProfile::forReviewedVersion);
    }

    /**
     * Returns the internal names of all host classes transformed by the document archive hooks.
     *
     * @return immutable list of target internal class names
     */
    public List<String> targetClasses() {
        return List.of(formatCheckOwner, uuSerializeClass);
    }

    /**
     * Returns the descriptor for the host file format check methods ({@code a}, {@code b}, {@code c}).
     *
     * @return JVM method descriptor
     */
    public String formatCheckDescriptor() {
        return FILE_CHECK_DESCRIPTOR;
    }

    /**
     * Returns the externalized host method name for project file checks ({@code .cmo3}/{@code .can3}).
     *
     * @return host method name
     */
    public String formatCheckProjectMethod() {
        return TargetClassTable.value(TABLE, editorVersion, FORMAT_CHECK_PROJECT_METHOD_KEY);
    }

    /**
     * Returns the externalized host method name for model file checks ({@code .cmo3}).
     *
     * @return host method name
     */
    public String formatCheckModelMethod() {
        return TargetClassTable.value(TABLE, editorVersion, FORMAT_CHECK_MODEL_METHOD_KEY);
    }

    /**
     * Returns the externalized host method name for animation file checks ({@code .can3}).
     *
     * @return host method name
     */
    public String formatCheckAnimationMethod() {
        return TargetClassTable.value(TABLE, editorVersion, FORMAT_CHECK_ANIMATION_METHOD_KEY);
    }

    /**
     * Returns the externalized host method name for {@code UUSerialize.serializeToFile}.
     *
     * @return host method name
     */
    public String uuSerializeToFileMethod() {
        return TargetClassTable.value(TABLE, editorVersion, UU_SERIALIZE_TO_FILE_METHOD_KEY);
    }

    /**
     * Returns the JVM descriptor for {@code UUSerialize.serializeToFile}.
     *
     * @return JVM method descriptor
     */
    public String uuSerializeToFileDescriptor() {
        return SERIALIZE_TO_FILE_DESCRIPTOR;
    }

    /**
     * Returns the externalized host method name for {@code ArchiveWriter.write}.
     *
     * @return host method name
     */
    public String archiveWriterWriteMethod() {
        return TargetClassTable.value(TABLE, editorVersion, ARCHIVE_WRITER_WRITE_METHOD_KEY);
    }

    /**
     * Returns the JVM descriptor for {@code ArchiveWriter.write}.
     *
     * @return JVM method descriptor
     */
    public String archiveWriterWriteDescriptor() {
        return ARCHIVE_WRITER_WRITE_DESCRIPTOR;
    }

    /**
     * Returns the externalized host method name for {@code ArchiveWriter.verifyAfterWrite}.
     *
     * @return host method name
     */
    public String archiveWriterVerifyAfterWriteMethod() {
        return TargetClassTable.value(TABLE, editorVersion, ARCHIVE_WRITER_VERIFY_AFTER_WRITE_METHOD_KEY);
    }

    /**
     * Returns the exact required host methods verified against Cubism Editor JARs.
     *
     * @return list of required method signature specifications
     */
    public List<ReviewedHostContract.MethodSignatureSpec> requiredMethods() {
        return List.of(
                new ReviewedHostContract.MethodSignatureSpec(
                        formatCheckOwner, formatCheckProjectMethod(), FILE_CHECK_DESCRIPTOR),
                new ReviewedHostContract.MethodSignatureSpec(
                        formatCheckOwner, formatCheckModelMethod(), FILE_CHECK_DESCRIPTOR),
                new ReviewedHostContract.MethodSignatureSpec(
                        formatCheckOwner, formatCheckAnimationMethod(), FILE_CHECK_DESCRIPTOR),
                new ReviewedHostContract.MethodSignatureSpec(
                        uuSerializeClass, uuSerializeToFileMethod(), SERIALIZE_TO_FILE_DESCRIPTOR),
                new ReviewedHostContract.MethodSignatureSpec(
                        archiveReaderClass,
                        TargetClassTable.value(TABLE, editorVersion, ARCHIVE_READER_GET_FILE_METHOD_KEY),
                        ARCHIVE_READER_GET_FILE_DESCRIPTOR),
                new ReviewedHostContract.MethodSignatureSpec(
                        archiveWriterClass, archiveWriterWriteMethod(), ARCHIVE_WRITER_WRITE_DESCRIPTOR),
                new ReviewedHostContract.MethodSignatureSpec(
                        archiveWriterClass, archiveWriterVerifyAfterWriteMethod(), ARCHIVE_WRITER_VERIFY_DESCRIPTOR));
    }
}
