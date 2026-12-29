package dev.turboism.adapter.cubism.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Codec for reading and writing UTF-8 JSON extension entries under {@code turboism/<namespace>.json}
 * across Cubism document archives ({@code .cmo3}, {@code .can3}, {@code .tcmo3}, {@code .tcan3})
 * and Form A self-contained {@code .tmoc3} runtime archives.
 *
 * <p>Native {@code main_xml} and all other Cubism archive entries are preserved verbatim.</p>
 */
public final class HostArchiveExtensionCodec {

    /** Archive tag attached to Turboism extension entries in Cubism {@code ArchiveWriter}. */
    public static final String HOST_ARCHIVE_TAG = "turboism_extension";

    /** Entry path of the embedded {@code .moc3} runtime payload inside a Form A {@code .tmoc3} archive. */
    public static final String TMOC3_RUNTIME_ENTRY = "runtime/model.moc3";

    /** Entry path of the manifest inside a Form A {@code .tmoc3} archive. */
    public static final String TMOC3_MANIFEST_ENTRY = "turboism/manifest.json";

    /** Manifest format identifier for Form A {@code .tmoc3} archives. */
    public static final String TMOC3_MANIFEST_FORMAT = "turboism.tmoc3";

    private static final int TMOC3_SCHEMA_VERSION = 1;
    private static final String FUNCTION2_BINARY = "kotlin.jvm.functions.Function2";
    private static final String ADD_FILE_ENTRY_METHOD_KEY =
            DocumentArchiveHostProfile.ARCHIVE_WRITER_ADD_FILE_ENTRY_METHOD_KEY;
    private static final String PATH_TO_FILE_INFO_MAP_FIELD_KEY =
            DocumentArchiveHostProfile.ARCHIVE_READER_PATH_TO_FILE_INFO_MAP_FIELD_KEY;
    private static final String GET_FILE_BY_FILE_PATH_METHOD_KEY =
            DocumentArchiveHostProfile.ARCHIVE_READER_GET_FILE_BY_FILE_PATH_METHOD_KEY;
    private static final String ARCHIVE_READER_CLOSE_METHOD_KEY =
            DocumentArchiveHostProfile.ARCHIVE_READER_CLOSE_METHOD_KEY;
    private static final StrictZipArchive.Limits DOCUMENT_ARCHIVE_LIMITS =
            new StrictZipArchive.Limits(512L * 1024L * 1024L, 256L * 1024L * 1024L, 1024L * 1024L * 1024L, 8192, 500.0);
    private static final ArchivePathPolicy DOCUMENT_ARCHIVE_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String value = directory && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(value)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_UNSAFE", "Unsafe document archive entry path", name);
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException(
                        "ARCHIVE_PATH_COLLISION", "Conflicting document archive entry path", collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };

    private HostArchiveExtensionCodec() {}

    /**
     * Decoded contents of a Form A self-contained {@code .tmoc3} runtime package.
     *
     * @param moc3Payload raw {@code .moc3} binary payload
     * @param extensions immutable map of validated {@code namespace -> utf8Json}
     */
    public record StandaloneRuntimePackage(byte[] moc3Payload, Map<String, String> extensions) {
        /**
         * Validates fields and makes defensive copies.
         *
         * @param moc3Payload raw {@code .moc3} binary payload
         * @param extensions immutable map of validated {@code namespace -> utf8Json}
         */
        public StandaloneRuntimePackage {
            moc3Payload = Objects.requireNonNull(moc3Payload, "moc3Payload").clone();
            extensions = Map.copyOf(Objects.requireNonNull(extensions, "extensions"));
        }

        /**
         * Returns a defensive copy of the embedded {@code .moc3} binary payload.
         *
         * @return raw {@code .moc3} binary payload copy
         */
        @Override
        public byte[] moc3Payload() {
            return moc3Payload.clone();
        }
    }

