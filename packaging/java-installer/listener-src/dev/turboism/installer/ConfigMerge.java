package dev.turboism.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * config.json read/merge/write for the Java installer (frozen spec
 * "Configuration" contract).
 *
 * Policy:
 *  - absent config: seed from the canonical runtime-config v1 template
 *    (bundled as a resource at /turboism/config.template.json) and apply the
 *    initial plugin selection;
 *  - existing current-schema config: validate the complete v1 value contract,
 *    then update only disabledPlugins when the installer selection changed;
 *  - any other ownable config document (a legacy or future schemaVersion,
 *    unknown fields, or fields carrying invalid values) is normalized to v1:
 *    recognized fields with valid values are carried forward, everything else
 *    is dropped rather than rejected, and the installer plugin selection is
 *    then applied;
 *  - only a document whose {@code format} explicitly declares a different
 *    product is refused, since foreign data must never be rewritten;
 *  - unparseable, oversized (> 64 KiB), symlinked, or escaping config targets
 *    fail closed without truncating the original;
 *  - the read is bounded on the actual bytes (not a raceable size check) and
 *    never follows a symlink;
 *  - writes use a temporary sibling plus an atomic replace only: if atomic
 *    replacement is unsupported or fails, the install aborts and the original
 *    config bytes remain untouched.
 */
final class ConfigMerge {

    static final long MAX_CONFIG_BYTES = 64L * 1024;
    static final String WORKTREE_ID = "turboism-runtime";
    static final String PLUGIN_DIR = "plugins";
    static final String CONFIG_FILE = "config.json";
    /**
     * Single bounded pre-normalization image kept beside {@code config.json}. Normalization drops
     * unknown fields and invalid values, so these bytes are the only record of what the previous
     * build wrote. Retention is exactly one file: a later normalization replaces it.
     */
    static final String CORRUPT_BACKUP_FILE = "config.json.corrupt.bak";

    static final String PLUGIN_JSON_ENTRY = "META-INF/turboism/plugin.json";
    /** Classpath location of the bundled retired-plugin manifest (packaging/retired-plugins.txt). */
    static final String RETIRED_PLUGINS_RESOURCE = "/turboism/retired-plugins.txt";

    private static final java.util.regex.Pattern RETIRED_ID =
            java.util.regex.Pattern.compile("dev\\.turboism\\.plugin\\.[a-z0-9-]+");
    /**
     * Retired or superseded official plugin ids: during a managed upgrade, a JAR below the canonical
     * plugins directory is removed only when its embedded plugin.json id is one of these exact ids;
     * filename alone is never authorization. {@code dev.turboism.plugin.backup} is superseded by
     * {@code dev.turboism.plugin.webdav} (the webdav-backup rename), so an upgraded install loses
     * its stale {@code backup.jar} no matter what that file is now called.
     *
     * <p>The id list is loaded from the single manifest shared with the PowerShell installers and
     * the runtime admission boundary ({@code packaging/retired-plugins.txt}), bundled into this jar
     * at build time. A missing or malformed manifest fails class initialization closed rather than
     * guessing the authorization list.</p>
     */
    static final Set<String> RETIRED_PLUGIN_IDS = loadRetiredPluginIds();

