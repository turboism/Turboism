package dev.turboism.update;

import dev.turboism.core.io.PrivateAclSupport;
import dev.turboism.core.io.Sha256;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Private resource cache. POSIX uses owner-only permission bits; Windows uses an owner/SYSTEM/Administrators-only
 * ACL. Both are static checks, not a sandbox against a hostile process running as the same user. Content is always
 * re-hashed before use, and cache files are replaced (never rewritten in place), so a pre-planted link cannot
 * change what is verified or installed.
 */
final class FrameworkUpdateCache implements AutoCloseable {
    private static final byte[] MARKER =
            "turboism-framework-resource-cache-v1\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    static final long DEFAULT_QUOTA = 2L * 1024 * 1024 * 1024;
    private static final long MAX_QUOTA_BYTES = 4L * 1024 * 1024 * 1024;
    private static final long MAX_PAYLOAD_BYTES = 1024L * 1024 * 1024;
    private static final long MIN_FREE_DISK_HEADROOM_BYTES = 1024L * 1024;
    private static final int MAX_CACHE_ENTRIES = 4096;
    private static final int MAX_ETAG_BYTES = 512;
    private static final String OWNER_FILE_NAME = "owner";
    private static final String WRITER_LOCK_FILE_NAME = "writer.lock";
    private static final String ETAG_TEMP_FILE_NAME = "etag-writing";
    private static final String POSIX_DIRECTORY_PERMISSIONS = "rwx------";
    private static final String POSIX_FILE_PERMISSIONS = "rw-------";
    private static final String CACHE_NOT_PRIVATE_PREFIX = "Cache is not private: ";
    private static final String UNSAFE_CACHE_FILE_MISSING_PREFIX = "Unsafe cache file (missing): ";
    private static final String UNSAFE_CACHE_FILE_NON_REGULAR_PREFIX = "Unsafe cache file (non-regular): ";
    private static final String CACHE_WRITER_ACTIVE_MESSAGE = "Cache writer already active";
    private static final List<String> CACHE_UNAVAILABLE_PREFIXES = List.of(
            CACHE_NOT_PRIVATE_PREFIX,
            UNSAFE_CACHE_FILE_MISSING_PREFIX,
            UNSAFE_CACHE_FILE_NON_REGULAR_PREFIX,
            "Hard-linked cache file",
            "Cache file owner mismatch",
            "Unrecognized cache ownership",
            "Unsafe cache ancestor",
            "Cache parent missing",
            "Too many cache entries",
            "Cache entry limit reached",
            "Cache record missing or oversized",
            "Oversized cache validator",
            "Cache quota or disk space exhausted",
            "Private cache requires POSIX permissions or ACL support");
    private static final Pattern TASK_NAME_PATTERN = Pattern.compile("task-[a-f0-9]{64}\\.(json|writing)");
    private static final Pattern CACHE_ENTRY_PATTERN =
            Pattern.compile("(document|object)-[a-f0-9]{64}\\.(part|etag|verified)");
    private static final Set<String> VALID_SUFFIXES = Set.of("part", "etag", "verified");

    @FunctionalInterface
    interface Faults {
        void hit(String point) throws IOException;
    }

    private final long quota;
    private final Faults faults;
    private final Set<String> sessionPins = new HashSet<>();
    private final Path root;
    private final boolean posix;
    private final FrameworkUpdateLock lock;

    FrameworkUpdateCache(final Path requested) throws IOException {
        this(requested, DEFAULT_QUOTA, ignored -> {});
    }