    /**
     * Reads all validated {@code turboism/<namespace>.json} entries from a Cubism archive using
     * Cubism's native {@code ArchiveReader} when {@code hostLoader} provides it, or falls back to
     * ZIP reading for standard ZIP-structured archives and standalone {@code .tmoc3} packages.
     *
     * @param archiveFile path to the document or runtime archive
     * @param hostLoader optional Cubism host class loader
     * @return immutable map of validated {@code namespace -> utf8Json}
     * @throws IOException when reading the archive fails
     */
    public static Map<String, String> readExtensions(final Path archiveFile, final ClassLoader hostLoader)
            throws IOException {
        Objects.requireNonNull(archiveFile, "archiveFile");
        if (!Files.isRegularFile(archiveFile)) {
            return Map.of();
        }
        if (DocumentArchiveFormat.fromPath(archiveFile)
                .filter(f -> f == DocumentArchiveFormat.TMOC3)
                .isPresent()) {
            return readStandaloneTmoc3(archiveFile).extensions();
        }
        if (hostLoader != null) {
            final Map<String, String> nativeEntries = tryReadWithHostArchiveReader(archiveFile, hostLoader);
            if (nativeEntries != null) {
                return nativeEntries;
            }
        }
        return readExtensionsFromZipArchive(archiveFile);
    }

    /**
     * Reads {@code turboism/<namespace>.json} entries from a ZIP-structured archive without
     * modifying the archive.
     *
     * @param archiveFile path to the ZIP-structured archive
     * @return immutable map of validated {@code namespace -> utf8Json}
     * @throws IOException when reading the archive fails
     */
    public static Map<String, String> readExtensionsFromZipArchive(final Path archiveFile) throws IOException {
        Objects.requireNonNull(archiveFile, "archiveFile");
        final Map<String, String> result = new LinkedHashMap<>();
        try (StrictZipArchive zip = openStrictArchive(archiveFile)) {
            for (final StrictZipArchive.Entry entry : zip.entries()) {
                if (entry.directory()) {
                    continue;
                }
                final String name = entry.name();
                if (!name.startsWith(DocumentArchiveExtensionService.ENTRY_PREFIX)
                        || name.equals(TMOC3_MANIFEST_ENTRY)) {
                    continue;
                }
                DocumentArchiveExtensionService.validateEntryPath(name);
                final byte[] bytes = readExtensionBytes(zip, entry);
                final String namespace = extractNamespace(name);
                result.put(namespace, new String(bytes, StandardCharsets.UTF_8));
            }
        }
        return Map.copyOf(result);
    }