    static final String INSTALLATION_STATE_FILE = "cubism-installations.json";
    static final String TEMPLATE_RESOURCE = "/turboism/config.template.json";
    static final long CURRENT_OPTIMIZATION_DEFAULTS_VERSION = 3L;
    private static final Set<String> ROOT_OPTIMIZATION_FIELDS = Set.of(
            "meshTriangulationHashFix",
            "atlasTileBbox",
            "atlasCacheReuse",
            "meshTriangulationEdgeIndex",
            "atlasLoading",
            "atlasInteractiveRender",
            "triangulationSpatialIndex",
            "modelOpenAcceleration",
            "runtimeExportAcceleration",
            "meshEditAcceleration",
            "memoryLeakMitigation",
            "psdPassThroughBlend",
            "clipMaskPicker",
            "animationBaking");
    private static final Set<String> LEGACY_PROMOTED_DEFAULT_OFF_FIELDS = Set.of(
            "incrementalUpdate",
            "incrementalUpdateAffecters",
            "mesaGlThread",
            "meshInterpolation",
            "shaderUniform",
            "matrixScratch",
            "modelInstanceCoalesce",
            "extendedInterpolationSiblingElision",
            "warpGridInterpolation",
            "warpNormalPointElision",
            "cameraMatrixCache",
            "renderPassTraversal",
            "meshHitTest",
            "sceneHandlerCache",
            "cursorValidationElision",
            "parameterRowRepaint");
    private static final Set<String> LAUNCHER_FIELDS = Set.of(
            "cubismJvm",
            "graalVmPath",
            "gc",
            "zgc",
            "memoryProfile",
            "modelUpdateSkip",
            "incrementalUpdate",
            "incrementalUpdateAffecters",
            "uniformLocationCache",
            "uploadElision",
            "meshSetupElision",
            "inputPathElision",
            "mesaGlThread",
            "asyncReadback",
            "meshInterpolation",
            "shaderUniform",
            "matrixScratch",
            "imageArchiveReuse",
            "floatArrayParseCache",
            "textureUploadPreparation",
            "warpPositionProjection",
            "reinitPairElision",
            "clipMaskDeduplication",
            "clipMaskScissorClear",
            "extendedInterpolationIncrementalSetup",
            "modelInstanceCoalesce",
            "inspectorPropertyBypass",
            "extendedInterpolationSiblingElision",
            "warpGridInterpolation",
            "warpNormalPointElision",
            "cameraMatrixCache",
            "renderPassTraversal",
            "meshHitTest",
            "sceneHandlerCache",
            "cursorValidationElision",
            "parameterRowRepaint",
            "warpDeformEditAcceleration");
    private static final Set<String> BOOLEAN_LAUNCHER_FIELDS = Set.of(
            "zgc",
            "modelUpdateSkip",
            "incrementalUpdate",
            "incrementalUpdateAffecters",
            "uniformLocationCache",
            "uploadElision",
            "meshSetupElision",
            "inputPathElision",
            "mesaGlThread",
            "asyncReadback",
            "meshInterpolation",
            "shaderUniform",
            "matrixScratch",
            "imageArchiveReuse",
            "floatArrayParseCache",
            "textureUploadPreparation",
            "warpPositionProjection",
            "reinitPairElision",
            "clipMaskDeduplication",
            "clipMaskScissorClear",
            "extendedInterpolationIncrementalSetup",
            "modelInstanceCoalesce",
            "inspectorPropertyBypass",
            "extendedInterpolationSiblingElision",
            "warpGridInterpolation",
            "warpNormalPointElision",
            "cameraMatrixCache",
            "renderPassTraversal",
            "meshHitTest",
            "sceneHandlerCache",
            "cursorValidationElision",
            "parameterRowRepaint",
            "warpDeformEditAcceleration");

    static Set<String> rootOptimizationFields() {
        return ROOT_OPTIMIZATION_FIELDS;
    }

    static Set<String> legacyPromotedDefaultOffFields() {
        return LEGACY_PROMOTED_DEFAULT_OFF_FIELDS;
    }

    static Set<String> launcherFields() {
        return LAUNCHER_FIELDS;
    }

    static Set<String> booleanLauncherFields() {
        return BOOLEAN_LAUNCHER_FIELDS;
    }

    static final class ConfigException extends Exception {
        ConfigException(String message) {
            super(message);
        }

        ConfigException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private ConfigMerge() {}