    FrameworkUpdateCache(final Path requested, final long quota, final Faults faults) throws IOException {
        if (quota <= 0 || quota > MAX_QUOTA_BYTES) throw new IllegalArgumentException("Invalid cache quota");
        this.quota = quota;
        this.faults = faults;
        root = requested.toAbsolutePath().normalize();
        directoryChain(root.getParent());
        posix = Files.getFileStore(root.getParent()).supportsFileAttributeView("posix");
        if (!posix && !Files.getFileStore(root.getParent()).supportsFileAttributeView("acl")) {
            throw new IOException("Private cache requires POSIX permissions or ACL support");
        }
        final BasicFileAttributes existing = attributes(root);
        final Path ownerPath = root.resolve(OWNER_FILE_NAME);
        if (existing == null) {
            if (posix) {
                Files.createDirectory(
                        root,
                        PosixFilePermissions.asFileAttribute(
                                PosixFilePermissions.fromString(POSIX_DIRECTORY_PERMISSIONS)));
            } else {
                Files.createDirectory(root);
                restrictAcl(root);
            }
            create(ownerPath);
            Files.write(ownerPath, MARKER, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        }
        directoryChain(root);
        if (existing != null && !posix) {
            repairWindowsCachePermissionsIfOwned(ownerPath);
        }
        privatePermissions(root, true);
        file(ownerPath);
        if (Files.size(ownerPath) != MARKER.length || !Arrays.equals(readMarker(ownerPath), MARKER)) {
            throw new IOException("Unrecognized cache ownership");
        }
        if (existing == null) {
            forceFile(ownerPath);
            forceDirectory();
            forceDirectory(root.getParent());
        }
        final Path lockPath = root.resolve(WRITER_LOCK_FILE_NAME);
        if (attributes(lockPath) == null) {
            create(lockPath);
        } else if (!posix) {
            repairWindowsControlFileIfOwned(lockPath);
        }
        file(lockPath);
        try {
            lock = FrameworkUpdateLock.acquireFile(lockPath);
        } catch (IOException failure) {
            throw new IOException(CACHE_WRITER_ACTIVE_MESSAGE, failure);
        }
        if (existing != null && !posix) {
            evictNonPrivateWindowsCacheEntries();
        }
    }

    private static byte[] readMarker(final Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            return input.readNBytes(MARKER.length + 1);
        }
    }

    static void installationAncestors(final Path path) throws IOException {
        Path current = path.getRoot();
        for (final Path component : path) {
            current = current.resolve(component);
            final BasicFileAttributes a = UpdateFileSupport.ancestorAttributesIfPresent(current);
            if (a == null) return;
            if (!a.isDirectory() || a.isSymbolicLink() || a.isOther()) {
                throw new IOException("Unsafe installation ancestor");
            }
        }
    }

    /**
     * Deletes an emptied managed cache root so the cache constructor can reinitialize it cleanly.
     *
     * <p>External disk cleaners can remove files inside the dedicated self-update cache while leaving
     * the directory behind without its ownership marker. Non-empty, foreign-owned, or non-directory
     * paths are left untouched so {@link FrameworkUpdateCache} still fails closed.</p>
     */
    static void pruneEmptyManagedRoot(final Path requested) throws IOException {
        final Path normalized = requested.toAbsolutePath().normalize();
        final Path parent = normalized.getParent();
        directoryChain(parent);
        final BasicFileAttributes a = attributes(normalized);
        if (a == null || !a.isDirectory() || a.isSymbolicLink() || a.isOther()) {
            return;
        }
        final boolean isPosix = Files.getFileStore(parent).supportsFileAttributeView("posix");
        final UserPrincipal parentOwner = Files.getOwner(parent, LinkOption.NOFOLLOW_LINKS);
        final UserPrincipal rootOwner = Files.getOwner(normalized, LinkOption.NOFOLLOW_LINKS);
        final Optional<UserPrincipal> parentAdminActiveUser =
                isPosix ? Optional.empty() : PrivateAclSupport.currentUserIfOwnerIsAdministrators(parent, parentOwner);
        if (!PrivateAclSupport.isCompatibleChildOwner(isPosix, rootOwner, parentOwner, parentAdminActiveUser)) {
            return;
        }
        try (var entries = Files.newDirectoryStream(normalized)) {
            if (entries.iterator().hasNext()) {
                return;
            }
        }
        Files.deleteIfExists(normalized);
    }

    /** Returns true when {@code failure} indicates another writer currently holds the cache lock. */
    static boolean isActiveWriterFailure(final IOException failure) {
        return failure != null && CACHE_WRITER_ACTIVE_MESSAGE.equals(failure.getMessage());
    }

