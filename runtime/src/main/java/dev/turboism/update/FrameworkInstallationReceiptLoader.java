package dev.turboism.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.update.apply.FrameworkRuntimeArtifact;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.swing.SwingUtilities;

/** Read-only historical receipt authentication. No receipt writer or production trust configuration. */
public final class FrameworkInstallationReceiptLoader {
    static final String FORMAT = "turboism-installed-receipt-v1";
    static final String LAYOUT = "windows-standard-zip";
    static final Path STATE = Path.of("state/runtime/update");
    private static final String AGENT_JAR_NAME = "turboism-agent.jar";
    private static final String VERSION_RESOURCE_ENTRY = "META-INF/turboism/framework-version.properties";
    private static final int MAX_VERSION_PROPERTIES_BYTES = 8 * 1024;
    /**
     * Fixed location of the active signed receipt documents. The index names no digest, so the
     * documents are found without a directory scan or a second copy of their own hash.
     */
    static final Path CURRENT_RECEIPT = Path.of("receipts/current");
    /** Fields this build writes. The manifest digest is derived from the immutable documents. */
    private static final Set<String> CURRENT_INDEX_FIELDS = Set.of("format", "schemaVersion", "layout", "rootIdentity");
    /** Fields a released index carries; the retired digest names the document directory it already used. */
    private static final Set<String> LEGACY_INDEX_FIELDS =
            Set.of("format", "schemaVersion", "layout", "manifestSha256", "rootIdentity");

    private final FrameworkInstallationFiles.Factory fileFactory;
    private final Path root;
    private final UpdateManifestVerifier verifier;
    private final Supplier<FrameworkBuildInfo> loaded;
    private final Supplier<Path> loadedArtifact;

    private FrameworkInstallationReceiptLoader() {
        fileFactory = FrameworkInstallationFiles::system;
        root = null;
        verifier = null;
        loaded = FrameworkBuildInfo::current;
        loadedArtifact = () -> null;
    }

    /**
     * Default until the trusted installer, keyring and Windows file layer are deployed.
     *
     * @return the disabled
     */
    public static FrameworkInstallationReceiptLoader disabled() {
        return new FrameworkInstallationReceiptLoader();
    }

    /** Trusted configuration seam; never populated from feed, local index or installed-build.json. */
    FrameworkInstallationReceiptLoader(final Path root, final UpdateManifestVerifier verifier) {
        this(root, verifier, FrameworkBuildInfo::current, FrameworkInstallationReceiptLoader::runtimeArtifact);
    }

    FrameworkInstallationReceiptLoader(
            final Path root, final UpdateManifestVerifier verifier, final Supplier<FrameworkBuildInfo> loaded) {
        this(root, verifier, loaded, () -> root.toAbsolutePath().normalize().resolve("turboism-agent.jar"));
    }

    FrameworkInstallationReceiptLoader(
            final Path root,
            final UpdateManifestVerifier verifier,
            final Supplier<FrameworkBuildInfo> loaded,
            final Supplier<Path> loadedArtifact) {
        this(root, verifier, loaded, loadedArtifact, FrameworkInstallationFiles::system);
    }

    /** Explicit validation seam only. No deployed Windows native library trust configuration. */
    FrameworkInstallationReceiptLoader(
            final Path root,
            final UpdateManifestVerifier verifier,
            final Supplier<FrameworkBuildInfo> loaded,
            final Supplier<Path> loadedArtifact,
            final FrameworkInstallationFiles.Factory fileFactory) {
        this.fileFactory = Objects.requireNonNull(fileFactory, "fileFactory");
        this.loadedArtifact = Objects.requireNonNull(loadedArtifact, "loadedArtifact");
        this.root = root.toAbsolutePath().normalize();
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.loaded = Objects.requireNonNull(loaded, "loaded");
    }

