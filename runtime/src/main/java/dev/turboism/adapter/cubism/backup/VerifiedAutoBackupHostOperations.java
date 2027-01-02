package dev.turboism.adapter.cubism.backup;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.AutoBackupAliases;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.File;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/**
 * Exact-version verified host operations over the native auto-backup manager
 * ({@code com.live2d.cubism.util.a} = CEAutobackupManager) and its pack /
 * file-content surface.
 *
 * <p>Safety guarantees:</p>
 * <ul>
 *   <li>Every selector used by an operation resolves BEFORE the first mutation,
 *       so a missing or drifted selector tuple can never leave partial host state.</li>
 *   <li>{@code applySettings} applies the target through the manager setters,
 *       reads the values back, and verifies the readback equals the target; the
 *       caller (coordinator) restores the observed originals through the same
 *       verified path on failure, so an unverified rollback fails closed.</li>
 *   <li>{@code triggerBackupNow} attaches the current complete pack idempotently
 *       (the host ignores a re-attached pack) and then invokes {@code h()}
 *       (updateAutoBackup); without a pack it fails closed.</li>
 *   <li>The forbidden members {@code e()}, {@code d()}, {@code f()}, {@code g()},
 *       {@code j()} and {@code a(ZI)V} are never mapped or invoked.</li>
 * </ul>
 */
public final class VerifiedAutoBackupHostOperations implements AutoBackupAdapter.HostOperations {

    /** Backup artifact timestamp pattern: {@code yyyy_MMdd_HHmmss} (host h() naming). */
    static final DateTimeFormatter BACKUP_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy_MMdd_HHmmss");

    /** Bounded WatchService retry budget for background backup file copy (host may briefly hold the file). */
    static final long COPY_RETRY_TIMEOUT_MILLIS = 400L;

    @FunctionalInterface
    interface FileCopier {
        void copy(Path source, Path target) throws IOException;
    }

    @FunctionalInterface
    interface WatchServiceFactory {
        WatchService openAndRegister(Path directory) throws IOException;
    }