    /**
     * Returns true when {@code failure} indicates local cache storage, permissions, or integrity
     * prevented using the cache rather than a network, verification, or active-lock failure.
     */
    static boolean isCacheUnavailableFailure(final IOException failure) {
        if (failure == null || isActiveWriterFailure(failure)) {
            return false;
        }
        if (failure instanceof java.nio.file.AccessDeniedException
                || failure instanceof java.nio.file.FileSystemException) {
            return true;
        }
        final String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return false;
        }
        for (final String prefix : CACHE_UNAVAILABLE_PREFIXES) {
            if (message.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** Removes a temporary ephemeral cache directory tree without propagating cleanup errors. */
    static void deleteTreeQuietly(final Path directory) {
        if (directory == null) {
            return;
        }
        try {
            final BasicFileAttributes a = attributes(directory);
            if (a == null || a.isSymbolicLink() || a.isOther()) {
                return;
            }
            if (!a.isDirectory()) {
                Files.deleteIfExists(directory);
                return;
            }
            try (var stream = Files.walk(directory)) {
                for (final Path entry : stream.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(entry);
                }
            }
        } catch (IOException ignored) {
            // Ephemeral cache cleanup is best-effort.
        }
    }

    Path path(final String kind, final String hash, final String suffix) {
        if (!(kind.equals("document") || kind.equals("object"))
                || !Sha256.isHex(hash)
                || !VALID_SUFFIXES.contains(suffix)) {
            throw new IllegalArgumentException("Invalid resource cache key");
        }
        return root.resolve(kind + "-" + hash + "." + suffix);
    }

    Path ownedPath(final String name) {
        if (!TASK_NAME_PATTERN.matcher(name).matches()) throw new IllegalArgumentException("Invalid task path");
        return root.resolve(name);
    }

    void pin(final String kind, final String hash) {
        sessionPins.add(kind + "-" + hash);
    }

    List<Path> files() throws IOException {
        final List<Path> paths = new ArrayList<>();
        try (var directory = Files.newDirectoryStream(root)) {
            for (final Path path : directory) {
                if (paths.size() >= MAX_CACHE_ENTRIES) throw new IOException("Too many cache entries");
                file(path); // Reject aliases, links and directories, including unknown entries.
                paths.add(path);
            }
        }
        return paths;
    }

    byte[] read(final Path path, final int limit) throws IOException {
        if (!present(path) || Files.size(path) > limit) throw new IOException("Cache record missing or oversized");
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("Cache record oversized");
            return bytes;
        }
    }

    void preflight(final long bytes) throws IOException {
        if (bytes < 0 || bytes > MAX_PAYLOAD_BYTES) throw new IOException("Payload budget exceeded");
        final Set<String> pins = FrameworkUpdateTaskStore.pins(this);
        pins.addAll(sessionPins);
        final List<Path> paths = files();
        long used = 0;
        for (final Path path : paths) used = Math.addExact(used, Files.size(path));
        paths.sort(Comparator.comparingLong((Path path) -> {
                    try {
                        return Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS)
                                .toMillis();
                    } catch (IOException failure) {
                        return Long.MAX_VALUE;
                    }
                })
                .thenComparing(path -> path.getFileName().toString()));
        for (final Path path : paths) {
            if (used <= quota - bytes) break;
            final String name = path.getFileName().toString();
            if (!CACHE_ENTRY_PATTERN.matcher(name).matches()) continue;
            final String resource = name.substring(0, name.lastIndexOf('.'));
            if (pins.contains(resource)) continue;
            final long size = Files.size(path);
            remove(path);
            used -= size;
        }
        if (used > quota - bytes || Files.getFileStore(root).getUsableSpace() < bytes + MIN_FREE_DISK_HEADROOM_BYTES) {
            throw new IOException("Cache quota or disk space exhausted; pinned/unknown data preserved");
        }
    }

    void forceDirectory() throws IOException {
        faults.hit("before-directory-force");
        forceDirectory(root);
        faults.hit("after-directory-force");
    }

    /**
     * Flush a directory entry. Windows cannot open a directory as a FileChannel; NTFS commits renames
     * (MoveFileEx) through the journal, and each file is force()d before it is renamed, so this is a no-op there.
     */
    private void forceDirectory(final Path directory) throws IOException {
        if (!posix) return;
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }

    void forceFile(final Path path) throws IOException {
        file(path);
        faults.hit("before-force:" + path.getFileName());
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        faults.hit("after-force:" + path.getFileName());
    }