    /**
     * Performs IO and full old-file hashes on the caller's worker. Never scans for ownership.
     *
     * @return the load
     * @throws InterruptedException if interrupted while loading
     * @throws UpdateManifestVerifier.UpdateManifestVerificationException if receipt verification fails
     * @throws IOException if an I/O error occurs
     */
    public Evidence load()
            throws IOException, InterruptedException, UpdateManifestVerifier.UpdateManifestVerificationException {
        if (root == null)
            throw new IOException("Trusted installation receipt configuration is unavailable; use full install");
        if (SwingUtilities.isEventDispatchThread()) throw new IOException("Receipt IO cannot run on EDT");
        if (!root.resolve("turboism-agent.jar").equals(loadedArtifact.get())) {
            throw new IOException("Loaded runtime artifact is outside the configured standard ZIP installation");
        }
        final FrameworkBuildInfo info = loaded.get();
        if (isUnnumberedLocal(info)) {
            try (FrameworkInstallationFiles files = fileFactory.open(root)) {
                return loadLocal(files, info);
            }
        }
        if (!info.buildKind().equals("ci")
                || info.dirty()
                || info.buildNumber().isEmpty()
                || info.channel() == FrameworkBuildInfo.Channel.UNKNOWN
                || !info.sourceRevision().matches("[a-f0-9]{40}")) {
            throw new IOException("Loaded framework has no clean numbered source identity");
        }
        try (FrameworkInstallationFiles files = fileFactory.open(root)) {
            return load(files, info);
        }
    }

    /** Cold helper verification: identity comes from the authenticated old receipt, not installed-build.json.
     * This is not an observation of a running JVM; only the external helper may use it for ownership checks. */
    static Evidence loadForHelper(final Path root, final UpdateManifestVerifier verifier)
            throws IOException, InterruptedException, UpdateManifestVerifier.UpdateManifestVerificationException {
        final Path normalizedRoot = root.toAbsolutePath().normalize();
        final Optional<FrameworkBuildInfo> localInstalled = readInstalledLocalBuild(normalizedRoot);
        if (localInstalled.isPresent()) {
            final FrameworkBuildInfo info = localInstalled.get();
            final var loader = new FrameworkInstallationReceiptLoader(normalizedRoot, verifier, () -> info);
            try (var files = FrameworkInstallationFiles.system(loader.root)) {
                return loader.loadLocal(files, info);
            }
        }
        final var loader = new FrameworkInstallationReceiptLoader(normalizedRoot, verifier);
        try (var files = FrameworkInstallationFiles.system(loader.root)) {
            return loader.load(files, null);
        }
    }