    private static final FileCopier DEFAULT_COPIER = (source, target) ->
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);

    private static final WatchServiceFactory DEFAULT_WATCH_SERVICE_FACTORY = directory -> {
        final WatchService watchService = directory.getFileSystem().newWatchService();
        try {
            directory.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.OVERFLOW);
            return watchService;
        } catch (IOException | RuntimeException failure) {
            closeWatchService(watchService);
            throw failure;
        }
    };

    private final VerifiedMemberResolver resolver;
    private final Object callSitesLock = new Object();
    private volatile GeneratedAutoBackupCallSites callSites;

    /**
     * Creates a new {@code VerifiedAutoBackupHostOperations} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedAutoBackupHostOperations(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    private GeneratedAutoBackupCallSites callSites() {
        GeneratedAutoBackupCallSites bound = this.callSites;
        if (bound == null) {
            synchronized (callSitesLock) {
                bound = this.callSites;
                if (bound == null) {
                    bound = GeneratedAutoBackupCallSites.bind(resolver);
                    this.callSites = bound;
                }
            }
        }
        return bound;
    }

    @Override
    public AutoBackupAdapter.Snapshot settings() {
        requireResolvable(
                AutoBackupAliases.MANAGER_CLASS,
                AutoBackupAliases.MANAGER_INSTANCE,
                AutoBackupAliases.IS_ENABLED,
                AutoBackupAliases.GET_INTERVAL_MINUTE,
                AutoBackupAliases.GET_MAX_MB,
                AutoBackupAliases.BACKUP_DIR);
        final GeneratedAutoBackupCallSites sites = callSites();
        final Object manager = manager(sites);
        final boolean enabled = (Boolean)
                requireHandle(sites.isEnabled(), AutoBackupAliases.IS_ENABLED).invoke(manager);
        final int interval = (Integer) requireHandle(sites.getIntervalMinute(), AutoBackupAliases.GET_INTERVAL_MINUTE)
                .invoke(manager);
        final int maxMB = (Integer)
                requireHandle(sites.getMaxMb(), AutoBackupAliases.GET_MAX_MB).invoke(manager);
        final File backupDir = (File)
                requireHandle(sites.backupDir(), AutoBackupAliases.BACKUP_DIR).invoke(manager);
        return new AutoBackupAdapter.Snapshot(enabled, interval, maxMB, backupDir);
    }

    @Override
    public AutoBackupAdapter.Snapshot applySettings(final AutoBackupAdapter.Snapshot target) {
        Objects.requireNonNull(target, "target");
        requireResolvable(
                AutoBackupAliases.MANAGER_CLASS,
                AutoBackupAliases.MANAGER_INSTANCE,
                AutoBackupAliases.IS_ENABLED,
                AutoBackupAliases.SET_ENABLED,
                AutoBackupAliases.SET_INTERVAL_MINUTE,
                AutoBackupAliases.GET_INTERVAL_MINUTE,
                AutoBackupAliases.SET_MAX_MB,
                AutoBackupAliases.GET_MAX_MB,
                AutoBackupAliases.BACKUP_DIR);
        final GeneratedAutoBackupCallSites sites = callSites();
        final Object manager = manager(sites);
        requireHandle(sites.setEnabled(), AutoBackupAliases.SET_ENABLED).invoke(manager, target.enabled());
        requireHandle(sites.setIntervalMinute(), AutoBackupAliases.SET_INTERVAL_MINUTE)
                .invoke(manager, target.intervalMinutes());
        requireHandle(sites.setMaxMb(), AutoBackupAliases.SET_MAX_MB).invoke(manager, target.maxMB());
        final AutoBackupAdapter.Snapshot readback = settings();
        if (!matches(target, readback)) {
            throw new IllegalStateException("auto-backup settings readback does not match the applied target");
        }
        return readback;
    }

    @Override
    public List<AutoBackupAdapter.Document> documents() {
        requireResolvable(
                AutoBackupAliases.MANAGER_CLASS,
                AutoBackupAliases.MANAGER_INSTANCE,
                AutoBackupAliases.APP_CONTROLLER_CLASS,
                AutoBackupAliases.APP_CONTROLLER_GET_COMPLETE_PACK,
                AutoBackupAliases.COMPLETE_PACK_CLASS,
                AutoBackupAliases.COMPLETE_PACK_FILE_CONTENTS,
                AutoBackupAliases.FILE_CONTENT_CLASS,
                AutoBackupAliases.FILE_CONTENT_LAST_AUTO_BACKUP_TIME,
                AutoBackupAliases.FILE_CONTENT_LAST_SAVED_TIME,
                AutoBackupAliases.FILE_CONTENT_MODIFIED_AFTER_SAVING,
                AutoBackupAliases.FILE_CONTENT_FILE,
                AutoBackupAliases.APP_CONTROLLER_INSTANCE);
        final GeneratedAutoBackupCallSites sites = callSites();
        final Object app = requireHandle(sites.appControllerInstance(), AutoBackupAliases.APP_CONTROLLER_INSTANCE)
                .invokeStatic();
        if (app == null) {
            return List.of();
        }
        final Object pack = requireHandle(
                        sites.appControllerGetCompletePack(), AutoBackupAliases.APP_CONTROLLER_GET_COMPLETE_PACK)
                .invoke(app);
        if (pack == null) {
            return List.of();
        }
        final List<?> contents =
                (List<?>) requireHandle(sites.completePackFileContents(), AutoBackupAliases.COMPLETE_PACK_FILE_CONTENTS)
                        .invoke(pack);
        if (contents == null) {
            return List.of();
        }
        final var fileSite = requireHandle(sites.fileContentFile(), AutoBackupAliases.FILE_CONTENT_FILE);
        final var lastAutoBackupSite = requireHandle(
                sites.fileContentLastAutoBackupTime(), AutoBackupAliases.FILE_CONTENT_LAST_AUTO_BACKUP_TIME);
        final var lastSavedSite =
                requireHandle(sites.fileContentLastSavedTime(), AutoBackupAliases.FILE_CONTENT_LAST_SAVED_TIME);
        final var modifiedSite = requireHandle(
                sites.fileContentModifiedAfterSaving(), AutoBackupAliases.FILE_CONTENT_MODIFIED_AFTER_SAVING);
        final List<AutoBackupAdapter.Document> documents = new ArrayList<>();
        for (Object content : contents) {
            if (content == null) {
                continue;
            }
            final File file = (File) fileSite.invoke(content);
            final String name = file == null ? "unnamed" : file.getName();
            final long lastAutoBackup = (Long) lastAutoBackupSite.invoke(content);
            final long lastSaved = (Long) lastSavedSite.invoke(content);
            final boolean modified = (Boolean) modifiedSite.invoke(content);
            documents.add(new AutoBackupAdapter.Document(name, file, lastAutoBackup, lastSaved, modified));
        }
        return List.copyOf(documents);
    }

    @Override
    public void triggerBackupNow() {
        requireResolvable(
                AutoBackupAliases.MANAGER_CLASS,
                AutoBackupAliases.MANAGER_INSTANCE,
                AutoBackupAliases.ATTACH_PACK,
                AutoBackupAliases.UPDATE,
                AutoBackupAliases.APP_CONTROLLER_CLASS,
                AutoBackupAliases.APP_CONTROLLER_GET_COMPLETE_PACK,
                AutoBackupAliases.COMPLETE_PACK_CLASS,
                AutoBackupAliases.APP_CONTROLLER_INSTANCE);
        final GeneratedAutoBackupCallSites sites = callSites();
        final Object app = requireHandle(sites.appControllerInstance(), AutoBackupAliases.APP_CONTROLLER_INSTANCE)
                .invokeStatic();
        final Object pack = app == null
                ? null
                : requireHandle(
                                sites.appControllerGetCompletePack(),
                                AutoBackupAliases.APP_CONTROLLER_GET_COMPLETE_PACK)
                        .invoke(app);
        if (pack == null) {
            throw new IllegalStateException("auto-backup cannot trigger without an attached complete pack");
        }
        // Idempotent attach: the host manager ignores a pack that is already mounted.
        final Object manager = manager(sites);
        requireHandle(sites.attachPack(), AutoBackupAliases.ATTACH_PACK).invoke(manager, pack);
        requireHandle(sites.update(), AutoBackupAliases.UPDATE).invoke(manager);
    }

    @Override
    public File resolveDocumentFile(final File matchFile, final List<String> documentUids) {
        Objects.requireNonNull(matchFile, "matchFile");
        Objects.requireNonNull(documentUids, "documentUids");
        requireResolvable(
                AutoBackupAliases.DOCUMENT_UID_MODELING,
                AutoBackupAliases.SCENE_DOCS,
                AutoBackupAliases.DOCUMENT_UID_SCENE,
                AutoBackupAliases.MANAGER_CLASS,
                AutoBackupAliases.MANAGER_INSTANCE,
                AutoBackupAliases.APP_CONTROLLER_CLASS,
                AutoBackupAliases.APP_CONTROLLER_GET_COMPLETE_PACK,
                AutoBackupAliases.COMPLETE_PACK_CLASS,
                AutoBackupAliases.COMPLETE_PACK_FILE_CONTENTS,
                AutoBackupAliases.FILE_CONTENT_CLASS,
                AutoBackupAliases.FILE_CONTENT_FILE,
                AutoBackupAliases.APP_CONTROLLER_INSTANCE);
        final GeneratedAutoBackupCallSites sites = callSites();
        final Object app = requireHandle(sites.appControllerInstance(), AutoBackupAliases.APP_CONTROLLER_INSTANCE)
                .invokeStatic();
        final Object pack = app == null
                ? null
                : requireHandle(
                                sites.appControllerGetCompletePack(),
                                AutoBackupAliases.APP_CONTROLLER_GET_COMPLETE_PACK)
                        .invoke(app);
        if (pack == null) {
            throw new IllegalStateException("auto-backup save-triggered backup requires an attached complete pack");
        }
        final List<?> contents =
                (List<?>) requireHandle(sites.completePackFileContents(), AutoBackupAliases.COMPLETE_PACK_FILE_CONTENTS)
                        .invoke(pack);
        if (contents == null) {
            return null;
        }
        final var fileSite = requireHandle(sites.fileContentFile(), AutoBackupAliases.FILE_CONTENT_FILE);
        if (!documentUids.isEmpty()) {
            // UID matching first: the saved snapshot carries stable document UIDs
            // (host getDocumentUID), while the pack file base name can differ
            // (e.g. the runner renames the fixture). First UID hit wins.
            for (Object content : contents) {
                if (content == null) {
                    continue;
                }
                if (uidMatches(sites, content, documentUids)) {
                    final File source = (File) fileSite.invoke(content);
                    if (source == null) {
                        throw new IllegalStateException("auto-backup source file is unavailable: <null>");
                    }
                    return source;
                }
            }
        }
        // Fallback: name/path matching (also used when the saved UID list is empty).
        for (Object content : contents) {
            if (content == null) {
                continue;
            }
            final File file = (File) fileSite.invoke(content);
            if (!matches(file, matchFile)) {
                continue;
            }
            return file;
        }
        return null; // no match: the coordinator fails closed
    }

    /**
     * UID matching for one pack file content: modeling compares its own
     * {@code getDocumentUID} (5.1.00+) or {@code getFileContentInstanceGuid} (5.0.x),
     * animation compares either the content's own {@code getFileContentInstanceGuid}
     * (5.0.x) or each scene's UID from {@code getSceneDocs} (5.1.00+); game-data has
     * no UID mapping and never matches here.
     */
    private boolean uidMatches(
            final GeneratedAutoBackupCallSites sites, final Object content, final List<String> documentUids) {
        if (isOwnerInstance(AutoBackupAliases.DOCUMENT_UID_MODELING, content)) {
            final String uid =
                    extractUidString(requireHandle(sites.documentUidModeling(), AutoBackupAliases.DOCUMENT_UID_MODELING)
                            .invoke(content));
            return uid != null && documentUids.contains(uid);
        }
        if (isOwnerInstance(AutoBackupAliases.DOCUMENT_UID_SCENE, content)) {
            final String uid =
                    extractUidString(requireHandle(sites.documentUidScene(), AutoBackupAliases.DOCUMENT_UID_SCENE)
                            .invoke(content));
            return uid != null && documentUids.contains(uid);
        }
        if (isOwnerInstance(AutoBackupAliases.SCENE_DOCS, content)) {
            final Object sceneDocs = requireHandle(sites.sceneDocs(), AutoBackupAliases.SCENE_DOCS)
                    .invoke(content);
            if (sceneDocs instanceof Iterable<?> iterable) {
                final var sceneUidSite = requireHandle(sites.documentUidScene(), AutoBackupAliases.DOCUMENT_UID_SCENE);
                for (Object scene : iterable) {
                    if (scene == null) {
                        continue;
                    }
                    final String uid = extractUidString(sceneUidSite.invoke(scene));
                    if (uid != null && documentUids.contains(uid)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String extractUidString(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String text) {
            return text;
        }
        // Cubism 5.0.x returns FileContentInstanceGuid (subclass of com.live2d.type.Guid)
        // which exposes public String getUuidString().
        try {
            final Object uuid = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(raw.getClass(), hostSymbol("guid.getUuidString")), raw);
            if (uuid instanceof String text) {
                return text;
            }
        } catch (ReflectiveOperationException ignored) {
            // Fall through to String.valueOf below.
        }
        return raw.toString();
    }

    /**
     * Silent-by-construction background backup copy: by the time the save hook
     * fires the host has already written the document to its original file, so
     * the backup is a pure file copy performed off the Swing EDT — no
     * saveDocument, no host UI, no reference switch. The artifact is a TEMPORARY
     * file (created under a {@code turboism-backup-} temp directory with the
     * regular {@code <name>_backup<ts>.<ext>} name): the plugin uploads it and
     * discards it through its artifact handle, so no backup file ever remains in
     * the host backup directory. If the initial copy fails transiently because
     * the host still holds the file handle, retries are driven by
     * {@link WatchService} notifications within a bounded timeout; any failure
     * cleans up the temporary directory and fails closed.
     */
    static File copyBackupFile(final File source, final long timestampMillis) {
        return copyBackupFile(
                source, timestampMillis, COPY_RETRY_TIMEOUT_MILLIS, DEFAULT_COPIER, DEFAULT_WATCH_SERVICE_FACTORY);
    }

    static File copyBackupFile(
            final File source,
            final long timestampMillis,
            final long retryTimeoutMillis,
            final FileCopier copier,
            final WatchServiceFactory watchServiceFactory) {
        Objects.requireNonNull(copier, "copier");
        Objects.requireNonNull(watchServiceFactory, "watchServiceFactory");
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("auto-backup file copy must not run on the EDT");
        }
        if (source == null || !source.isFile()) {
            throw new IllegalStateException(
                    "auto-backup source file is unavailable: " + (source == null ? "<null>" : source));
        }
        final String name = source.getName();
        final String base = baseName(name);
        final String ext = extension(name);
        final String stamp =
                BACKUP_TIMESTAMP.format(Instant.ofEpochMilli(timestampMillis).atZone(ZoneId.systemDefault()));
        final Path tempDir;
        try {
            tempDir = Files.createTempDirectory("turboism-backup-");
        } catch (IOException failure) {
            throw new IllegalStateException("auto-backup temp backup directory unavailable", failure);
        }
        final Path sourcePath = source.toPath().toAbsolutePath();
        final Path target = tempDir.resolve(base + "_backup" + stamp + (ext.isEmpty() ? "" : "." + ext));
        boolean succeeded = false;
        try {
            IOException last;
            try {
                copier.copy(sourcePath, target);
                succeeded = true;
                return target.toFile();
            } catch (IOException failure) {
                last = failure;
            }
            final Path parentDir = sourcePath.getParent();
            final Path sourceName = sourcePath.getFileName();
            if (retryTimeoutMillis <= 0L || parentDir == null || sourceName == null || !Files.isDirectory(parentDir)) {
                throw new IllegalStateException("auto-backup copy failed: " + source + " -> " + target, last);
            }
            final WatchService watchService;
            try {
                watchService = watchServiceFactory.openAndRegister(parentDir);
            } catch (IOException | UnsupportedOperationException watchFailure) {
                last.addSuppressed(watchFailure);
                throw new IllegalStateException("auto-backup copy failed: " + source + " -> " + target, last);
            }
            if (watchService == null) {
                throw new IllegalStateException("auto-backup copy failed: " + source + " -> " + target, last);
            }
            try {
                // Retry once after WatchService registration to close the window
                // between the initial failed copy and watch registration.
                try {
                    copier.copy(sourcePath, target);
                    succeeded = true;
                    return target.toFile();
                } catch (IOException failure) {
                    last = failure;
                }
                final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(retryTimeoutMillis);
                while (true) {
                    final long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        break;
                    }
                    final WatchKey key;
                    try {
                        key = watchService.poll(remainingNanos, TimeUnit.NANOSECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("auto-backup copy interrupted", interrupted);
                    } catch (ClosedWatchServiceException closed) {
                        last.addSuppressed(closed);
                        throw new IllegalStateException("auto-backup copy failed: " + source + " -> " + target, last);
                    }
                    if (key == null) {
                        break;
                    }
                    boolean shouldRetry = false;
                    for (final WatchEvent<?> event : key.pollEvents()) {
                        final WatchEvent.Kind<?> kind = event.kind();
                        if (kind == StandardWatchEventKinds.OVERFLOW) {
                            shouldRetry = true;
                        } else if (kind == StandardWatchEventKinds.ENTRY_CREATE
                                || kind == StandardWatchEventKinds.ENTRY_MODIFY) {
                            final Object context = event.context();
                            if (context instanceof Path relative && sourceName.equals(relative)) {
                                shouldRetry = true;
                            }
                        }
                    }
                    final boolean valid = key.reset();
                    if (shouldRetry) {
                        try {
                            copier.copy(sourcePath, target);
                            succeeded = true;
                            return target.toFile();
                        } catch (IOException failure) {
                            last = failure;
                        }
                    }
                    if (!valid) {
                        break;
                    }
                }
                // Final attempt before failing closed (covers missed events or timeout boundary).
                try {
                    copier.copy(sourcePath, target);
                    succeeded = true;
                    return target.toFile();
                } catch (IOException failure) {
                    last = failure;
                }
                throw new IllegalStateException("auto-backup copy failed: " + source + " -> " + target, last);
            } finally {
                closeWatchService(watchService);
            }
        } finally {
            if (!succeeded) {
                cleanupTempDir(tempDir, target);
            }
        }
    }

    private static void closeWatchService(final WatchService watchService) {
        if (watchService == null) {
            return;
        }
        try {
            watchService.close();
        } catch (IOException ignored) {
            // Best-effort cleanup in finally.
        }
    }

    private static void cleanupTempDir(final Path tempDir, final Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // Best-effort cleanup of partial target file.
        }
        try {
            Files.deleteIfExists(tempDir);
        } catch (IOException ignored) {
            // Best-effort cleanup of temp directory.
        }
    }

    private boolean isOwnerInstance(final String alias, final Object content) {
        final StaticSelector selector = resolver.verifiedSelector(alias);
        try {
            final Class<?> owner = HostClassCache.load(
                    resolver.hostClassLoader(), selector.ownerInternalName().replace('/', '.'), false);
            return owner.isInstance(content);
        } catch (ClassNotFoundException | LinkageError failure) {
            throw new IllegalStateException("verified saveDocument owner cannot be loaded for alias " + alias, failure);
        }
    }

    private static boolean matches(final File contentFile, final File matchFile) {
        if (contentFile == null) {
            return false;
        }
        final String contentName = contentFile.getName();
        final String matchName = matchFile.getName();
        if (contentName.equalsIgnoreCase(matchName)) {
            return true;
        }
        if (baseName(contentName).equalsIgnoreCase(baseName(matchName))) {
            return true;
        }
        final String contentPath = normalize(contentFile.getPath());
        final String matchPath = normalize(matchFile.getPath());
        return contentPath.endsWith(matchPath) || matchPath.endsWith(contentPath);
    }

    private static String baseName(final String name) {
        final int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String extension(final String name) {
        final int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1) : "";
    }

    private static String normalize(final String value) {
        return value.replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    private Object manager(final GeneratedAutoBackupCallSites sites) {
        return requireHandle(sites.managerInstance(), AutoBackupAliases.MANAGER_INSTANCE)
                .readStatic();
    }

    private <T> T requireHandle(final T handle, final String alias) {
        if (handle == null) {
            resolver.verifiedSelector(alias);
            throw new IllegalStateException("verified auto-backup handle is unavailable for alias " + alias);
        }
        return handle;
    }

    private static boolean matches(final AutoBackupAdapter.Snapshot expected, final AutoBackupAdapter.Snapshot actual) {
        return expected.enabled() == actual.enabled()
                && expected.intervalMinutes() == actual.intervalMinutes()
                && expected.maxMB() == actual.maxMB();
    }

    /**
     * Resolves every selector the operation may need BEFORE the first mutation.
     * A missing or drifted alias throws before any host state can change.
     */
    private void requireResolvable(final String... aliases) {
        for (String alias : aliases) {
            final StaticSelector selector = resolver.verifiedSelector(alias);
            switch (selector.kind()) {
                case METHOD -> {
                    if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
                        resolver.bindStatic(alias);
                    } else {
                        resolver.bind(alias);
                    }
                }
                case FIELD -> {
                    if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
                        throw new IllegalStateException(
                                "instance-field alias is not supported by auto-backup operations: " + alias);
                    }
                    resolver.bindStaticField(alias);
                }
                case CONSTRUCTOR, CLASS -> {
                    try {
                        HostClassCache.load(
                                resolver.hostClassLoader(),
                                selector.ownerInternalName().replace('/', '.'),
                                false);
                    } catch (ClassNotFoundException | LinkageError failure) {
                        throw new IllegalStateException(
                                "verified host type cannot be loaded for alias " + alias, failure);
                    }
                }
            }
        }
    }
}