    void writeForced(final Path path, final byte[] bytes) throws IOException {
        remove(path);
        preflight(bytes.length);
        faults.hit("before-write:" + path.getFileName());
        create(path);
        Files.write(path, bytes, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        faults.hit("after-write:" + path.getFileName());
        forceFile(path);
    }

    void atomicRecord(final Path temporary, final Path target, final byte[] bytes) throws IOException {
        writeForced(temporary, bytes);
        replace(temporary, target);
    }

    boolean present(final Path path) throws IOException {
        if (attributes(path) == null) return false;
        file(path);
        return true;
    }

    void create(final Path path) throws IOException {
        requireOwnedPath(path);
        if (files().size() >= MAX_CACHE_ENTRIES) throw new IOException("Cache entry limit reached");
        if (posix) {
            Files.createFile(
                    path,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(POSIX_FILE_PERMISSIONS)));
        } else {
            Files.createFile(path);
            restrictAcl(path);
        }
    }

    void remove(final Path path) throws IOException {
        if (present(path)) Files.delete(path);
    }

    void replace(final Path from, final Path to) throws IOException {
        replace(from, to, () -> {});
    }

    void replace(final Path from, final Path to, final Runnable published) throws IOException {
        file(from);
        present(to);
        forceFile(from);
        faults.hit("before-rename:" + to.getFileName());
        // No cross-filesystem or non-atomic fallback.
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        published.run();
        faults.hit("after-rename:" + to.getFileName());
        forceDirectory();
    }

