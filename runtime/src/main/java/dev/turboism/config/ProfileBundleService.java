package dev.turboism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports, validates, previews, and atomically imports portable Turboism profile bundles
 * in versioned ZIP or single-file JSON format.
 *
 * <p>Machine-local paths ({@code worktreeId}, {@code pluginDirs}, {@code launcher.graalVmPath}),
 * runtime directories ({@code state/}, {@code cache/}, {@code logs/}, {@code plugins/}),
 * symlinks, and secret credentials (such as {@code mcp.token} or secret JSON/properties keys)
 * are strictly excluded during both export and import.</p>
 */
public final class ProfileBundleService {

    /** Validation error code: input file or archive entry is a symlink. */
    public static final String ERROR_SYMLINK = "PROFILE_SYMLINK_REJECTED";
    /** Validation error code: input file or uncompressed archive exceeds size bounds. */
    public static final String ERROR_TOO_LARGE = "PROFILE_TOO_LARGE";
    /** Validation error code: archive contains too many entries. */
    public static final String ERROR_TOO_MANY_ENTRIES = "PROFILE_TOO_MANY_ENTRIES";
    /** Validation error code: archive entry escapes virtual root or contains illegal segments. */
    public static final String ERROR_PATH_TRAVERSAL = "PROFILE_PATH_TRAVERSAL";
    /** Validation error code: format identifier or schema version is missing or unsupported. */
    public static final String ERROR_UNSUPPORTED_SCHEMA = "PROFILE_UNSUPPORTED_SCHEMA";
    /** Validation error code: JSON/ZIP syntax or structure is malformed. */
    public static final String ERROR_MALFORMED = "PROFILE_MALFORMED";
    /** Validation error code: runtime config fields failed strict schema validation. */
    public static final String ERROR_INVALID_CONFIG = "PROFILE_INVALID_CONFIG";

    /** Maximum accepted bundle file size or total uncompressed archive bytes (2 MiB). */
    public static final long MAX_TOTAL_BYTES = 2L * 1024L * 1024L;
    /** Maximum accepted individual plugin config/data file size (64 KiB). */
    public static final long MAX_PLUGIN_FILE_BYTES = 64L * 1024L;
    /** Maximum accepted ZIP archive entry count. */
    public static final int MAX_ZIP_ENTRIES = 256;
    /** Maximum allowlisted plugin files exported or imported in one bundle. */
    public static final int MAX_PLUGIN_FILES = 128;