    /**
     * Checks whether a ZIP-structured archive currently contains any {@code turboism/<namespace>.json}
     * extension entries.
     *
     * @param archiveFile path to the ZIP-structured archive
     * @return {@code true} when at least one extension entry is present
     * @throws IOException when reading the archive fails
     */
    public static boolean hasExtensionEntries(final Path archiveFile) throws IOException {
        Objects.requireNonNull(archiveFile, "archiveFile");
        if (!Files.isRegularFile(archiveFile)) {
            return false;
        }
        try (StrictZipArchive zip = openStrictArchive(archiveFile)) {
            for (final StrictZipArchive.Entry entry : zip.entries()) {
                if (!entry.directory() && isExtensionEntryName(entry.name())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Updates {@code turboism/<namespace>.json} entries inside a ZIP-structured document archive
     * ({@code .cmo3}, {@code .can3}, {@code .tcmo3}, {@code .tcan3}) while preserving every other
     * entry (including {@code main_xml} / {@code main.xml}) byte-for-byte.
     *
     * @param archiveFile path to the archive to update
     * @param entriesByNamespace map of {@code namespace -> utf8Json} entries to embed
     * @throws IOException when rewriting the archive fails
     */
    public static void writeExtensionsToZipArchive(final Path archiveFile, final Map<String, String> entriesByNamespace)
            throws IOException {
        Objects.requireNonNull(archiveFile, "archiveFile");
        Objects.requireNonNull(entriesByNamespace, "entriesByNamespace");
        final Map<String, byte[]> validated = validateEntries(entriesByNamespace);

        final Path parent = archiveFile.toAbsolutePath().normalize().getParent();
        final Path tempFile = Files.createTempFile(parent, "turboism-archive-", ".tmp");
        try {
            try (StrictZipArchive sourceZip = openStrictArchive(archiveFile);
                    ZipOutputStream out =
                            new ZipOutputStream(Files.newOutputStream(tempFile), StandardCharsets.UTF_8)) {
                for (final StrictZipArchive.Entry entry : sourceZip.entries()) {
                    final String name = entry.name();
                    if (isExtensionEntryName(name)) {
                        continue;
                    }
                    final ZipEntry copy = new ZipEntry(name);
                    out.putNextEntry(copy);
                    if (!entry.directory()) {
                        try {
                            sourceZip.consume(entry, out);
                        } catch (final IOException failure) {
                            throw failure;
                        } catch (final Exception failure) {
                            throw new IOException("Failed to copy archive entry: " + name, failure);
                        }
                    }
                    out.closeEntry();
                }
                for (final Map.Entry<String, byte[]> ext : validated.entrySet()) {
                    final ZipEntry extEntry = new ZipEntry(ext.getKey());
                    out.putNextEntry(extEntry);
                    out.write(ext.getValue());
                    out.closeEntry();
                }
            }
            DurableFile.at(archiveFile).adopt(tempFile);
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(tempFile);
            throw failure;
        }
    }

    /**
     * Writes a Form A self-contained {@code .tmoc3} runtime archive containing the {@code .moc3}
     * runtime binary under {@value #TMOC3_RUNTIME_ENTRY}, a manifest under
     * {@value #TMOC3_MANIFEST_ENTRY}, and any validated {@code turboism/<namespace>.json} entries.
     *
     * @param targetFile destination {@code .tmoc3} file path
     * @param moc3Payload raw {@code .moc3} runtime bytes
     * @param entriesByNamespace map of {@code namespace -> utf8Json} entries to embed
     * @throws IOException when writing the archive fails
     */
    public static void writeStandaloneTmoc3(
            final Path targetFile, final byte[] moc3Payload, final Map<String, String> entriesByNamespace)
            throws IOException {
        Objects.requireNonNull(targetFile, "targetFile");
        Objects.requireNonNull(moc3Payload, "moc3Payload");
        Objects.requireNonNull(entriesByNamespace, "entriesByNamespace");
        final Map<String, byte[]> validated = validateEntries(entriesByNamespace);

        final Path absolute = targetFile.toAbsolutePath().normalize();
        final Path parent = absolute.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final Path tempFile = Files.createTempFile(parent, "turboism-tmoc3-", ".tmp");
        try {
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tempFile), StandardCharsets.UTF_8)) {
                out.putNextEntry(new ZipEntry(TMOC3_RUNTIME_ENTRY));
                out.write(moc3Payload);
                out.closeEntry();

                final byte[] manifestBytes = buildTmoc3Manifest(new ArrayList<>(validated.keySet()));
                out.putNextEntry(new ZipEntry(TMOC3_MANIFEST_ENTRY));
                out.write(manifestBytes);
                out.closeEntry();

                for (final Map.Entry<String, byte[]> ext : validated.entrySet()) {
                    out.putNextEntry(new ZipEntry(ext.getKey()));
                    out.write(ext.getValue());
                    out.closeEntry();
                }
            }
            DurableFile.at(absolute).adopt(tempFile);
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(tempFile);
            throw failure;
        }
    }

    /**
     * Reads and validates a Form A self-contained {@code .tmoc3} runtime archive.
     *
     * @param tmoc3File path to the {@code .tmoc3} archive
     * @return decoded runtime binary payload and validated {@code turboism/<namespace>.json} entries
     * @throws IOException when the archive is malformed, missing {@value #TMOC3_RUNTIME_ENTRY}, or unreadable
     */
    public static StandaloneRuntimePackage readStandaloneTmoc3(final Path tmoc3File) throws IOException {
        Objects.requireNonNull(tmoc3File, "tmoc3File");
        byte[] moc3Payload = null;
        final Map<String, String> extensions = new LinkedHashMap<>();
        try (StrictZipArchive zip = openStrictArchive(tmoc3File)) {
            final StrictZipArchive.Entry manifestEntry = zip.entry(TMOC3_MANIFEST_ENTRY);
            if (manifestEntry != null) {
                final byte[] manifestBytes = readExtensionBytes(zip, manifestEntry);
                try (InputStream in = new ByteArrayInputStream(manifestBytes)) {
                    final JsonNode manifest = RuntimeJson.standard().readTree(in);
                    final String format = manifest.path("format").asText("");
                    if (!TMOC3_MANIFEST_FORMAT.equals(format)) {
                        throw new IOException("Unsupported .tmoc3 manifest format: " + format);
                    }
                }
            }
            for (final StrictZipArchive.Entry entry : zip.entries()) {
                if (entry.directory()) {
                    continue;
                }
                final String name = entry.name();
                if (TMOC3_RUNTIME_ENTRY.equals(name)) {
                    try {
                        moc3Payload = zip.readBytes(entry);
                    } catch (final IOException failure) {
                        throw failure;
                    } catch (final Exception failure) {
                        throw new IOException("Failed to read .tmoc3 runtime payload: " + name, failure);
                    }
                } else if (name.startsWith(DocumentArchiveExtensionService.ENTRY_PREFIX)
                        && !TMOC3_MANIFEST_ENTRY.equals(name)) {
                    DocumentArchiveExtensionService.validateEntryPath(name);
                    final byte[] bytes = readExtensionBytes(zip, entry);
                    extensions.put(extractNamespace(name), new String(bytes, StandardCharsets.UTF_8));
                }
            }
        }
        if (moc3Payload == null) {
            throw new IOException("Standalone .tmoc3 archive is missing required entry: " + TMOC3_RUNTIME_ENTRY);
        }
        return new StandaloneRuntimePackage(moc3Payload, extensions);
    }

    /**
     * Appends validated {@code turboism/<namespace>.json} entries to a live Cubism
     * {@code com.live2d.serialize.archiver.ArchiveWriter} without touching {@code main_xml}.
     *
     * @param archiveWriter live host {@code ArchiveWriter} instance
     * @param entriesByNamespace map of {@code namespace -> utf8Json} entries to append
     * @return number of extension entries appended
     */
    public static int appendEntriesToHostArchiveWriter(
            final Object archiveWriter, final Map<String, String> entriesByNamespace) {
        Objects.requireNonNull(archiveWriter, "archiveWriter");
        Objects.requireNonNull(entriesByNamespace, "entriesByNamespace");
        if (entriesByNamespace.isEmpty()) {
            return 0;
        }
        final Map<String, byte[]> validated = validateEntries(entriesByNamespace);
        try {
            final Class<?> writerClass = archiveWriter.getClass();
            final ClassLoader loader = writerClass.getClassLoader();
            final String compressOptionBinary = TargetClassTable.uniqueValue(
                            DocumentArchiveHostProfile.TABLE, DocumentArchiveHostProfile.COMPRESS_OPTION_CLASS_KEY)
                    .replace('/', '.');
            final Class<?> compressOptionClass = HostClassCache.load(loader, compressOptionBinary);
            final Object compressOption = resolveCompressOption(compressOptionClass);
            final Class<?> function2Class = HostClassCache.load(loader, FUNCTION2_BINARY);
            final String addFileEntryMethodName =
                    TargetClassTable.uniqueValue(DocumentArchiveHostProfile.TABLE, ADD_FILE_ENTRY_METHOD_KEY);
            final Method addFileEntry = HostHandleBinder.publicMethod(
                    writerClass,
                    addFileEntryMethodName,
                    String.class,
                    String.class,
                    compressOptionClass,
                    function2Class);
            int written = 0;
            for (final Map.Entry<String, byte[]> entry : validated.entrySet()) {
                final byte[] payload = entry.getValue();
                final Object callback = java.lang.reflect.Proxy.newProxyInstance(
                        loader, new Class<?>[] {function2Class}, (proxy, method, args) -> {
                            if ("invoke".equals(method.getName()) && args != null && args.length >= 2) {
                                if (args[1] instanceof OutputStream outputStream) {
                                    outputStream.write(payload);
                                }
                                return null;
                            }
                            return null;
                        });
                HostHandleBinder.invokeMethod(
                        addFileEntry, archiveWriter, entry.getKey(), HOST_ARCHIVE_TAG, compressOption, callback);
                written++;
            }
            return written;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to append Turboism entries to Cubism ArchiveWriter", failure);
        }
    }

    private static Map<String, String> tryReadWithHostArchiveReader(
            final Path archiveFile, final ClassLoader hostLoader) throws IOException {
        final Class<?> readerClass;
        try {
            final String archiveReaderBinary = TargetClassTable.uniqueValue(
                            DocumentArchiveHostProfile.TABLE, DocumentArchiveHostProfile.ARCHIVE_READER_CLASS_KEY)
                    .replace('/', '.');
            readerClass = HostClassCache.load(hostLoader, archiveReaderBinary);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
        Object reader = null;
        try {
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(readerClass, File.class);
            reader = HostHandleBinder.newInstance(ctor, archiveFile.toFile());
            final String mapFieldName =
                    TargetClassTable.uniqueValue(DocumentArchiveHostProfile.TABLE, PATH_TO_FILE_INFO_MAP_FIELD_KEY);
            final Object rawMap = HostHandleBinder.readField(reader, mapFieldName);
            if (!(rawMap instanceof Map<?, ?> entries)) {
                return Map.of();
            }
            final String getFileMethodName =
                    TargetClassTable.uniqueValue(DocumentArchiveHostProfile.TABLE, GET_FILE_BY_FILE_PATH_METHOD_KEY);
            final Method getFileByFilePath =
                    HostHandleBinder.publicMethod(readerClass, getFileMethodName, String.class);
            final Map<String, String> result = new LinkedHashMap<>();
            for (final Object key : entries.keySet()) {
                if (!(key instanceof String entryPath) || !isExtensionEntryName(entryPath)) {
                    continue;
                }
                DocumentArchiveExtensionService.validateEntryPath(entryPath);
                final Object rawBytes = HostHandleBinder.invokeMethod(getFileByFilePath, reader, entryPath);
                if (rawBytes instanceof byte[] bytes) {
                    if (bytes.length > DocumentArchiveExtensionService.MAX_ENTRY_BYTES) {
                        throw new IllegalArgumentException("Archive extension entry exceeds maximum size of "
                                + DocumentArchiveExtensionService.MAX_ENTRY_BYTES + " bytes: " + entryPath);
                    }
                    result.put(extractNamespace(entryPath), new String(bytes, StandardCharsets.UTF_8));
                }
            }
            return Map.copyOf(result);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Failed to read Turboism extensions via Cubism ArchiveReader", failure);
        } finally {
            if (reader != null) {
                final String closeMethodName =
                        TargetClassTable.uniqueValue(DocumentArchiveHostProfile.TABLE, ARCHIVE_READER_CLOSE_METHOD_KEY);
                HostHandleBinder.tryInvokeZeroArg(reader, closeMethodName);
            }
        }
    }

    private static Object resolveCompressOption(final Class<?> compressOptionClass) {
        final Object[] constants = compressOptionClass.getEnumConstants();
        if (constants == null || constants.length == 0) {
            throw new IllegalStateException("CompressOption enum has no constants");
        }
        for (final Object constant : constants) {
            if ("ZLIB".equals(constant.toString()) || "RAW".equals(constant.toString())) {
                return constant;
            }
        }
        return constants[0];
    }

    private static Map<String, byte[]> validateEntries(final Map<String, String> entriesByNamespace) {
        final Map<String, byte[]> validated = new TreeMap<>();
        for (final Map.Entry<String, String> entry : entriesByNamespace.entrySet()) {
            final String entryPath = DocumentArchiveExtensionService.entryPathForNamespace(entry.getKey());
            final byte[] bytes = DocumentArchiveExtensionService.validatePayloadUtf8(entry.getValue());
            validated.put(entryPath, bytes);
        }
        return validated;
    }

    private static boolean isExtensionEntryName(final String entryName) {
        return entryName != null
                && entryName.startsWith(DocumentArchiveExtensionService.ENTRY_PREFIX)
                && entryName.endsWith(DocumentArchiveExtensionService.ENTRY_SUFFIX)
                && !TMOC3_MANIFEST_ENTRY.equals(entryName);
    }

    private static String extractNamespace(final String entryPath) {
        return entryPath.substring(
                DocumentArchiveExtensionService.ENTRY_PREFIX.length(),
                entryPath.length() - DocumentArchiveExtensionService.ENTRY_SUFFIX.length());
    }

    private static StrictZipArchive openStrictArchive(final Path archiveFile) throws IOException {
        try {
            return StrictZipArchive.open(archiveFile, DOCUMENT_ARCHIVE_LIMITS, DOCUMENT_ARCHIVE_POLICY);
        } catch (final IOException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw new IOException("Failed to open document archive: " + archiveFile, failure);
        }
    }

    private static byte[] readExtensionBytes(final StrictZipArchive zip, final StrictZipArchive.Entry entry)
            throws IOException {
        try {
            return zip.readBytes(entry, DocumentArchiveExtensionService.MAX_ENTRY_BYTES);
        } catch (final IOException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw new IOException("Failed to read archive extension entry: " + entry.name(), failure);
        }
    }

    private static byte[] buildTmoc3Manifest(final List<String> extensionEntries) throws IOException {
        final ObjectNode root = RuntimeJson.standard().createObjectNode();
        root.put("format", TMOC3_MANIFEST_FORMAT);
        root.put("schemaVersion", TMOC3_SCHEMA_VERSION);
        root.put("runtimeEntry", TMOC3_RUNTIME_ENTRY);
        final ArrayNode extensions = root.putArray("extensions");
        for (final String entry : extensionEntries) {
            extensions.add(entry);
        }
        return RuntimeJson.standard().writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
    }
}