    void etag(final Path path, final String value) throws IOException {
        final Path temporary = root.resolve(ETAG_TEMP_FILE_NAME);
        writeForced(temporary, value.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        replace(temporary, path);
    }

    String etag(final Path path) throws IOException {
        if (!present(path)) return null;
        if (Files.size(path) > MAX_ETAG_BYTES) throw new IOException("Oversized cache validator");
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] bytes = input.readNBytes(MAX_ETAG_BYTES + 1);
            if (bytes.length > MAX_ETAG_BYTES) throw new IOException("Oversized cache validator");
            return UpdateManifest.strictUtf8(bytes);
        }
    }

    boolean verified(final Path path, final long size, final String hash) throws IOException, InterruptedException {
        if (!present(path)) return false;
        if (Files.size(path) != size) return false;
        return hash(path, size).equals(hash);
    }

    static String hash(final Path path, final long limit) throws IOException, InterruptedException {
        final MessageDigest digest = Sha256.digest();
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] bytes = new byte[UpdateFileSupport.STREAM_BUFFER_BYTES];
            long total = 0;
            for (int n; (n = input.read(bytes)) != -1; ) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Cache hashing cancelled");
                total += n;
                if (total > limit) throw new IOException("Cache file grew beyond expected length");
                digest.update(bytes, 0, n);
            }
            if (total != limit) throw new IOException("Cache file length changed during hash");
        }
        return Sha256.hex(digest);
    }

    /**
     * True unless the file has more than one hard link. Where the provider has no link count (Windows via NIO),
     * this cannot be established and returns true: callers always re-hash content, files are replaced by
     * rename rather than rewritten in place, and the cache directory is ACL-private, so an alias cannot alter
     * the bytes that are verified or staged.
     */
    static boolean singleLink(final Path path) throws IOException {
        if (!Files.getFileStore(path).supportsFileAttributeView("unix")) return true;
        return ((Number) Files.getAttribute(path, "unix:nlink", LinkOption.NOFOLLOW_LINKS)).longValue() == 1;
    }

    static BasicFileAttributes attributes(final Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }

    private static void directoryChain(final Path path) throws IOException {
        if (path == null) throw new IOException("Cache parent missing");
        Path current = path.getRoot();
        for (final Path component : path) {
            current = current.resolve(component);
            final BasicFileAttributes a = UpdateFileSupport.ancestorAttributesIfPresent(current);
            if (a == null || !a.isDirectory() || a.isSymbolicLink() || a.isOther()) {
                throw new IOException("Unsafe cache ancestor");
            }
        }
    }

    private void requireOwnedPath(final Path path) throws IOException {
        final Path normalized = path.toAbsolutePath().normalize();
        if (!path.equals(normalized) || !root.equals(normalized.getParent())) {
            throw new IOException("Path is not a generated direct cache child");
        }
    }

    private void file(final Path path) throws IOException {
        requireOwnedPath(path);
        directoryChain(root);
        final BasicFileAttributes a = attributes(path);
        if (a == null) {
            throw new IOException(UNSAFE_CACHE_FILE_MISSING_PREFIX + path.getFileName());
        }
        if (!a.isRegularFile() || a.isSymbolicLink() || a.isOther()) {
            throw new IOException(UNSAFE_CACHE_FILE_NON_REGULAR_PREFIX + path.getFileName());
        }
        if (!singleLink(path)) throw new IOException("Hard-linked cache file");
        privatePermissions(path, false);
        final UserPrincipal rootOwner = Files.getOwner(root, LinkOption.NOFOLLOW_LINKS);
        final Optional<UserPrincipal> adminOwnerActiveUser =
                posix ? Optional.empty() : PrivateAclSupport.currentUserIfOwnerIsAdministrators(root, rootOwner);
        if (!PrivateAclSupport.isCompatibleChildOwner(
                posix, Files.getOwner(path, LinkOption.NOFOLLOW_LINKS), rootOwner, adminOwnerActiveUser)) {
            throw new IOException("Cache file owner mismatch");
        }
    }

    /** Tightens Windows ACLs on an existing owned cache root and marker file after external inheritance drift. */
    private void repairWindowsCachePermissionsIfOwned(final Path ownerPath) throws IOException {
        if (!isSafeRegularChild(ownerPath)) {
            return;
        }
        if (Files.size(ownerPath) != MARKER.length || !Arrays.equals(readMarker(ownerPath), MARKER)) {
            return;
        }
        final Path parent = root.getParent();
        final UserPrincipal parentOwner = Files.getOwner(parent, LinkOption.NOFOLLOW_LINKS);
        final UserPrincipal rootOwner = Files.getOwner(root, LinkOption.NOFOLLOW_LINKS);
        final Optional<UserPrincipal> parentAdminActiveUser =
                PrivateAclSupport.currentUserIfOwnerIsAdministrators(parent, parentOwner);
        if (!PrivateAclSupport.isCompatibleChildOwner(false, rootOwner, parentOwner, parentAdminActiveUser)) {
            return;
        }
        final Optional<UserPrincipal> rootAdminActiveUser =
                PrivateAclSupport.currentUserIfOwnerIsAdministrators(root, rootOwner);
        if (!PrivateAclSupport.isCompatibleChildOwner(
                false, Files.getOwner(ownerPath, LinkOption.NOFOLLOW_LINKS), rootOwner, rootAdminActiveUser)) {
            return;
        }
        if (!hasPrivateWindowsAcl(root)) {
            restrictAcl(root);
        }
        if (!hasPrivateWindowsAcl(ownerPath)) {
            restrictAcl(ownerPath);
        }
    }

    /** Tightens Windows ACLs on an existing owned control file before locking it. */
    private void repairWindowsControlFileIfOwned(final Path path) throws IOException {
        if (!isSafeRegularChild(path)) {
            return;
        }
        final UserPrincipal rootOwner = Files.getOwner(root, LinkOption.NOFOLLOW_LINKS);
        final Optional<UserPrincipal> rootAdminActiveUser =
                PrivateAclSupport.currentUserIfOwnerIsAdministrators(root, rootOwner);
        if (!PrivateAclSupport.isCompatibleChildOwner(
                false, Files.getOwner(path, LinkOption.NOFOLLOW_LINKS), rootOwner, rootAdminActiveUser)) {
            return;
        }
        if (!hasPrivateWindowsAcl(path)) {
            restrictAcl(path);
        }
    }

    /** Evicts known cache entries that lost private Windows ACLs rather than trusting previously exposed bytes. */
    private void evictNonPrivateWindowsCacheEntries() throws IOException {
        final UserPrincipal rootOwner = Files.getOwner(root, LinkOption.NOFOLLOW_LINKS);
        final Optional<UserPrincipal> rootAdminActiveUser =
                PrivateAclSupport.currentUserIfOwnerIsAdministrators(root, rootOwner);
        try (var directory = Files.newDirectoryStream(root)) {
            int seen = 0;
            for (final Path entry : directory) {
                if (++seen > MAX_CACHE_ENTRIES) {
                    return;
                }
                final String name = entry.getFileName().toString();
                if (!isEvictableCacheEntry(name) || !isSafeRegularChild(entry)) {
                    continue;
                }
                if (!PrivateAclSupport.isCompatibleChildOwner(
                        false, Files.getOwner(entry, LinkOption.NOFOLLOW_LINKS), rootOwner, rootAdminActiveUser)) {
                    continue;
                }
                if (!hasPrivateWindowsAcl(entry)) {
                    Files.deleteIfExists(entry);
                }
            }
        }
    }

    private static boolean isSafeRegularChild(final Path path) throws IOException {
        final BasicFileAttributes a = attributes(path);
        return a != null && a.isRegularFile() && !a.isSymbolicLink() && !a.isOther() && singleLink(path);
    }

    private static boolean isEvictableCacheEntry(final String name) {
        return CACHE_ENTRY_PATTERN.matcher(name).matches()
                || TASK_NAME_PATTERN.matcher(name).matches()
                || ETAG_TEMP_FILE_NAME.equals(name);
    }

    private static boolean hasPrivateWindowsAcl(final Path path) throws IOException {
        final var view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        final UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
        final var adminOwnerActiveUser = PrivateAclSupport.currentUserIfOwnerIsAdministrators(path, owner);
        for (final AclEntry entry : view.getAcl()) {
            if (entry.type() == AclEntryType.ALLOW
                    && !PrivateAclSupport.isTrustedPrivatePrincipal(entry.principal(), owner, adminOwnerActiveUser)) {
                return false;
            }
        }
        return true;
    }

    /** Replace the DACL with owner-only access (plus active user when admin-owned, SYSTEM, and Administrators). */
    static void restrictAcl(final Path path) throws IOException {
        final AclFileAttributeView view =
                Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        final UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
        final List<UserPrincipal> principals = PrivateAclSupport.privateStatePrincipals(path, owner);
        final List<AclEntry> entries = new ArrayList<>(principals.size());
        final boolean directory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
        for (final UserPrincipal principal : principals) {
            entries.add(AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(principal)
                    .setPermissions(java.util.EnumSet.allOf(AclEntryPermission.class))
                    .setFlags(
                            directory
                                    ? java.util.EnumSet.of(
                                            java.nio.file.attribute.AclEntryFlag.FILE_INHERIT,
                                            java.nio.file.attribute.AclEntryFlag.DIRECTORY_INHERIT)
                                    : java.util.EnumSet.noneOf(java.nio.file.attribute.AclEntryFlag.class))
                    .build());
        }
        view.setAcl(entries);
    }

    private void privatePermissions(final Path path, final boolean directory) throws IOException {
        if (!posix) {
            final var view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            final UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
            final var adminOwnerActiveUser = PrivateAclSupport.currentUserIfOwnerIsAdministrators(path, owner);
            for (final AclEntry entry : view.getAcl()) {
                // Any ALLOW for an untrusted principal (Everyone, Users, ...) makes the cache non-private.
                if (entry.type() == AclEntryType.ALLOW
                        && !PrivateAclSupport.isTrustedPrivatePrincipal(
                                entry.principal(), owner, adminOwnerActiveUser)) {
                    throw new IOException(CACHE_NOT_PRIVATE_PREFIX
                            + path.getFileName()
                            + " (owner="
                            + owner.getName()
                            + ", principal="
                            + entry.principal().getName()
                            + ")");
                }
            }
            return;
        }
        final var expected =
                PosixFilePermissions.fromString(directory ? POSIX_DIRECTORY_PERMISSIONS : POSIX_FILE_PERMISSIONS);
        final var actual = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
        if (!actual.equals(expected)) {
            throw new IOException(CACHE_NOT_PRIVATE_PREFIX
                    + path.getFileName()
                    + " (permissions="
                    + PosixFilePermissions.toString(actual)
                    + ")");
        }
    }

    @Override
    public void close() throws IOException {
        lock.close();
    }
}