    /**
     * Loads an existing config.json below {@code home}. Returns {@code null}
     * when the file is absent. Throws ConfigException (fail closed) for
     * invalid JSON, oversized files, symlinked files, non-regular files, and
     * targets that resolve outside the install directory.
     */
    static Map<String, Object> loadExisting(Path home) throws ConfigException {
        Path config = configPath(home);
        // NOFOLLOW: a symlink (even one with a missing target) must not be
        // treated as an absent config; it fails closed below.
        if (!Files.exists(config, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        try {
            if (Files.isSymbolicLink(config)) {
                throw new ConfigException("config.json is a symbolic link; refusing to modify it");
            }
            if (!Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS)) {
                throw new ConfigException("config.json is not a regular file");
            }
            Path realHome = home.toRealPath(); // config exists, so home exists
            Path realConfig = config.toRealPath();
            if (!realConfig.startsWith(realHome)) {
                throw new ConfigException("config.json resolves outside the install directory");
            }
            byte[] bytes = readBounded(config);
            Object parsed = BoundedJson.parse(decodeUtf8Strict(bytes));
            if (!(parsed instanceof Map)) {
                throw new ConfigException("config.json root must be a JSON object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) parsed;
            ConfigSchemaNormalizer.requireOwnedFormat(map);
            return map;
        } catch (IOException e) {
            throw new ConfigException("cannot read config.json: " + e.getMessage(), e);
        } catch (BoundedJson.JsonException e) {
            throw new ConfigException("config.json is not valid JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Strict UTF-8 decode of the existing config bytes (R14): malformed or
     * unmappable bytes fail closed through the typed {@link ConfigException}
     * instead of the permissive {@code new String(bytes, UTF_8)} replacement
     * behavior, so a damaged unrelated field can never be silently rewritten
     * or corrupted. The bundled template is build-controlled and keeps the
     * plain decode.
     */
    static String decodeUtf8Strict(byte[] bytes) throws ConfigException {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new ConfigException("config.json is not valid UTF-8: " + e.getMessage(), e);
        }
    }

    /**
     * Bounded, symlink-free read of the config file. The file is opened with
     * NOFOLLOW_LINKS (opening a symlink fails); the read consumes at most
     * MAX_CONFIG_BYTES + 1 bytes from the opened channel, so growth beyond
     * 64 KiB is detected from the bytes actually consumed, not from an earlier
     * channel.size() snapshot: any file (statically or concurrently grown)
     * that still has bytes to read after MAX_CONFIG_BYTES have been consumed
     * fails closed.
     */
    static byte[] readBounded(Path config) throws IOException, ConfigException {
        try (FileChannel channel = FileChannel.open(config, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.allocate((int) MAX_CONFIG_BYTES + 1);
            while (buffer.hasRemaining()) {
                int n = channel.read(buffer);
                if (n < 0) {
                    break;
                }
            }
            if (buffer.position() > MAX_CONFIG_BYTES) {
                throw new ConfigException("config.json exceeds the " + MAX_CONFIG_BYTES
                        + " byte limit: " + buffer.position()
                        + " bytes were consumed without reaching end of file");
            }
            byte[] bytes = new byte[buffer.position()];
            buffer.flip();
            buffer.get(bytes);
            return bytes;
        }
    }

    /**
     * Retires previously installed official plugin JARs below the canonical
     * managed plugins directory ({@code home}/plugins). Deletion is authorized
     * only by the embedded plugin.json id: an entry is removed exactly when it
     * is a regular non-symlink .jar file whose embedded id is retired, no
     * matter what the filename is. Every other entry (symlink, directory,
     * non-JAR file, unreadable JAR, missing/unparsable descriptor, or a
     * different plugin id) is preserved with an actionable stdout diagnostic.
     * Nothing outside {@code home}/plugins is ever inspected or changed.
     *
     * A proven retired JAR that cannot be deleted fails closed through
     * {@link ConfigException} so the install aborts before any config write.
     * Preserved unverifiable entries are not left to config: every valid JAR
     * descriptor carrying a retired id is additionally denied by the runtime's
     * shared PluginJarContract boundary (PLUGIN_RETIRED_ID) before entrypoint
     * loading, on every distribution path.
     */
    static void retireManagedPlugins(Path home) throws ConfigException {
        Path plugins = home.resolve(PLUGIN_DIR);
        if (!Files.exists(plugins, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(plugins) || !Files.isDirectory(plugins, LinkOption.NOFOLLOW_LINKS)) {
            System.out.println("Turboism: preserved plugin directory " + plugins
                    + " (not a plain directory; nothing was deleted)");
            return;
        }
        List<Path> entries;
        try (java.util.stream.Stream<Path> stream = Files.list(plugins)) {
            entries = stream.sorted().toList();
        } catch (IOException e) {
            System.out.println("Turboism: preserved plugin directory " + plugins + " (unreadable: " + e.getMessage()
                    + "; nothing was deleted)");
            return;
        }
        for (Path entry : entries) {
            if (Files.isSymbolicLink(entry)) {
                System.out.println("Turboism: preserved " + entry + " (symbolic link; not verified)");
                continue;
            }
            if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                System.out.println("Turboism: preserved " + entry + " (directory; not a managed plugin JAR)");
                continue;
            }
            if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                System.out.println("Turboism: preserved " + entry + " (not a regular file; not verified)");
                continue;
            }
            String name = entry.getFileName().toString();
            if (!name.endsWith(".jar")) {
                System.out.println("Turboism: preserved " + entry + " (not a .jar; not verified)");
                continue;
            }
            String id = embeddedPluginId(entry);
            if (id == null) {
                System.out.println("Turboism: preserved " + entry + " (no readable retired plugin id in "
                        + PLUGIN_JSON_ENTRY + ")");
                continue;
            }
            if (!RETIRED_PLUGIN_IDS.contains(id)) {
                System.out.println("Turboism: preserved " + entry + " (plugin id " + id + " is not retired)");
                continue;
            }
            try {
                Files.delete(entry);
                System.out.println("Turboism: removed retired plugin " + entry + " (id=" + id + ")");
            } catch (IOException e) {
                throw new ConfigException("cannot delete retired plugin " + entry + ": " + e.getMessage(), e);
            }
        }
    }

    /**
     * Reads the embedded plugin id from a JAR's canonical plugin.json entry.
     * Returns {@code null} (preserve, never delete) for any unreadable,
     * oversized, or non-canonical descriptor.
     */
    static String embeddedPluginId(Path jar) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            java.util.zip.ZipEntry entry = zip.getEntry(PLUGIN_JSON_ENTRY);
            if (entry == null || entry.isDirectory()) {
                return null;
            }
            byte[] bytes;
            try (InputStream in = zip.getInputStream(entry)) {
                ByteBuffer buffer = ByteBuffer.allocate((int) MAX_CONFIG_BYTES + 1);
                byte[] chunk = new byte[4096];
                int total = 0;
                int n;
                while (total <= MAX_CONFIG_BYTES && (n = in.read(chunk)) >= 0) {
                    if ((long) total + n > MAX_CONFIG_BYTES) {
                        return null; // descriptor entry larger than the bound
                    }
                    buffer.put(chunk, 0, n);
                    total += n;
                }
                if (total > MAX_CONFIG_BYTES) {
                    return null;
                }
                bytes = new byte[buffer.position()];
                buffer.flip();
                buffer.get(bytes);
            }
            String text = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            Object parsed = BoundedJson.parse(text);
            if (!(parsed instanceof Map)) {
                return null;
            }
            Object id = ((Map<?, ?>) parsed).get("id");
            return (id instanceof String && !((String) id).isBlank()) ? (String) id : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Bounded managed-launch cleanup shared with the generated Java uninstaller
     * and its regression jar. Takeover records are restored from exact byte
     * backups only when the current shortcut is still the managed bytes (or
     * already the original bytes). Any conflict fails closed before deletion.
     */
    static boolean cleanupManagedState(Path home, Path shortcutDirectory) {
        return ManagedLaunchCleanup.cleanupManagedState(home, shortcutDirectory);
    }

    static long schemaVersion(Map<String, Object> map) throws ConfigException {
        return ConfigSchemaNormalizer.schemaVersion(map);
    }

    /** Validates a parsed runtime-config v1 document using the runtime's persisted value rules. */
    static void validateCurrent(Map<String, Object> map) throws ConfigException {
        ConfigSchemaNormalizer.validateCurrent(map);
    }

    /**
     * Normalizes any ownable config document to the current v1 schema.
     */
    static Map<String, Object> normalizeToCurrent(Map<String, Object> source) throws ConfigException {
        return ConfigSchemaNormalizer.normalizeToCurrent(source);
    }

    /**
     * Migrates unversioned or v1 optimization defaults once toward the current epoch while
     * preserving an explicit {@code OFF} preset or untouched minimal configs.
     */
    static boolean migrateOptimizationDefaults(Map<String, Object> document) {
        return ConfigSchemaNormalizer.migrateOptimizationDefaults(document);
    }
    /**
     * Loads the bundled retired-plugin manifest ({@link #RETIRED_PLUGINS_RESOURCE}).
     * The manifest is the single source shared with the PowerShell installers
     * and the runtime admission boundary; it must contain at least one entry,
     * only exact {@code dev.turboism.plugin.<name>} ids, no duplicates and
     * ASCII-sorted order. Any deviation fails class initialization closed.
     */
    private static Set<String> loadRetiredPluginIds() {
        try (java.io.InputStream in = ConfigMerge.class.getResourceAsStream(RETIRED_PLUGINS_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("bundled retired plugin manifest is missing");
            }
            List<String> ids = new ArrayList<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                String entry = line.strip();
                if (!RETIRED_ID.matcher(entry).matches()) {
                    throw new IllegalStateException("retired plugin manifest contains an invalid entry");
                }
                if (!ids.isEmpty() && ids.get(ids.size() - 1).compareTo(entry) >= 0) {
                    throw new IllegalStateException("retired plugin manifest is not ASCII-sorted and unique");
                }
                ids.add(entry);
            }
            if (ids.isEmpty()) {
                throw new IllegalStateException("retired plugin manifest is empty");
            }
            return Set.copyOf(ids);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read bundled retired plugin manifest", e);
        }
    }

    /**
     * Loads the canonical template bundled with the installer. The template is
     * the single source of truth for fresh-install defaults and is taken from
     * the shared staged payload at build time.
     */
    static Map<String, Object> loadTemplate() throws ConfigException {
        try (java.io.InputStream in = ConfigMerge.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            if (in == null) {
                throw new ConfigException("bundled config template resource is missing");
            }
            byte[] bytes = in.readAllBytes();
            Object parsed = BoundedJson.parse(new String(bytes, StandardCharsets.UTF_8));
            if (!(parsed instanceof Map)) {
                throw new ConfigException("bundled config template root must be a JSON object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) parsed;
            validateCurrent(map);
            return map;
        } catch (IOException e) {
            throw new ConfigException("cannot read bundled config template: " + e.getMessage(), e);
        } catch (BoundedJson.JsonException e) {
            throw new ConfigException("bundled config template is not valid JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Computes the final disabledPlugins list (frozen spec reselection
     * semantics): start from the existing disabled ids, remove every current
     * bundled id (so reselecting a previously disabled bundled plugin enables
     * it), then add the sorted bundled-but-unselected ids. In Lite mode every
     * bundled plugin id counts as unselected. Unrelated (non-bundled) disabled
     * ids remain.
     */
    static List<String> mergeDisabled(Map<String, Object> seed, Set<String> bundled, Set<String> selected, boolean lite)
            throws ConfigException {
        TreeSet<String> disabled = new TreeSet<>();
        Object existing = seed.get("disabledPlugins");
        if (existing != null) {
            if (!(existing instanceof List)) {
                throw new ConfigException("existing disabledPlugins is not an array");
            }
            for (Object entry : (List<?>) existing) {
                if (!(entry instanceof String) || ((String) entry).isEmpty()) {
                    throw new ConfigException("existing disabledPlugins contains a non-string or empty id");
                }
                disabled.add((String) entry);
            }
        }
        disabled.removeAll(bundled);
        for (String id : bundled) {
            if (lite || !selected.contains(id)) {
                disabled.add(id);
            }
        }
        // Retired ids are pruned even when no current bundle carries them. This
        // is safe because the runtime's shared PluginJarContract boundary denies
        // every valid JAR descriptor carrying a retired id (PLUGIN_RETIRED_ID)
        // before entrypoint loading on every distribution path, including
        // NSIS/manual/renamed leftovers this installer cannot verify or delete.
        // Config alone does not keep stale retired JARs inactive; the runtime
        // admission boundary does.
        disabled.removeAll(RETIRED_PLUGIN_IDS);
        return new ArrayList<>(disabled);
    }

    /** True when the persisted disabled plugin set already equals the requested selection. */
    static boolean disabledSelectionMatches(Map<String, Object> seed, List<String> disabled) throws ConfigException {
        final TreeSet<String> current = new TreeSet<>();
        if (seed.containsKey("disabledPlugins")) {
            current.addAll(ConfigSchemaNormalizer.requireStringList(seed.get("disabledPlugins"), "disabledPlugins"));
        }
        return current.equals(new TreeSet<>(disabled));
    }

    /**
     * Builds the final config object by preserving every user-owned field and
     * changing only the installer selection field. An empty disabled set is
     * represented by omission, matching the canonical fresh template.
     */
    static Map<String, Object> applyPolicy(Map<String, Object> seed, List<String> disabled) {
        Map<String, Object> merged = new LinkedHashMap<>(seed);
        if (disabled.isEmpty()) {
            merged.remove("disabledPlugins");
        } else {
            merged.put("disabledPlugins", List.copyOf(disabled));
        }
        return merged;
    }

    /**
     * Atomic write of the merged config to {@code home}/config.json: a
     * temporary sibling is written first, then moved over the target with
     * ATOMIC_MOVE together with REPLACE_EXISTING only. If the atomic move is
     * unsupported or fails, the original config bytes are untouched and the
     * install fails closed; there is deliberately no non-atomic fallback.
     */
    static void write(Path home, Map<String, Object> config) throws IOException, ConfigException {
        if (home == null) {
            throw new ConfigException("install path is not set");
        }
        validateCurrent(config);
        String json = BoundedJson.serialize(config) + "\n";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_CONFIG_BYTES) {
            throw new ConfigException("updated config.json exceeds 64 KiB");
        }
        Files.createDirectories(home);
        Path target = configPath(home);
        Path tmp = home.resolve(".config.json.tmp" + Long.toHexString(System.nanoTime()));
        try {
            Files.write(tmp, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                throw new ConfigException("atomic replace of config.json is not supported: " + e.getMessage(), e);
            } catch (IOException | RuntimeException e) {
                throw new ConfigException("atomic replace of config.json failed: " + e.getMessage(), e);
            }
        } catch (IOException | ConfigException e) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // best effort cleanup of the temporary sibling
            }
            throw e;
        }
    }

    /**
     * Keeps one pre-normalization image of {@code home/config.json} before the installer replaces a
     * document that failed the strict v1 contract. {@link #normalizeToCurrent} drops unknown fields
     * and invalid values, so the original bytes are the only record of the previous document.
     *
     * <p>The image is the sibling {@code config.json.corrupt.bak}, published through a temporary
     * sibling plus an atomic move (falling back to a plain replacing move when the file system
     * refuses {@code ATOMIC_MOVE}) so retention stays exactly one file rather than a growing
     * history. It is best effort: a failure prints one diagnostic line and never aborts the
     * install, and neither a symlinked source nor a symlinked/non-regular target is ever followed
     * or replaced.</p>
     */
    static void preservePreNormalizeBackup(Path home) {
        if (home == null) {
            return;
        }
        final Path config = configPath(home);
        final Path backup = home.resolve(CORRUPT_BACKUP_FILE);
        try {
            if (!Files.exists(config, LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(config)
                    || !Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            if (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)
                    && (Files.isSymbolicLink(backup) || !Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS))) {
                System.out.println("TURBOISM_CONFIG skipped pre-normalize backup: " + CORRUPT_BACKUP_FILE
                        + " is not an ordinary file");
                return;
            }
            final byte[] original = readBounded(config);
            final Path tmp = home.resolve(".config.json.corrupt.bak.tmp" + Long.toHexString(System.nanoTime()));
            try {
                Files.write(tmp, original, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                try {
                    Files.move(tmp, backup, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(tmp, backup, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | RuntimeException failure) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // best effort cleanup of the temporary sibling
                }
                throw failure;
            }
        } catch (IOException | ConfigException | RuntimeException failure) {
            System.out.println("TURBOISM_CONFIG pre-normalize backup failed: " + failure.getMessage());
        }
    }

    static Path configPath(Path home) {
        return home.resolve(CONFIG_FILE);
    }
}