    private static final String ZIP_MANIFEST_ENTRY = "profile.json";
    private static final String ZIP_PLUGIN_FILES_PREFIX = "plugin-files/";
    private static final String RUNTIME_SUBDIR = "runtime";
    private static final int ZIP_LOCAL_HEADER_MAGIC = 0x04034b50;
    private static final int ZIP_CENTRAL_HEADER_SIGNATURE = 0x02014b50;
    private static final int UNIX_FILE_TYPE_MASK = 0170000;
    private static final int UNIX_SYMLINK_MODE = 0120000;
    private static final double MAX_COMPRESSION_RATIO = 200.0;
    private static final StrictZipArchive.Limits PROFILE_ARCHIVE_LIMITS = new StrictZipArchive.Limits(
            MAX_TOTAL_BYTES, MAX_TOTAL_BYTES, MAX_TOTAL_BYTES, MAX_ZIP_ENTRIES, MAX_COMPRESSION_RATIO);
    private static final ArchivePathPolicy PROFILE_ARCHIVE_PATH_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String value = directory && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(value)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_UNSAFE", "Unsafe ZIP entry path: " + name, name);
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException(
                        "ARCHIVE_PATH_COLLISION", "Conflicting ZIP entry path: " + collision, collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };
    private static final Pattern PLUGIN_ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,127}");

    private static final Set<String> ALLOWLISTED_EXTENSIONS =
            Set.of(".json", ".properties", ".toml", ".yaml", ".yml", ".txt", ".cfg", ".conf");

    private static final Set<String> SECRET_FILE_EXTENSIONS =
            Set.of(".token", ".key", ".pem", ".p12", ".jks", ".keystore", ".secret", ".pfx", ".crt");

    private static final List<String> SECRET_NAME_TOKENS = List.of(
            "token",
            "bearer",
            "secret",
            "password",
            "passwd",
            "apikey",
            "api-key",
            "api_key",
            "accesskey",
            "access_key",
            "privatekey",
            "private_key",
            "authorization",
            "authheader",
            "credential",
            "cookie",
            "sessionid",
            "session_id");

    private static final Set<String> HIGH_RISK_KEY_NAMES = Set.of(
            "customcommand",
            "custom_command",
            "custom-command",
            "proxyaddress",
            "proxy_address",
            "proxy-address",
            "proxyurl",
            "proxy_url",
            "proxy-url",
            "applicationpath",
            "application_path",
            "application-path",
            "application",
            "executable",
            "executablepath",
            "executable_path",
            "executable-path",
            "verify.tls",
            "verify_tls",
            "verify-tls",
            "verifytls",
            "url",
            "endpoint",
            "remoteurl",
            "remote_url",
            "remote-url");

    private static final Set<String> EXCLUDED_ROOT_CONFIG_KEYS = Set.of(
            RuntimeConfigKeys.FORMAT_FIELD,
            RuntimeConfigKeys.SCHEMA_VERSION_FIELD,
            RuntimeConfigKeys.WORKTREE_ID,
            RuntimeConfigKeys.PLUGIN_DIRS,
            RuntimeConfigKeys.GUIDE,
            RuntimeConfigKeys.DIAGNOSTICS);

    private static final Set<String> IMMEDIATE_RUNTIME_KEYS =
            Set.of(RuntimeConfigKeys.LOG_LEVEL, RuntimeConfigKeys.MAX_LOG_STORAGE_MIB);

    private static final ObjectMapper JSON = RuntimeJson.strict();
    private static final RuntimeConfigValidator CONFIG_VALIDATOR = new RuntimeConfigValidator();
    private static final WriteOptions ATOMIC_PREFERRED =
            WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED);

    private final Path home;
    private final RuntimeConfigRepository configRepository;
    private final PortablePluginConfigRegistry portableRegistry;

    private record ReadResult(ProfileBundle bundle, List<ProfileBundle.SkippedPluginEntry> skippedEntries) {}

    /** Callback used to persist validated keybinding deltas atomically during import. */
    @FunctionalInterface
    public interface KeybindingCommitter {
        /**
         * Persists the imported keybinding delta.
         *
         * @param delta validated keybinding delta
         * @throws IOException when persistence fails
         */
        void commit(ProfileBundle.KeybindingDelta delta) throws IOException;
    }

    /**
     * Creates a profile bundle service rooted at {@code turboismHome}.
     *
     * @param turboismHome Turboism home directory
     * @param diagnostic sink for runtime config diagnostics
     */
    public ProfileBundleService(final Path turboismHome, final Consumer<String> diagnostic) {
        this(
                turboismHome,
                new RuntimeConfigRepository(turboismHome, diagnostic),
                PortablePluginConfigRegistry.shared());
    }

    /**
     * Creates a profile bundle service backed by an existing {@link RuntimeConfigRepository}.
     *
     * @param turboismHome Turboism home directory
     * @param configRepository canonical global config repository
     */
    public ProfileBundleService(final Path turboismHome, final RuntimeConfigRepository configRepository) {
        this(turboismHome, configRepository, PortablePluginConfigRegistry.shared());
    }

    /**
     * Creates a profile bundle service with an explicit {@link PortablePluginConfigRegistry}.
     *
     * @param turboismHome Turboism home directory
     * @param configRepository canonical global config repository
     * @param portableRegistry registry of explicitly declared portable plugin config contracts
     */
    public ProfileBundleService(
            final Path turboismHome,
            final RuntimeConfigRepository configRepository,
            final PortablePluginConfigRegistry portableRegistry) {
        this.home = ConfinedPaths.normalize(Objects.requireNonNull(turboismHome, "turboismHome"));
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository");
        this.portableRegistry = Objects.requireNonNull(portableRegistry, "portableRegistry");
    }

    /**
     * Builds an in-memory portable {@link ProfileBundle} from current runtime config,
     * keybinding deltas, and allowlisted non-secret plugin config/data files.
     *
     * @param keybindings current user keybinding deltas
     * @return sanitized portable profile bundle
     * @throws IOException when reading plugin config/data files fails
     */
    public ProfileBundle buildBundle(final ProfileBundle.KeybindingDelta keybindings) throws IOException {
        final ObjectNode fullConfig = configRepository.read();
        final ObjectNode portableConfig = extractPortableConfig(fullConfig);
        final List<String> disabledPlugins = extractSortedDisabledPlugins(portableConfig);
        final Map<String, String> pluginFiles = collectAllowlistedPluginFiles();
        return new ProfileBundle(
                ProfileBundle.FORMAT,
                ProfileBundle.SCHEMA_VERSION,
                portableConfig,
                keybindings == null ? ProfileBundle.KeybindingDelta.empty() : keybindings,
                disabledPlugins,
                pluginFiles);
    }

    /**
     * Exports the current portable profile to a versioned ZIP archive atomically.
     *
     * @param destination target ZIP file path
     * @param keybindings current user keybinding deltas
     * @return exported bundle snapshot
     * @throws IOException when writing the archive fails
     */
    public ProfileBundle exportToZip(final Path destination, final ProfileBundle.KeybindingDelta keybindings)
            throws IOException {
        Objects.requireNonNull(destination, "destination");
        final ProfileBundle bundle = buildBundle(keybindings);
        final Path target = destination.toAbsolutePath().normalize();
        rejectSymlinkTarget(target);
        final Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final ObjectNode manifest = serializeManifest(bundle, false);
        final byte[] manifestBytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest);
        DurableFile.at(target).withOptions(ATOMIC_PREFERRED).replaceStreaming(out -> {
            try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
                final ZipEntry manifestEntry = new ZipEntry(ZIP_MANIFEST_ENTRY);
                zip.putNextEntry(manifestEntry);
                zip.write(manifestBytes);
                zip.closeEntry();

                for (Map.Entry<String, String> fileEntry : new TreeMap<>(bundle.pluginFiles()).entrySet()) {
                    final ZipEntry entry = new ZipEntry(ZIP_PLUGIN_FILES_PREFIX + fileEntry.getKey());
                    zip.putNextEntry(entry);
                    zip.write(fileEntry.getValue().getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
            }
        });
        return bundle;
    }

    /**
     * Exports the current portable profile to a single-file versioned JSON document atomically.
     *
     * @param destination target JSON file path
     * @param keybindings current user keybinding deltas
     * @return exported bundle snapshot
     * @throws IOException when writing the JSON file fails
     */
    public ProfileBundle exportToJson(final Path destination, final ProfileBundle.KeybindingDelta keybindings)
            throws IOException {
        Objects.requireNonNull(destination, "destination");
        final ProfileBundle bundle = buildBundle(keybindings);
        final Path target = destination.toAbsolutePath().normalize();
        rejectSymlinkTarget(target);
        final Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final ObjectNode manifest = serializeManifest(bundle, true);
        final byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest);
        if (bytes.length > MAX_TOTAL_BYTES) {
            throw new ProfileBundle.ValidationException(
                    ERROR_TOO_LARGE, "Exported profile exceeds maximum size of " + MAX_TOTAL_BYTES + " bytes");
        }
        DurableFile.at(target).withOptions(ATOMIC_PREFERRED).replace(bytes);
        return bundle;
    }

    /**
     * Reads and strictly validates a ZIP or JSON profile bundle without modifying any local files.
     *
     * @param source path to the `.zip` or `.json` bundle
     * @return validated and sanitized profile bundle
     * @throws IOException when reading the file fails
     * @throws ProfileBundle.ValidationException when validation, size, symlink, or path checks fail
     */
    public ProfileBundle readBundle(final Path source) throws IOException {
        return readBundleWithDiagnostics(source).bundle();
    }

    private ReadResult readBundleWithDiagnostics(final Path source) throws IOException {
        final Path normalized =
                Objects.requireNonNull(source, "source").toAbsolutePath().normalize();
        if (Files.isSymbolicLink(normalized)) {
            throw new ProfileBundle.ValidationException(ERROR_SYMLINK, "Profile bundle must not be a symlink");
        }
        final BasicFileAttributes attrs =
                Files.readAttributes(normalized, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile()) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "Profile bundle is not a regular file");
        }
        if (attrs.size() > MAX_TOTAL_BYTES) {
            throw new ProfileBundle.ValidationException(
                    ERROR_TOO_LARGE, "Profile bundle exceeds maximum size of " + MAX_TOTAL_BYTES + " bytes");
        }
        final byte[] rawBytes = Files.readAllBytes(normalized);
        if (rawBytes.length > MAX_TOTAL_BYTES) {
            throw new ProfileBundle.ValidationException(
                    ERROR_TOO_LARGE, "Profile bundle exceeds maximum size of " + MAX_TOTAL_BYTES + " bytes");
        }
        final boolean looksLikeZip = isZipHeader(rawBytes)
                || normalized.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
        if (looksLikeZip) {
            return readZipBundle(rawBytes);
        }
        return readJsonBundle(rawBytes);
    }

    /**
     * Validates an incoming profile bundle and computes a non-destructive conflict preview
     * comparing it against current local settings, keybindings, installed plugins, and plugin files.
     *
     * @param source path to the `.zip` or `.json` bundle
     * @param currentKeybindings current local keybinding deltas
     * @param installedPlugins live installed plugin metadata from {@link CorePluginManagement#plugins()}
     * @return non-destructive import preview
     * @throws IOException when reading the bundle or local files fails
     * @throws ProfileBundle.ValidationException when bundle validation fails
     */
    public ProfileBundle.ImportPreview previewImport(
            final Path source,
            final ProfileBundle.KeybindingDelta currentKeybindings,
            final List<CorePluginManagement.PluginInfo> installedPlugins)
            throws IOException {
        final ReadResult readResult = readBundleWithDiagnostics(source);
        final ProfileBundle incoming = readResult.bundle();
        final List<ProfileBundle.SkippedPluginEntry> skippedPluginEntries = readResult.skippedEntries();
        final ProfileBundle.KeybindingDelta localKeybindings =
                currentKeybindings == null ? ProfileBundle.KeybindingDelta.empty() : currentKeybindings;
        final List<CorePluginManagement.PluginInfo> livePlugins =
                installedPlugins == null ? List.of() : List.copyOf(installedPlugins);

        final ObjectNode currentConfig = configRepository.read();
        final ObjectNode mergedConfig =
                mergePortableConfig(currentConfig, incoming.runtimeConfig(), incoming.disabledPlugins());

        // 1. Runtime setting diffs (excluding disabledPlugins, which is shown separately).
        final Map<String, String> currentFlat = flattenPortableSettings(extractPortableConfig(currentConfig));
        final Map<String, String> incomingFlat = flattenPortableSettings(extractPortableConfig(mergedConfig));
        final Set<String> allSettingKeys = new TreeSet<>();
        allSettingKeys.addAll(currentFlat.keySet());
        allSettingKeys.addAll(incomingFlat.keySet());
        final List<ProfileBundle.SettingDiff> settingChanges = new ArrayList<>();
        boolean settingRequiresRestart = false;
        for (String key : allSettingKeys) {
            final String oldVal = currentFlat.getOrDefault(key, "");
            final String newVal = incomingFlat.getOrDefault(key, "");
            if (!Objects.equals(oldVal, newVal)) {
                final boolean requiresRestart = !IMMEDIATE_RUNTIME_KEYS.contains(key);
                settingChanges.add(new ProfileBundle.SettingDiff(key, oldVal, newVal, requiresRestart));
                if (requiresRestart) {
                    settingRequiresRestart = true;
                }
            }
        }

        // 2. Keybinding diffs.
        final List<ProfileBundle.KeybindingDiff> keybindingChanges =
                diffKeybindings(localKeybindings, incoming.keybindings());

        // 3. Installed plugin state diffs + missing plugins.
        final Map<String, CorePluginManagement.PluginInfo> installedById = new LinkedHashMap<>();
        for (CorePluginManagement.PluginInfo info : livePlugins) {
            installedById.put(info.id(), info);
        }
        final Set<String> currentDisabled = new HashSet<>(extractSortedDisabledPlugins(currentConfig));
        final Set<String> incomingDisabled = new HashSet<>(incoming.disabledPlugins());

        final List<ProfileBundle.PluginStateDiff> pluginStateChanges = new ArrayList<>();
        for (CorePluginManagement.PluginInfo info : livePlugins) {
            if (info.core()) {
                continue;
            }
            final boolean wasEnabled =
                    !"DISABLED".equalsIgnoreCase(info.desiredState()) && !currentDisabled.contains(info.id());
            final boolean willBeEnabled = !incomingDisabled.contains(info.id());
            if (wasEnabled != willBeEnabled) {
                pluginStateChanges.add(
                        new ProfileBundle.PluginStateDiff(info.id(), info.name(), wasEnabled, willBeEnabled));
            }
        }

        final Set<String> missingSet = new TreeSet<>();
        for (String disabledId : incomingDisabled) {
            if (!CorePluginManagement.CORE_PLUGIN_ID.equals(disabledId) && !installedById.containsKey(disabledId)) {
                missingSet.add(disabledId);
            }
        }
        for (String pluginKey : incoming.keybindings().pluginStates().keySet()) {
            final int split = pluginKey.indexOf('\0');
            if (split > 0) {
                final String pluginId = pluginKey.substring(0, split);
                if (!CorePluginManagement.CORE_PLUGIN_ID.equals(pluginId) && !installedById.containsKey(pluginId)) {
                    missingSet.add(pluginId);
                }
            }
        }
        for (String relativePath : incoming.pluginFiles().keySet()) {
            final String pluginId = pluginIdFromRelativePath(relativePath);
            if (pluginId != null
                    && !CorePluginManagement.CORE_PLUGIN_ID.equals(pluginId)
                    && !installedById.containsKey(pluginId)) {
                missingSet.add(pluginId);
            }
        }

        // 4. Plugin config/data file diffs (only for installed plugins with declared portable contracts).
        final List<ProfileBundle.PluginFileDiff> pluginFileChanges = new ArrayList<>();
        for (Map.Entry<String, String> entry : new TreeMap<>(incoming.pluginFiles()).entrySet()) {
            final String relativePath = entry.getKey();
            final String pluginId = pluginIdFromRelativePath(relativePath);
            if (pluginId == null || !installedById.containsKey(pluginId)) {
                continue;
            }
            final Map<String, String> incomingEntries = extractPluginFileEntries(relativePath, entry.getValue());
            if (incomingEntries.isEmpty()) {
                continue;
            }
            final Path localFile = resolveConfinedHomeFile(relativePath);
            if (!Files.exists(localFile, LinkOption.NOFOLLOW_LINKS)) {
                final List<ProfileBundle.PluginFileKeyDiff> keyDiffs = new ArrayList<>();
                for (Map.Entry<String, String> kv : incomingEntries.entrySet()) {
                    keyDiffs.add(new ProfileBundle.PluginFileKeyDiff(kv.getKey(), "", kv.getValue()));
                }
                pluginFileChanges.add(new ProfileBundle.PluginFileDiff(
                        relativePath, pluginId, ProfileBundle.PluginFileAction.ADD, keyDiffs));
            } else {
                ConfinedPaths.rejectSymlinkChain(home, localFile, ConfinedPaths.SYSTEM_PROBE);
                final String existingContent = Files.readString(localFile, StandardCharsets.UTF_8);
                final Map<String, String> existingEntries = extractPluginFileEntries(relativePath, existingContent);
                final List<ProfileBundle.PluginFileKeyDiff> keyDiffs = new ArrayList<>();
                for (Map.Entry<String, String> kv : incomingEntries.entrySet()) {
                    final String currentVal = existingEntries.getOrDefault(kv.getKey(), "");
                    if (!Objects.equals(currentVal, kv.getValue())) {
                        keyDiffs.add(new ProfileBundle.PluginFileKeyDiff(kv.getKey(), currentVal, kv.getValue()));
                    }
                }
                if (!keyDiffs.isEmpty()) {
                    pluginFileChanges.add(new ProfileBundle.PluginFileDiff(
                            relativePath, pluginId, ProfileBundle.PluginFileAction.UPDATE, keyDiffs));
                }
            }
        }

        final boolean restartRequired = settingRequiresRestart || !pluginStateChanges.isEmpty();
        return new ProfileBundle.ImportPreview(
                incoming,
                settingChanges,
                keybindingChanges,
                pluginStateChanges,
                List.copyOf(missingSet),
                pluginFileChanges,
                restartRequired,
                skippedPluginEntries);
    }

    /**
     * Commits an accepted {@link ProfileBundle.ImportPreview} atomically through
     * {@link RuntimeConfigRepository#update}, the supplied {@link KeybindingCommitter}, and
     * atomic plugin file writes.
     *
     * @param preview validated preview accepted by the user
     * @param keybindingCommitter callback persisting the imported keybinding delta
     * @throws IOException when writing keybindings or plugin files fails
     */
    public void applyImport(final ProfileBundle.ImportPreview preview, final KeybindingCommitter keybindingCommitter)
            throws IOException {
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(keybindingCommitter, "keybindingCommitter");
        final ProfileBundle bundle = preview.bundle();

        // 1. Atomic config.json update (preserves local machine fields and tolerated values).
        configRepository.update(
                current -> mergePortableConfig(current, bundle.runtimeConfig(), bundle.disabledPlugins()));

        // 2. Atomic keybinding delta update.
        if (!preview.keybindingChanges().isEmpty()) {
            keybindingCommitter.commit(bundle.keybindings());
        }

        // 3. Atomic plugin config/data file writes for installed plugins (re-verified fail-closed).
        for (ProfileBundle.PluginFileDiff diff : preview.pluginFileChanges()) {
            final String rawContent = bundle.pluginFiles().get(diff.relativePath());
            if (rawContent == null) {
                continue;
            }
            final Optional<String> sanitized =
                    sanitizePluginFileContent(diff.relativePath(), rawContent, new ArrayList<>());
            if (sanitized.isEmpty()) {
                continue;
            }
            final Path target = resolveConfinedHomeFile(diff.relativePath());
            final Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
                ConfinedPaths.rejectSymlinkChain(home, parent, ConfinedPaths.SYSTEM_PROBE);
            }
            final String finalContent;
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                ConfinedPaths.rejectSymlinkChain(home, target, ConfinedPaths.SYSTEM_PROBE);
                final String existingContent = Files.readString(target, StandardCharsets.UTF_8);
                finalContent = mergePortablePluginFile(diff.relativePath(), existingContent, sanitized.orElseThrow());
            } else {
                finalContent = sanitized.orElseThrow();
            }
            DurableFile.at(target).withOptions(ATOMIC_PREFERRED).replace(finalContent.getBytes(StandardCharsets.UTF_8));
        }
    }

    private ReadResult readJsonBundle(final byte[] bytes) {
        final JsonNode root = parseJsonOrThrow(bytes, "profile JSON");
        if (!(root instanceof ObjectNode object)) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "Profile bundle root must be a JSON object");
        }
        return parseManifestObject(object, Map.of(), List.of(), true);
    }

    private ReadResult readZipBundle(final byte[] bytes) throws IOException {
        rejectZipSymlinksInCentralDirectory(bytes);
        long totalUncompressed = 0L;
        byte[] manifestBytes = null;
        final Map<String, String> pluginFiles = new TreeMap<>();
        final List<ProfileBundle.SkippedPluginEntry> skippedEntries = new ArrayList<>();
        final Set<String> seenEntries = new HashSet<>();

        try (StrictZipArchive archive =
                StrictZipArchive.open(bytes, PROFILE_ARCHIVE_LIMITS, PROFILE_ARCHIVE_PATH_POLICY)) {
            for (StrictZipArchive.Entry entry : archive.entries()) {
                final String name = validateZipEntryName(entry.name());
                if (!seenEntries.add(name)) {
                    throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "Duplicate archive entry: " + name);
                }
                if (entry.directory()) {
                    continue;
                }
                final byte[] entryBytes = archive.readBytes(entry);
                totalUncompressed += entryBytes.length;
                if (totalUncompressed > MAX_TOTAL_BYTES) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_TOO_LARGE, "Uncompressed archive exceeds " + MAX_TOTAL_BYTES + " bytes");
                }
                if (ZIP_MANIFEST_ENTRY.equals(name)) {
                    manifestBytes = entryBytes;
                } else if (name.startsWith(ZIP_PLUGIN_FILES_PREFIX)) {
                    final String relativePath = name.substring(ZIP_PLUGIN_FILES_PREFIX.length());
                    validateAllowlistedRelativePath(relativePath);
                    if (entryBytes.length > MAX_PLUGIN_FILE_BYTES) {
                        throw new ProfileBundle.ValidationException(
                                ERROR_TOO_LARGE,
                                "Plugin file exceeds " + MAX_PLUGIN_FILE_BYTES + " bytes: " + relativePath);
                    }
                    if (pluginFiles.size() >= MAX_PLUGIN_FILES) {
                        throw new ProfileBundle.ValidationException(
                                ERROR_TOO_MANY_ENTRIES,
                                "Archive exceeds maximum plugin file count of " + MAX_PLUGIN_FILES);
                    }
                    final Optional<String> sanitized = sanitizePluginFileContent(
                            relativePath, new String(entryBytes, StandardCharsets.UTF_8), skippedEntries);
                    sanitized.ifPresent(clean -> pluginFiles.put(relativePath, clean));
                } else {
                    throw new ProfileBundle.ValidationException(
                            ERROR_PATH_TRAVERSAL, "Disallowed archive entry outside profile scope: " + name);
                }
            }
        } catch (ProfileBundle.ValidationException validation) {
            throw validation;
        } catch (ArchiveStructureException archiveError) {
            throw translateArchiveException(archiveError);
        } catch (IOException ioError) {
            throw ioError;
        } catch (Exception unexpected) {
            throw new ProfileBundle.ValidationException(
                    ERROR_MALFORMED, "Malformed profile archive: " + unexpected.getMessage(), unexpected);
        }
        if (manifestBytes == null) {
            throw new ProfileBundle.ValidationException(
                    ERROR_MALFORMED, "Profile archive is missing " + ZIP_MANIFEST_ENTRY);
        }
        final JsonNode root = parseJsonOrThrow(manifestBytes, ZIP_MANIFEST_ENTRY);
        if (!(root instanceof ObjectNode object)) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "Profile manifest must be a JSON object");
        }
        return parseManifestObject(object, pluginFiles, skippedEntries, false);
    }

    private static ProfileBundle.ValidationException translateArchiveException(
            final ArchiveStructureException archiveError) {
        final String code = archiveError.code();
        final String mapped =
                switch (code) {
                    case "ARCHIVE_ENTRY_LIMIT" -> ERROR_TOO_MANY_ENTRIES;
                    case "PACKAGE_TOO_LARGE",
                            "ARCHIVE_ENTRY_TOO_LARGE",
                            "ARCHIVE_TOTAL_TOO_LARGE",
                            "ARCHIVE_COMPRESSION_RATIO" -> ERROR_TOO_LARGE;
                    case "ARCHIVE_PATH_UNSAFE" -> ERROR_PATH_TRAVERSAL;
                    case "ARCHIVE_ENTRY_TYPE_UNSAFE" -> ERROR_SYMLINK;
                    default -> ERROR_MALFORMED;
                };
        final String message =
                archiveError.getMessage() != null && !archiveError.getMessage().isBlank()
                        ? archiveError.getMessage()
                        : "Invalid profile archive (" + code + ")";
        return new ProfileBundle.ValidationException(mapped, message, archiveError);
    }

    private ReadResult parseManifestObject(
            final ObjectNode root,
            final Map<String, String> zipPluginFiles,
            final List<ProfileBundle.SkippedPluginEntry> zipSkippedEntries,
            final boolean allowInlinePluginFiles) {
        final String format = root.path("format").asText("");
        if (!ProfileBundle.FORMAT.equals(format)) {
            throw new ProfileBundle.ValidationException(
                    ERROR_UNSUPPORTED_SCHEMA, "Unsupported profile format: " + format);
        }
        final JsonNode schemaNode = root.get("schemaVersion");
        if (schemaNode == null
                || !schemaNode.isIntegralNumber()
                || schemaNode.intValue() != ProfileBundle.SCHEMA_VERSION) {
            throw new ProfileBundle.ValidationException(ERROR_UNSUPPORTED_SCHEMA, "Unsupported profile schemaVersion");
        }

        final JsonNode rawRuntime = root.get("runtimeConfig");
        if (rawRuntime != null && !rawRuntime.isObject()) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "runtimeConfig must be a JSON object");
        }
        final ObjectNode portableConfig =
                rawRuntime instanceof ObjectNode obj ? extractPortableConfig(obj) : JSON.createObjectNode();

        final Set<String> disabledSet = new TreeSet<>(extractSortedDisabledPlugins(portableConfig));
        if (root.has("disabledPlugins")) {
            final JsonNode disabledNode = root.get("disabledPlugins");
            if (!disabledNode.isArray()) {
                throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "disabledPlugins must be an array");
            }
            disabledSet.clear();
            for (JsonNode item : disabledNode) {
                if (!item.isTextual()
                        || !PLUGIN_ID_PATTERN.matcher(item.asText()).matches()) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_INVALID_CONFIG, "Invalid plugin id in disabledPlugins");
                }
                disabledSet.add(item.asText());
            }
        }
        final List<String> disabledPlugins = List.copyOf(disabledSet);

        // Dry-run schema validation against a valid defaults base so malformed portable fields fail early.
        final ObjectNode dryRun =
                mergePortableConfig(RuntimeConfigRepository.defaults(), portableConfig, disabledPlugins);
        if (!CONFIG_VALIDATOR.validate(dryRun, "profile-import").isEmpty()) {
            throw new ProfileBundle.ValidationException(
                    ERROR_INVALID_CONFIG, "Imported runtimeConfig failed schema validation");
        }

        final ProfileBundle.KeybindingDelta keybindings = parseKeybindings(root.get("keybindings"));

        final Map<String, String> mergedPluginFiles = new TreeMap<>(zipPluginFiles);
        final List<ProfileBundle.SkippedPluginEntry> skippedEntries = new ArrayList<>(zipSkippedEntries);
        if (allowInlinePluginFiles && root.has("pluginFiles")) {
            final JsonNode filesNode = root.get("pluginFiles");
            if (!filesNode.isObject()) {
                throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "pluginFiles must be a JSON object");
            }
            final Iterator<Map.Entry<String, JsonNode>> fields = filesNode.fields();
            while (fields.hasNext()) {
                final Map.Entry<String, JsonNode> field = fields.next();
                final String relativePath = field.getKey();
                if (!field.getValue().isTextual()) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_MALFORMED, "pluginFiles values must be strings: " + relativePath);
                }
                validateAllowlistedRelativePath(relativePath);
                final String rawContent = field.getValue().asText();
                if (rawContent.getBytes(StandardCharsets.UTF_8).length > MAX_PLUGIN_FILE_BYTES) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_TOO_LARGE,
                            "Plugin file exceeds " + MAX_PLUGIN_FILE_BYTES + " bytes: " + relativePath);
                }
                if (mergedPluginFiles.size() >= MAX_PLUGIN_FILES) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_TOO_MANY_ENTRIES, "Bundle exceeds maximum plugin file count of " + MAX_PLUGIN_FILES);
                }
                sanitizePluginFileContent(relativePath, rawContent, skippedEntries)
                        .ifPresent(clean -> mergedPluginFiles.put(relativePath, clean));
            }
        }

        final ProfileBundle bundle = new ProfileBundle(
                ProfileBundle.FORMAT,
                ProfileBundle.SCHEMA_VERSION,
                portableConfig,
                keybindings,
                disabledPlugins,
                mergedPluginFiles);
        return new ReadResult(bundle, List.copyOf(skippedEntries));
    }

    private ProfileBundle.KeybindingDelta parseKeybindings(final JsonNode node) {
        if (node == null || node.isNull()) {
            return ProfileBundle.KeybindingDelta.empty();
        }
        if (!node.isObject()) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "keybindings must be a JSON object");
        }
        final Map<String, String> pluginStates = parseStringMap(node.get("pluginStates"), "keybindings.pluginStates");
        final Map<String, String> nativeStates = parseStringMap(node.get("nativeStates"), "keybindings.nativeStates");
        final Map<String, String> nativeKeyOverrides =
                parseStringMap(node.get("nativeKeyOverrides"), "keybindings.nativeKeyOverrides");
        for (String state : pluginStates.values()) {
            validateBindingState(state);
        }
        for (String state : nativeStates.values()) {
            validateBindingState(state);
        }
        final List<ProfileBundle.CustomNativeEntry> customs = new ArrayList<>();
        if (node.has("customs")) {
            final JsonNode customsNode = node.get("customs");
            if (!customsNode.isArray()) {
                throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "keybindings.customs must be an array");
            }
            for (JsonNode item : customsNode) {
                if (!item.isObject()) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_MALFORMED, "keybindings.customs entries must be objects");
                }
                final String id = item.path("id").asText("");
                final String label = item.path("label").asText("");
                final String stroke = item.path("nativeStroke").asText("");
                final int order = item.path("order").asInt(0);
                if (id.isBlank() || stroke.isBlank()) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_MALFORMED, "Custom native keybinding entry requires non-blank id and nativeStroke");
                }
                customs.add(new ProfileBundle.CustomNativeEntry(id, label, stroke, order));
            }
        }
        return new ProfileBundle.KeybindingDelta(pluginStates, nativeStates, nativeKeyOverrides, customs);
    }

    private static Map<String, String> parseStringMap(final JsonNode node, final String path) {
        if (node == null || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, path + " must be a JSON object");
        }
        final Map<String, String> result = new TreeMap<>();
        final Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            if (!entry.getValue().isTextual() || entry.getValue().asText().isBlank()) {
                throw new ProfileBundle.ValidationException(
                        ERROR_MALFORMED, path + " values must be non-blank strings");
            }
            result.put(entry.getKey(), entry.getValue().asText());
        }
        return result;
    }

    private static void validateBindingState(final String state) {
        if ("DISABLED".equals(state)) {
            return;
        }
        if (state.startsWith("BOUND:") && state.length() > "BOUND:".length()) {
            return;
        }
        throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "Invalid keybinding state: " + state);
    }

    private ObjectNode serializeManifest(final ProfileBundle bundle, final boolean includePluginFiles) {
        final ObjectNode root = JSON.createObjectNode();
        root.put("format", bundle.format());
        root.put("schemaVersion", bundle.schemaVersion());
        root.set("runtimeConfig", bundle.runtimeConfig().deepCopy());
        final ArrayNode disabled = root.putArray("disabledPlugins");
        bundle.disabledPlugins().forEach(disabled::add);

        final ObjectNode kb = root.putObject("keybindings");
        final ObjectNode pluginStates = kb.putObject("pluginStates");
        new TreeMap<>(bundle.keybindings().pluginStates()).forEach(pluginStates::put);
        final ObjectNode nativeStates = kb.putObject("nativeStates");
        new TreeMap<>(bundle.keybindings().nativeStates()).forEach(nativeStates::put);
        final ObjectNode nativeKeyOverrides = kb.putObject("nativeKeyOverrides");
        new TreeMap<>(bundle.keybindings().nativeKeyOverrides()).forEach(nativeKeyOverrides::put);
        final ArrayNode customs = kb.putArray("customs");
        for (ProfileBundle.CustomNativeEntry entry : bundle.keybindings().customs()) {
            final ObjectNode item = customs.addObject();
            item.put("id", entry.id());
            item.put("label", entry.label());
            item.put("nativeStroke", entry.nativeStroke());
            item.put("order", entry.order());
        }

        if (includePluginFiles && !bundle.pluginFiles().isEmpty()) {
            final ObjectNode files = root.putObject("pluginFiles");
            new TreeMap<>(bundle.pluginFiles()).forEach(files::put);
        }
        return root;
    }

    /** Extracts only portable fields from a runtime config document, stripping machine-local keys. */
    static ObjectNode extractPortableConfig(final ObjectNode source) {
        final ObjectNode portable = JSON.createObjectNode();
        final Iterator<Map.Entry<String, JsonNode>> fields = source.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            final String key = entry.getKey();
            if (EXCLUDED_ROOT_CONFIG_KEYS.contains(key)) {
                continue;
            }
            if (RuntimeConfigKeys.LAUNCHER.equals(key) && entry.getValue() instanceof ObjectNode launcher) {
                final ObjectNode cleanLauncher = launcher.deepCopy();
                cleanLauncher.remove(RuntimeConfigKeys.GRAAL_VM_PATH);
                if (!cleanLauncher.isEmpty()) {
                    portable.set(key, cleanLauncher);
                }
            } else {
                portable.set(key, entry.getValue().deepCopy());
            }
        }
        return portable;
    }

    /**
     * Merges portable config fields and disabled plugins onto the local config document while
     * preserving local machine fields ({@code worktreeId}, {@code pluginDirs},
     * {@code launcher.graalVmPath}, {@code guide}, {@code diagnostics}).
     */
    static ObjectNode mergePortableConfig(
            final ObjectNode current, final ObjectNode incomingPortable, final List<String> incomingDisabledPlugins) {
        final ObjectNode merged = current.deepCopy();
        final Iterator<Map.Entry<String, JsonNode>> fields = incomingPortable.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            final String key = entry.getKey();
            if (EXCLUDED_ROOT_CONFIG_KEYS.contains(key) || RuntimeConfigKeys.DISABLED_PLUGINS.equals(key)) {
                continue;
            }
            if (RuntimeConfigKeys.LAUNCHER.equals(key) && entry.getValue() instanceof ObjectNode incomingLauncher) {
                final ObjectNode localLauncher = merged.withObject(RuntimeConfigKeys.LAUNCHER);
                final JsonNode preservedGraalPath = localLauncher.get(RuntimeConfigKeys.GRAAL_VM_PATH);
                final Iterator<Map.Entry<String, JsonNode>> launcherFields = incomingLauncher.fields();
                while (launcherFields.hasNext()) {
                    final Map.Entry<String, JsonNode> lf = launcherFields.next();
                    if (!RuntimeConfigKeys.GRAAL_VM_PATH.equals(lf.getKey())) {
                        localLauncher.set(lf.getKey(), lf.getValue().deepCopy());
                    }
                }
                if (preservedGraalPath != null) {
                    localLauncher.set(RuntimeConfigKeys.GRAAL_VM_PATH, preservedGraalPath);
                }
            } else if (RuntimeConfigKeys.HOOKS.equals(key) && entry.getValue() instanceof ObjectNode incomingHooks) {
                final ObjectNode localHooks = merged.withObject(RuntimeConfigKeys.HOOKS);
                final Iterator<Map.Entry<String, JsonNode>> hookFields = incomingHooks.fields();
                while (hookFields.hasNext()) {
                    final Map.Entry<String, JsonNode> hf = hookFields.next();
                    if (RuntimeConfigKeys.STARTUP.equals(hf.getKey())
                            && hf.getValue() instanceof ObjectNode incomingStartup) {
                        final ObjectNode localStartup = localHooks.withObject(RuntimeConfigKeys.STARTUP);
                        incomingStartup
                                .fields()
                                .forEachRemaining(sf -> localStartup.set(
                                        sf.getKey(), sf.getValue().deepCopy()));
                    } else {
                        localHooks.set(hf.getKey(), hf.getValue().deepCopy());
                    }
                }
            } else {
                merged.set(key, entry.getValue().deepCopy());
            }
        }
        final ArrayNode disabledArray = merged.putArray(RuntimeConfigKeys.DISABLED_PLUGINS);
        new TreeSet<>(incomingDisabledPlugins).forEach(disabledArray::add);
        return merged;
    }

    private static List<String> extractSortedDisabledPlugins(final ObjectNode config) {
        final Set<String> ids = new TreeSet<>();
        final JsonNode disabled = config.path(RuntimeConfigKeys.DISABLED_PLUGINS);
        if (disabled.isArray()) {
            disabled.forEach(item -> {
                if (item.isTextual() && !item.asText().isBlank()) {
                    ids.add(item.asText());
                }
            });
        }
        return List.copyOf(ids);
    }

    private Map<String, String> collectAllowlistedPluginFiles() throws IOException {
        final Map<String, String> collected = new TreeMap<>();
        final long[] totalBytes = {0L};
        for (String bucket : List.of("config", "data")) {
            final Path bucketRoot = home.resolve(bucket);
            if (!Files.exists(bucketRoot, LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(bucketRoot)
                    || !Files.isDirectory(bucketRoot, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try (var children = Files.list(bucketRoot)) {
                final List<Path> pluginDirs = children.sorted().toList();
                for (Path pluginDir : pluginDirs) {
                    final String pluginId = pluginDir.getFileName().toString();
                    if (RUNTIME_SUBDIR.equals(pluginId)
                            || !PLUGIN_ID_PATTERN.matcher(pluginId).matches()
                            || Files.isSymbolicLink(pluginDir)
                            || !Files.isDirectory(pluginDir, LinkOption.NOFOLLOW_LINKS)) {
                        continue;
                    }
                    collectPluginDirectory(bucket, pluginId, pluginDir, collected, totalBytes);
                }
            }
        }
        return collected;
    }

    private void collectPluginDirectory(
            final String bucket,
            final String pluginId,
            final Path pluginDir,
            final Map<String, String> collected,
            final long[] totalBytes)
            throws IOException {
        Files.walkFileTree(pluginDir, EnumSet.noneOf(FileVisitOption.class), 8, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs) {
                if (attrs.isSymbolicLink()) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
                if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                if (collected.size() >= MAX_PLUGIN_FILES) {
                    return FileVisitResult.TERMINATE;
                }
                final String subPath = pluginDir.relativize(file).toString().replace('\\', '/');
                final String relativePath = bucket + "/" + pluginId + "/" + subPath;
                if (!isAllowlistedPluginRelativePath(relativePath)) {
                    return FileVisitResult.CONTINUE;
                }
                if (portableRegistry
                        .find(relativePath)
                        .filter(PortablePluginConfigRegistry.Contract::hasPortableKeys)
                        .isEmpty()) {
                    return FileVisitResult.CONTINUE;
                }
                if (attrs.size() > MAX_PLUGIN_FILE_BYTES) {
                    return FileVisitResult.CONTINUE;
                }
                final String raw = Files.readString(file, StandardCharsets.UTF_8);
                final Optional<String> sanitizedOpt = sanitizePluginFileContent(relativePath, raw, new ArrayList<>());
                if (sanitizedOpt.isEmpty()) {
                    return FileVisitResult.CONTINUE;
                }
                final String sanitized = sanitizedOpt.orElseThrow();
                final int sanitizedBytes = sanitized.getBytes(StandardCharsets.UTF_8).length;
                if (sanitizedBytes > MAX_PLUGIN_FILE_BYTES || totalBytes[0] + sanitizedBytes > MAX_TOTAL_BYTES) {
                    return FileVisitResult.CONTINUE;
                }
                collected.put(relativePath, sanitized);
                totalBytes[0] += sanitizedBytes;
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static boolean isAllowlistedPluginRelativePath(final String relativePath) {
        if (relativePath == null
                || relativePath.isBlank()
                || relativePath.contains("..")
                || relativePath.contains("\\")) {
            return false;
        }
        final String[] parts = relativePath.split("/");
        if (parts.length < 3) {
            return false;
        }
        if (!"config".equals(parts[0]) && !"data".equals(parts[0])) {
            return false;
        }
        final String pluginId = parts[1];
        if (RUNTIME_SUBDIR.equals(pluginId)
                || !PLUGIN_ID_PATTERN.matcher(pluginId).matches()) {
            return false;
        }
        final String fileName = parts[parts.length - 1].toLowerCase(Locale.ROOT);
        if (isSecretFileName(fileName)) {
            return false;
        }
        for (String ext : ALLOWLISTED_EXTENSIONS) {
            if (fileName.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private static void validateAllowlistedRelativePath(final String relativePath) {
        if (relativePath == null
                || relativePath.isBlank()
                || relativePath.startsWith("/")
                || relativePath.contains("\\")
                || relativePath.contains("..")
                || relativePath.indexOf('\0') >= 0) {
            throw new ProfileBundle.ValidationException(
                    ERROR_PATH_TRAVERSAL, "Illegal plugin file path: " + relativePath);
        }
        if (!isAllowlistedPluginRelativePath(relativePath)) {
            throw new ProfileBundle.ValidationException(
                    ERROR_PATH_TRAVERSAL, "Disallowed or secret plugin file path: " + relativePath);
        }
    }

    private static boolean isSecretFileName(final String lowerFileName) {
        if (lowerFileName.startsWith(".env")) {
            return true;
        }
        for (String ext : SECRET_FILE_EXTENSIONS) {
            if (lowerFileName.endsWith(ext)) {
                return true;
            }
        }
        for (String token : SECRET_NAME_TOKENS) {
            if (lowerFileName.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether {@code key} looks like a secret/credential field name.
     *
     * @param key configuration key name
     * @return {@code true} when {@code key} matches a secret token
     */
    public static boolean isSecretKeyName(final String key) {
        if (key == null) {
            return false;
        }
        final String lower = key.toLowerCase(Locale.ROOT);
        for (String token : SECRET_NAME_TOKENS) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /** Returns whether {@code key} is a high-risk execution, proxy, endpoint, or TLS security key. */
    static boolean isHighRiskKeyName(final String key) {
        if (key == null) {
            return false;
        }
        final String lower = key.toLowerCase(Locale.ROOT).strip();
        return HIGH_RISK_KEY_NAMES.contains(lower);
    }

    private Optional<String> sanitizePluginFileContent(
            final String relativePath, final String content, final List<ProfileBundle.SkippedPluginEntry> skipped) {
        final Optional<PortablePluginConfigRegistry.Contract> contractOpt = portableRegistry.find(relativePath);
        if (contractOpt.isEmpty()) {
            skipped.add(new ProfileBundle.SkippedPluginEntry(
                    relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_UNDECLARED_FILE));
            return Optional.empty();
        }
        final PortablePluginConfigRegistry.Contract contract = contractOpt.orElseThrow();
        final String lower = relativePath.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".cfg")) {
            return sanitizeTypedConfigContent(relativePath, content, contract, skipped);
        }
        if (lower.endsWith(".properties")) {
            return sanitizePropertiesContent(relativePath, content, contract, skipped);
        }
        if (lower.endsWith(".json")) {
            return sanitizeJsonContent(relativePath, content, contract, skipped);
        }
        skipped.add(new ProfileBundle.SkippedPluginEntry(
                relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_UNDECLARED_FILE));
        return Optional.empty();
    }

    private static Optional<String> sanitizeTypedConfigContent(
            final String relativePath,
            final String content,
            final PortablePluginConfigRegistry.Contract contract,
            final List<ProfileBundle.SkippedPluginEntry> skipped) {
        final StoredDocument document;
        try {
            document = TypedConfigDocumentCodec.decode(content);
        } catch (IOException malformed) {
            skipped.add(new ProfileBundle.SkippedPluginEntry(
                    relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE));
            return Optional.empty();
        }
        final Map<String, String> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : new TreeMap<>(document.encodedValues()).entrySet()) {
            final String key = entry.getKey();
            final String value = entry.getValue();
            if (isSecretKeyName(key) || isHighRiskKeyName(key)) {
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, key, ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY));
            } else if (!contract.isPortableEntry(key, value)) {
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, key, ProfileBundle.SkippedPluginEntry.REASON_NON_PORTABLE_KEY));
            } else {
                filtered.put(key, value);
            }
        }
        if (filtered.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(TypedConfigDocumentCodec.encode(
                new StoredDocument(document.schemaVersion(), document.revision(), filtered)));
    }

    private static Optional<String> sanitizePropertiesContent(
            final String relativePath,
            final String content,
            final PortablePluginConfigRegistry.Contract contract,
            final List<ProfileBundle.SkippedPluginEntry> skipped) {
        final Properties props = new Properties();
        try {
            props.load(new StringReader(content));
        } catch (IOException | IllegalArgumentException malformed) {
            skipped.add(new ProfileBundle.SkippedPluginEntry(
                    relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE));
            return Optional.empty();
        }
        final Map<String, String> filtered = new TreeMap<>();
        for (String name : new TreeSet<>(props.stringPropertyNames())) {
            final String value = props.getProperty(name, "");
            if (isSecretKeyName(name) || isHighRiskKeyName(name)) {
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, name, ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY));
            } else if (!contract.isPortableEntry(name, value)) {
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, name, ProfileBundle.SkippedPluginEntry.REASON_NON_PORTABLE_KEY));
            } else {
                filtered.put(name, value);
            }
        }
        if (filtered.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(serializeProperties(filtered));
    }

    private static Optional<String> sanitizeJsonContent(
            final String relativePath,
            final String content,
            final PortablePluginConfigRegistry.Contract contract,
            final List<ProfileBundle.SkippedPluginEntry> skipped) {
        final JsonNode root;
        try {
            root = JSON.readTree(content);
        } catch (IOException malformed) {
            skipped.add(new ProfileBundle.SkippedPluginEntry(
                    relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE));
            return Optional.empty();
        }
        if (!(root instanceof ObjectNode obj)) {
            skipped.add(new ProfileBundle.SkippedPluginEntry(
                    relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE));
            return Optional.empty();
        }
        final ObjectNode filtered = JSON.createObjectNode();
        final List<String> fieldNames = new ArrayList<>();
        obj.fieldNames().forEachRemaining(fieldNames::add);
        fieldNames.sort(String::compareTo);
        for (String name : fieldNames) {
            final JsonNode valueNode = obj.get(name);
            final String scalarText = valueNode.isTextual() ? valueNode.asText() : valueNode.toString();
            if (isSecretKeyName(name) || isHighRiskKeyName(name)) {
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, name, ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY));
            } else if (!contract.isPortableEntry(name, scalarText)) {
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, name, ProfileBundle.SkippedPluginEntry.REASON_NON_PORTABLE_KEY));
            } else {
                final JsonNode copy = valueNode.deepCopy();
                stripSensitiveJsonFields(relativePath, name, copy, skipped);
                filtered.set(name, copy);
            }
        }
        if (filtered.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(filtered));
        } catch (IOException unexpected) {
            skipped.add(new ProfileBundle.SkippedPluginEntry(
                    relativePath, "", ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE));
            return Optional.empty();
        }
    }

    private static void stripSensitiveJsonFields(
            final String relativePath,
            final String prefix,
            final JsonNode node,
            final List<ProfileBundle.SkippedPluginEntry> skipped) {
        if (node instanceof ObjectNode obj) {
            final List<String> sensitiveKeys = new ArrayList<>();
            obj.fieldNames().forEachRemaining(name -> {
                if (isSecretKeyName(name) || isHighRiskKeyName(name)) {
                    sensitiveKeys.add(name);
                }
            });
            sensitiveKeys.sort(String::compareTo);
            for (String key : sensitiveKeys) {
                obj.remove(key);
                skipped.add(new ProfileBundle.SkippedPluginEntry(
                        relativePath, prefix + "." + key, ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY));
            }
            obj.fields()
                    .forEachRemaining(entry -> stripSensitiveJsonFields(
                            relativePath, prefix + "." + entry.getKey(), entry.getValue(), skipped));
        } else if (node instanceof ArrayNode array) {
            array.elements().forEachRemaining(item -> stripSensitiveJsonFields(relativePath, prefix, item, skipped));
        }
    }

    private static Map<String, String> extractPluginFileEntries(final String relativePath, final String content) {
        final String lower = relativePath.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".cfg")) {
            try {
                final StoredDocument doc = TypedConfigDocumentCodec.decode(content);
                return new TreeMap<>(doc.encodedValues());
            } catch (IOException ignored) {
                return Map.of();
            }
        }
        if (lower.endsWith(".properties")) {
            try {
                final Properties props = new Properties();
                props.load(new StringReader(content));
                final Map<String, String> out = new TreeMap<>();
                for (String name : props.stringPropertyNames()) {
                    out.put(name, props.getProperty(name, ""));
                }
                return out;
            } catch (IOException | IllegalArgumentException ignored) {
                return Map.of();
            }
        }
        if (lower.endsWith(".json")) {
            try {
                final JsonNode node = JSON.readTree(content);
                final Map<String, String> flat = new TreeMap<>();
                flattenAnyJsonNode("", node, flat);
                return flat;
            } catch (IOException ignored) {
                return Map.of();
            }
        }
        return Map.of();
    }

    private static void flattenAnyJsonNode(final String prefix, final JsonNode node, final Map<String, String> out) {
        if (node instanceof ObjectNode obj) {
            final Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
            while (fields.hasNext()) {
                final Map.Entry<String, JsonNode> entry = fields.next();
                final String path = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
                flattenAnyJsonNode(path, entry.getValue(), out);
            }
        } else if (!prefix.isEmpty()) {
            out.put(prefix, node.isTextual() ? node.asText() : node.toString());
        }
    }

    /**
     * Merges sanitized incoming portable keys onto an existing local plugin file so that local
     * non-portable settings (such as credentials, remote URLs, or custom commands) are preserved.
     */
    private static String mergePortablePluginFile(
            final String relativePath, final String existingContent, final String incomingSanitized)
            throws IOException {
        final String lower = relativePath.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".cfg")) {
            try {
                final StoredDocument existing = TypedConfigDocumentCodec.decode(existingContent);
                final StoredDocument incoming = TypedConfigDocumentCodec.decode(incomingSanitized);
                final Map<String, String> merged = new LinkedHashMap<>(existing.encodedValues());
                merged.putAll(incoming.encodedValues());
                final long nextRevision =
                        merged.equals(existing.encodedValues()) ? existing.revision() : existing.revision() + 1L;
                return TypedConfigDocumentCodec.encode(
                        new StoredDocument(existing.schemaVersion(), nextRevision, merged));
            } catch (IOException ignored) {
                return incomingSanitized;
            }
        }
        if (lower.endsWith(".properties")) {
            try {
                final Properties existingProps = new Properties();
                existingProps.load(new StringReader(existingContent));
                final Properties incomingProps = new Properties();
                incomingProps.load(new StringReader(incomingSanitized));
                final Map<String, String> merged = new TreeMap<>();
                for (String name : existingProps.stringPropertyNames()) {
                    merged.put(name, existingProps.getProperty(name, ""));
                }
                for (String name : incomingProps.stringPropertyNames()) {
                    merged.put(name, incomingProps.getProperty(name, ""));
                }
                return serializeProperties(merged);
            } catch (IOException | IllegalArgumentException ignored) {
                return incomingSanitized;
            }
        }
        if (lower.endsWith(".json")) {
            try {
                final JsonNode existingNode = JSON.readTree(existingContent);
                final JsonNode incomingNode = JSON.readTree(incomingSanitized);
                if (existingNode instanceof ObjectNode existingObj && incomingNode instanceof ObjectNode incomingObj) {
                    final ObjectNode merged = existingObj.deepCopy();
                    incomingObj
                            .fields()
                            .forEachRemaining(entry ->
                                    merged.set(entry.getKey(), entry.getValue().deepCopy()));
                    return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(merged);
                }
            } catch (IOException ignored) {
                return incomingSanitized;
            }
        }
        return incomingSanitized;
    }

    private static String serializeProperties(final Map<String, String> sortedEntries) {
        final StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> entry : new TreeMap<>(sortedEntries).entrySet()) {
            final Properties single = new Properties();
            single.setProperty(entry.getKey(), entry.getValue());
            final StringWriter writer = new StringWriter();
            try {
                single.store(writer, null);
            } catch (IOException impossible) {
                throw new IllegalStateException(impossible);
            }
            for (String line : writer.toString().split("\\R")) {
                if (!line.startsWith("#") && !line.isEmpty()) {
                    out.append(line).append('\n');
                }
            }
        }
        return out.toString();
    }

    private static Map<String, String> flattenPortableSettings(final ObjectNode portableConfig) {
        final Map<String, String> flat = new TreeMap<>();
        flattenNode("", portableConfig, flat);
        flat.remove(RuntimeConfigKeys.DISABLED_PLUGINS);
        return flat;
    }

    private static void flattenNode(final String prefix, final JsonNode node, final Map<String, String> out) {
        if (node instanceof ObjectNode obj) {
            final Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
            while (fields.hasNext()) {
                final Map.Entry<String, JsonNode> entry = fields.next();
                final String path = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
                if (RuntimeConfigKeys.DISABLED_PLUGINS.equals(path)) {
                    continue;
                }
                flattenNode(path, entry.getValue(), out);
            }
        } else if (!prefix.isEmpty()) {
            out.put(prefix, node.isTextual() ? node.asText() : node.toString());
        }
    }

    private static List<ProfileBundle.KeybindingDiff> diffKeybindings(
            final ProfileBundle.KeybindingDelta current, final ProfileBundle.KeybindingDelta incoming) {
        final List<ProfileBundle.KeybindingDiff> diffs = new ArrayList<>();
        diffMap("plugin:", current.pluginStates(), incoming.pluginStates(), diffs, true);
        diffMap("native:", current.nativeStates(), incoming.nativeStates(), diffs, false);
        diffMap("nativeKey:", current.nativeKeyOverrides(), incoming.nativeKeyOverrides(), diffs, false);

        final Map<String, String> currentCustoms = new HashMap<>();
        for (ProfileBundle.CustomNativeEntry entry : current.customs()) {
            currentCustoms.put(entry.id(), entry.label() + " [" + entry.nativeStroke() + "]");
        }
        final Map<String, String> incomingCustoms = new HashMap<>();
        for (ProfileBundle.CustomNativeEntry entry : incoming.customs()) {
            incomingCustoms.put(entry.id(), entry.label() + " [" + entry.nativeStroke() + "]");
        }
        diffMap("custom:", currentCustoms, incomingCustoms, diffs, false);
        return diffs;
    }

    private static void diffMap(
            final String prefix,
            final Map<String, String> current,
            final Map<String, String> incoming,
            final List<ProfileBundle.KeybindingDiff> out,
            final boolean pluginKey) {
        final Set<String> keys = new TreeSet<>();
        keys.addAll(current.keySet());
        keys.addAll(incoming.keySet());
        for (String key : keys) {
            final String oldVal = current.getOrDefault(key, "");
            final String newVal = incoming.getOrDefault(key, "");
            if (!Objects.equals(oldVal, newVal)) {
                final String displayKey = pluginKey ? key.replace('\0', '/') : key;
                out.add(new ProfileBundle.KeybindingDiff(prefix + displayKey, oldVal, newVal));
            }
        }
    }

    private static String pluginIdFromRelativePath(final String relativePath) {
        final String[] parts = relativePath.split("/");
        return parts.length >= 3 ? parts[1] : null;
    }

    private Path resolveConfinedHomeFile(final String relativePath) {
        validateAllowlistedRelativePath(relativePath);
        final Path resolved = home.resolve(relativePath).normalize();
        if (!resolved.startsWith(home)) {
            throw new ProfileBundle.ValidationException(
                    ERROR_PATH_TRAVERSAL, "Resolved path escapes Turboism home: " + relativePath);
        }
        return resolved;
    }

    private static String validateZipEntryName(final String name) {
        if (name == null
                || name.isBlank()
                || name.startsWith("/")
                || name.startsWith("\\")
                || name.contains("\\")
                || name.indexOf('\0') >= 0) {
            throw new ProfileBundle.ValidationException(ERROR_PATH_TRAVERSAL, "Illegal archive entry name: " + name);
        }
        for (String segment : name.split("/")) {
            if ("..".equals(segment) || ".".equals(segment)) {
                throw new ProfileBundle.ValidationException(
                        ERROR_PATH_TRAVERSAL, "Archive entry contains traversal segment: " + name);
            }
        }
        return name;
    }

    /**
     * Scans ZIP Central Directory headers for Unix symlink mode bits ({@code 0120000}) so symlink
     * entries inside an uploaded archive are rejected before extraction.
     */
    private static void rejectZipSymlinksInCentralDirectory(final byte[] zipBytes) {
        final ByteBuffer buf = ByteBuffer.wrap(zipBytes).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 0;
        while (pos + 46 <= zipBytes.length) {
            if (buf.getInt(pos) == ZIP_CENTRAL_HEADER_SIGNATURE) {
                final int nameLen = Short.toUnsignedInt(buf.getShort(pos + 28));
                final int extraLen = Short.toUnsignedInt(buf.getShort(pos + 30));
                final int commentLen = Short.toUnsignedInt(buf.getShort(pos + 32));
                final int externalAttrs = buf.getInt(pos + 38);
                final int unixMode = (externalAttrs >>> 16) & UNIX_FILE_TYPE_MASK;
                if (unixMode == UNIX_SYMLINK_MODE) {
                    throw new ProfileBundle.ValidationException(
                            ERROR_SYMLINK, "Profile archive contains a symbolic link entry");
                }
                final int nextPos = pos + 46 + nameLen + extraLen + commentLen;
                if (nextPos <= pos || nextPos > zipBytes.length) {
                    break;
                }
                pos = nextPos;
            } else {
                pos++;
            }
        }
    }

    private static boolean isZipHeader(final byte[] bytes) {
        if (bytes.length < 4) {
            return false;
        }
        final int magic =
                ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        return magic == ZIP_LOCAL_HEADER_MAGIC;
    }

    private static JsonNode parseJsonOrThrow(final byte[] bytes, final String source) {
        try {
            return JSON.readTree(bytes);
        } catch (IOException failure) {
            throw new ProfileBundle.ValidationException(ERROR_MALFORMED, "Malformed JSON in " + source, failure);
        }
    }

    private static void rejectSymlinkTarget(final Path target) {
        if (Files.isSymbolicLink(target)) {
            throw new ProfileBundle.ValidationException(ERROR_SYMLINK, "Destination path must not be a symlink");
        }
    }
}