    /** Reads embedded build metadata from the installed agent JAR when it is an unnumbered local build. */
    private static Optional<FrameworkBuildInfo> readInstalledLocalBuild(final Path root) {
        final Path agent = root.resolve(AGENT_JAR_NAME);
        try {
            final BasicFileAttributes attrs =
                    Files.readAttributes(agent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attrs.isRegularFile() || attrs.isSymbolicLink() || attrs.isOther()) {
                return Optional.empty();
            }
            try (JarFile jar = new JarFile(agent.toFile(), false)) {
                final JarEntry entry = jar.getJarEntry(VERSION_RESOURCE_ENTRY);
                if (entry == null || entry.isDirectory() || entry.getSize() > MAX_VERSION_PROPERTIES_BYTES) {
                    return Optional.empty();
                }
                try (InputStream input = jar.getInputStream(entry)) {
                    final byte[] bytes = input.readNBytes(MAX_VERSION_PROPERTIES_BYTES + 1);
                    if (bytes.length == 0 || bytes.length > MAX_VERSION_PROPERTIES_BYTES) {
                        return Optional.empty();
                    }
                    final Properties properties = new Properties();
                    properties.load(new java.io.ByteArrayInputStream(bytes));
                    final FrameworkBuildInfo info = FrameworkBuildInfo.fromProperties(properties);
                    return isUnnumberedLocal(info) ? Optional.of(info) : Optional.empty();
                }
            }
        } catch (IOException | IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static boolean isUnnumberedLocal(final FrameworkBuildInfo info) {
        return info.isLocalBuild()
                && info.buildNumber().isEmpty()
                && info.channel() != FrameworkBuildInfo.Channel.UNKNOWN;
    }

    private Evidence loadLocal(final FrameworkInstallationFiles files, final FrameworkBuildInfo info)
            throws IOException {
        final String rootIdentity = files.rootIdentity();
        if (!root.resolve("turboism-agent.jar").equals(loadedArtifact.get()) || !info.equals(loaded.get())) {
            throw new IOException("Loaded local installation changed during verification");
        }
        final String binding = FrameworkUpdateTaskStore.hash(("local\n" + rootIdentity + "\n" + info.version() + "\n"
                        + info.channel().wireName())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new Evidence(root, info, Map.of(), binding, null, false);
    }

    private Evidence load(final FrameworkInstallationFiles files, final FrameworkBuildInfo info)
            throws IOException, InterruptedException, UpdateManifestVerifier.UpdateManifestVerificationException {
        final String rootIdentity = files.rootIdentity();
        final Path indexPath = root.resolve(STATE).resolve("installed-receipt.json");
        final byte[] indexBytes;
        try {
            indexBytes = files.document(indexPath, 4096);
        } catch (NoSuchFileException missing) {
            throw (IOException) new IOException("Installation receipt is missing (" + indexPath.getFileName()
                            + "); install the full package to enable self-update")
                    .initCause(missing);
        }
        final JsonNode parsed = UpdateFileSupport.JSON.readTree(UpdateManifest.strictUtf8(indexBytes));
        if (!(parsed instanceof ObjectNode index)
                || !text(index, "format", FORMAT)
                || !text(index, "layout", LAYOUT)
                || !text(index, "rootIdentity", rootIdentity)
                || !index.path("schemaVersion").isIntegralNumber()
                || !index.path("schemaVersion").canConvertToInt()
                || index.path("schemaVersion").intValue() != 1) {
            throw new IOException("Invalid installation receipt index/root binding");
        }
        final String digest = indexDigest(index);
        final Path directory = root.resolve(STATE).resolve("receipts").resolve(digest);
        final byte[] manifestBytes;
        final byte[] envelopeBytes;
        try {
            manifestBytes = files.document(directory.resolve("manifest.json"), UpdateManifest.MAX_MANIFEST_BYTES);
            envelopeBytes =
                    files.document(directory.resolve("manifest.json.sig"), UpdateManifestVerifier.MAX_ENVELOPE_BYTES);
        } catch (NoSuchFileException missing) {
            throw (IOException) new IOException("Signed installation receipt document is missing (" + missing.getFile()
                            + "); install the full package to repair")
                    .initCause(missing);
        }
        if (!digest.equals(CURRENT_RECEIPT.getFileName().toString())
                && !FrameworkUpdateTaskStore.hash(manifestBytes).equals(digest))
            throw new IOException("Receipt document digest mismatch");
        final UpdateManifest manifest = verifier.authenticate(manifestBytes, envelopeBytes);
        final FrameworkBuildInfo identity = info != null
                ? info
                : new FrameworkBuildInfo(
                        manifest.version(),
                        FrameworkBuildInfo.Channel.valueOf(manifest.channel().toUpperCase(java.util.Locale.ROOT)),
                        java.util.OptionalLong.of(manifest.buildNumber()),
                        manifest.sourceRevision(),
                        "ci",
                        false);
        if (!manifest.version().equals(identity.version())
                || !manifest.channel().equals(identity.channel().wireName())
                || manifest.buildNumber() != identity.buildNumber().orElseThrow()
                || !manifest.sourceRevision().equals(identity.sourceRevision())
                || !manifest.targetPlatform().equals("windows-x64")) {
            throw new IOException("Signed receipt differs from loaded framework identity");
        }
        validateLayout(manifest);
        final Map<String, String> hashes = new TreeMap<>();
        long total = 0;
        for (final UpdateManifestEntry entry : manifest.entries()) {
            total += entry.bytes();
            if (total > 1024L * 1024 * 1024) throw new IOException("Receipt expanded size exceeds budget");
            try {
                files.verify(entry);
            } catch (NoSuchFileException missing) {
                throw (IOException) new IOException("Installed framework file is missing (" + entry.relativePath()
                                + "); install the full package to repair")
                        .initCause(missing);
            }
            hashes.put(entry.relativePath(), entry.sha256());
        }
        if (info != null
                        && (!root.resolve("turboism-agent.jar").equals(loadedArtifact.get())
                                || !info.equals(loaded.get()))
                || !rootIdentity.equals(files.rootIdentity())
                || !java.util.Arrays.equals(indexBytes, files.document(indexPath, 4096))
                || !java.util.Arrays.equals(
                        manifestBytes,
                        files.document(directory.resolve("manifest.json"), UpdateManifest.MAX_MANIFEST_BYTES))
                || !java.util.Arrays.equals(
                        envelopeBytes,
                        files.document(
                                directory.resolve("manifest.json.sig"), UpdateManifestVerifier.MAX_ENVELOPE_BYTES))) {
            throw new IOException("Installation receipt changed during verification");
        }
        final String binding =
                FrameworkUpdateTaskStore.hash((rootIdentity + "\n" + FrameworkUpdateTaskStore.hash(indexBytes) + "\n"
                                + digest + "\n" + FrameworkUpdateTaskStore.hash(envelopeBytes))
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new Evidence(root, identity, hashes, binding, directory, true);
    }

    private static Path runtimeArtifact() {
        return FrameworkRuntimeArtifact.resolve();
    }

    /**
     * Resolves the receipt document directory name from the index field set.
     *
     * <p>The index is a closed field set: an unknown field must never be silently tolerated. A
     * released index still carries the retired {@code manifestSha256} field, which always repeated
     * the content address of the documents it pointed at. Such an index keeps reading its own
     * directory, so an installed client upgrades without moving a byte. The digest is never
     * re-derived from the field: the documents are authenticated by the signature either way.</p>
     */
    private static String indexDigest(final ObjectNode index) throws IOException {
        final Set<String> fields = new java.util.HashSet<>();
        index.fieldNames().forEachRemaining(fields::add);
        if (fields.equals(CURRENT_INDEX_FIELDS)) {
            return CURRENT_RECEIPT.getFileName().toString();
        }
        if (fields.equals(LEGACY_INDEX_FIELDS)
                && index.path("manifestSha256").isTextual()
                && dev.turboism.core.io.Sha256.isHex(
                        index.path("manifestSha256").textValue())) {
            return index.path("manifestSha256").textValue();
        }
        throw new IOException("Invalid installation receipt index/root binding");
    }

    private static boolean text(final ObjectNode index, final String field, final String expected) {
        return index.path(field).isTextual()
                && expected.equals(index.path(field).textValue());
    }

    static void validateLayout(final UpdateManifest manifest) throws IOException {
        final Set<String> paths = manifest.entries().stream()
                .map(UpdateManifestEntry::relativePath)
                .collect(java.util.stream.Collectors.toSet());
        if (!paths.containsAll(UpdateManifestEntry.FRAMEWORK_ROOT_FILES)
                || !paths.contains("graal/lib/sdk-" + manifest.version() + ".jar")) {
            throw new IOException("Receipt lacks complete standard ZIP framework layout");
        }
    }

    /** Immutable observation of this verification, never sufficient without a fresh load at use. */
    public static final class Evidence {
        private final Path root;
        private final FrameworkBuildInfo loaded;
        private final Map<String, String> hashes;
        private final String binding;
        private final Path documents;
        private final boolean receipted;

        private Evidence(
                final Path root,
                final FrameworkBuildInfo loaded,
                final Map<String, String> hashes,
                final String binding,
                final Path documents,
                final boolean receipted) {
            this.root = root;
            this.loaded = loaded;
            this.hashes = Map.copyOf(hashes);
            this.binding = binding;
            this.documents = documents;
            this.receipted = receipted;
        }

        Path root() {
            return root;
        }

        /**
         * Directory that holds the authenticated {@code manifest.json} and its envelope. A released
         * installation keeps them in a digest-named directory, so a rollback must restore exactly
         * the directory this evidence was read from.
         */
        Path documents() {
            return documents;
        }

        boolean receipted() {
            return receipted;
        }

        FrameworkBuildInfo loaded() {
            return loaded;
        }

        Map<String, String> hashes() {
            return hashes;
        }

        String binding() {
            return binding;
        }
    }
}
