package dev.turboism.pluginmanagement;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.PathLocks;
import dev.turboism.core.io.Sha256;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PluginJarPreflight;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Runtime-owned staging journal applied before plugin discovery. */
public final class PendingPluginOperations {
    /** Journal operation type for a pending install or update. */
    static final String TYPE_INSTALL = "INSTALL";
    /** Journal operation type for a pending uninstall. */
    static final String TYPE_UNINSTALL = "UNINSTALL";
    /** Artifact type for a standard JVM plugin JAR. */
    static final String ARTIFACT_TYPE_JAR = "JAR";
    /** Artifact type for a full-lifecycle Python plugin ZIP. */
    static final String ARTIFACT_TYPE_PYTHON_ZIP = "PYTHON_ZIP";

    private static final ObjectMapper JSON = RuntimeJson.strict();
    private static final int MAX_JOURNAL_BYTES = 64 * 1024;
    private static final java.util.Set<String> JOURNAL_FIELDS =
            java.util.Set.of("format", "schemaVersion", "revision", "operations");
    /** Mandatory fields present on every journal operation. */
    private static final java.util.Set<String> OPERATION_FIELDS =
            java.util.Set.of("type", "pluginId", "stagedJar", "version", "descriptorSha256", "jarSha256", "jarSize");
    /** Optional forward-compatible fields accepted on journal operations. */
    private static final java.util.Set<String> OPTIONAL_OPERATION_FIELDS =
            java.util.Set.of("artifactType", "rawSha256");

    private static final String CORE_ID = dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID;
    /**
     * Cross-process lock file for the journal transaction. It holds no state: the operating system
     * releases the lock when the owning process exits, so there is no stale-owner record to
     * interpret and no cleanup that could delete a live lock.
     */
    private static final String LOCK_FILE = "pending.lock";

    private final Path home;
    private final Path plugins;
    private final Path staging;
    private final Path packages;
    private final Path journal;
    private final Path failedJournal;
    private final ConfinedPluginFiles files;
    private final SnapshotCopier snapshotCopier;
    private final SnapshotCopier backupCopier;
    /** One JVM monitor per journal path, shared with every other writer of the same path. */
    private final Object journalLock;
    /** Nesting depth of {@link #withJournalLock} on this thread; the OS lock is held only at zero. */
    private final ThreadLocal<Integer> journalLockDepth = ThreadLocal.withInitial(() -> 0);
    /** The OS lock this thread holds while it is the outermost journal transaction. */
    private final ThreadLocal<HeldLock> journalFileLock = new ThreadLocal<>();

    public PendingPluginOperations(final Path requestedHome) {
        this(requestedHome, PendingPluginOperations::copySnapshot);
    }

    PendingPluginOperations(final Path requestedHome, final SnapshotCopier snapshotCopier) {
        this(requestedHome, snapshotCopier, PendingPluginOperations::copySnapshot);
    }

    PendingPluginOperations(
            final Path requestedHome, final SnapshotCopier snapshotCopier, final SnapshotCopier backupCopier) {
        home = requestedHome.toAbsolutePath().normalize();
        plugins = home.resolve("plugins");
        staging = home.resolve("state/runtime/plugin-management");
        packages = staging.resolve("packages");
        journal = staging.resolve("pending.json");
        failedJournal = staging.resolve("failed-pending.json");
        files = new ConfinedPluginFiles(home);
        this.snapshotCopier = java.util.Objects.requireNonNull(snapshotCopier, "snapshotCopier");
        this.backupCopier = java.util.Objects.requireNonNull(backupCopier, "backupCopier");
        this.journalLock = PathLocks.forPath(journal);
    }

    synchronized StagedInstall stage(final Path source) {
        try {
            return withJournalLock(() -> stageLocked(source));
        } catch (JournalLockFailure failure) {
            return new StagedInstall(false, "PLUGIN_STAGE_REJECTED", null);
        }
    }

    private StagedInstall stageLocked(final Path source) {
        if (recoveryRequired()) return new StagedInstall(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", null);
        final LocalPluginJarPreparer.Preparation result = new LocalPluginJarPreparer().prepare(source, packages);
        if (result instanceof LocalPluginJarPreparer.PreparationRejected rejected) {
            return new StagedInstall(false, rejected.code(), null);
        }
        final PreparedPluginJar prepared = ((LocalPluginJarPreparer.Prepared) result).value();
        return stage(prepared);
    }

    synchronized StagedInstall stage(final PreparedPluginJar prepared) {
        try {
            return withJournalLock(() -> stageLocked(prepared));
        } catch (JournalLockFailure failure) {
            return new StagedInstall(false, "PLUGIN_STAGE_REJECTED", null);
        }
    }

    private StagedInstall stageLocked(final PreparedPluginJar prepared) {
        if (recoveryRequired()) return new StagedInstall(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", null);
        Objects.requireNonNull(prepared, "prepared");
        final Path stagedJar;
        try {
            stagedJar = files.confined(prepared.stagedJar());
            if (!stagedJar.startsWith(packages) || Files.isSymbolicLink(stagedJar)) {
                return new StagedInstall(false, "PLUGIN_STAGE_REJECTED", null);
            }
            files.rejectLinks(stagedJar);
        } catch (Exception failure) {
            return new StagedInstall(false, "PLUGIN_STAGE_REJECTED", null);
        }
        if (CORE_ID.equals(prepared.descriptor().id())) {
            discardIfUnreferenced(stagedJar);
            return new StagedInstall(false, "PLUGIN_RESERVED_ID", null);
        }
        if (!matchesStagedArtifact(
                stagedJar,
                prepared.isPythonZip(),
                prepared.descriptor().id(),
                prepared.descriptor().version(),
                prepared.descriptorSha256(),
                prepared.jarSha256(),
                prepared.jarSize())) {
            return new StagedInstall(false, "PLUGIN_TAMPERED", null);
        }
        final List<Operation> previous;
        try {
            previous = readOperations();
        } catch (PendingJournalInvalidException failure) {
            return new StagedInstall(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", null);
        } catch (RuntimeException failure) {
            return new StagedInstall(false, "PLUGIN_PENDING_WRITE_FAILED", null);
        }

        final Path normalizedStaged = stagedJar.toAbsolutePath().normalize();
        final boolean alreadyReferenced = previous.stream()
                .filter(op -> op.type.equals("INSTALL"))
                .map(op -> Path.of(op.stagedJar).toAbsolutePath().normalize())
                .anyMatch(normalizedStaged::equals);

        try {
            final List<Operation> operations =
                    withoutPlugin(previous, prepared.descriptor().id());
            operations.add(Operation.install(prepared));
            writeOperations(operations);
            final Set<Path> activeStaged = operations.stream()
                    .filter(op -> op.type.equals("INSTALL"))
                    .map(op -> Path.of(op.stagedJar).toAbsolutePath().normalize())
                    .collect(Collectors.toSet());
            previous.stream()
                    .filter(operation ->
                            operation.pluginId.equals(prepared.descriptor().id()))
                    .filter(operation -> operation.type.equals("INSTALL"))
                    .map(operation ->
                            Path.of(operation.stagedJar).toAbsolutePath().normalize())
                    .filter(path -> !activeStaged.contains(path))
                    .forEach(PendingPluginOperations::deleteQuietly);
            return new StagedInstall(true, "PLUGIN_INSTALL_PENDING", prepared);
        } catch (PendingJournalInvalidException failure) {
            if (!alreadyReferenced) deleteQuietly(stagedJar);
            return new StagedInstall(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", null);
        } catch (RuntimeException failure) {
            if (!alreadyReferenced) deleteQuietly(stagedJar);
            return new StagedInstall(false, "PLUGIN_PENDING_WRITE_FAILED", null);
        }
    }

    /**
     * Outcome of staging a batch of prepared plugins for the next launch.
     *
     * @param accepted whether the whole batch was recorded, or the batch was legitimately empty
     * @param code stable machine-readable outcome such as {@code PLUGIN_BATCH_EMPTY}
     * @param staged files now referenced by the journal, empty unless {@code accepted}
     */
    public record StagedBatchResult(boolean accepted, String code, List<PreparedPluginJar> staged) {}

    /**
     * Records a whole batch of prepared plugins as one pending next-launch install.
     *
     * <p>All-or-nothing: an empty batch is a successful no-op, and a duplicate plugin id, an unreadable
     * staged file, a path outside the private package directory, a link, or an unreadable journal rejects
     * the whole batch without leaving partial entries. The batch is journaled in one atomic write, so a
     * failure never leaves a subset of the batch pending.</p>
     *
     * @param batch prepared plugins to record, each staged beneath this home
     * @return whether the batch was recorded, with a stable outcome code
     */
    public synchronized StagedBatchResult stageBatch(final List<PreparedPluginJar> batch) {
        return stageBatch(batch, null);
    }

    synchronized StagedBatchResult stageBatch(final List<PreparedPluginJar> batch, final List<Operation> expected) {
        try {
            return withJournalLock(() -> stageBatchLocked(batch, expected));
        } catch (JournalLockFailure failure) {
            return new StagedBatchResult(false, "PLUGIN_STAGE_REJECTED", List.of());
        }
    }

    private StagedBatchResult stageBatchLocked(final List<PreparedPluginJar> batch, final List<Operation> expected) {
        Objects.requireNonNull(batch, "batch");
        if (recoveryRequired()) return new StagedBatchResult(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", List.of());
        if (expected != null && !expected.equals(readOperations())) {
            return new StagedBatchResult(false, "PLUGIN_PLAN_CHANGED", List.of());
        }
        if (batch.isEmpty()) {
            return new StagedBatchResult(true, "PLUGIN_BATCH_EMPTY", List.of());
        }
        final Set<String> batchIds = new HashSet<>();
        for (final PreparedPluginJar prepared : batch) {
            if (prepared == null) {
                return new StagedBatchResult(false, "PLUGIN_STAGE_REJECTED", List.of());
            }
            if (!batchIds.add(prepared.descriptor().id())) {
                return new StagedBatchResult(false, "PLUGIN_BATCH_DUPLICATE_ID", List.of());
            }
            final Path stagedJar;
            try {
                stagedJar = files.confined(prepared.stagedJar());
                if (!stagedJar.startsWith(packages) || Files.isSymbolicLink(stagedJar)) {
                    return new StagedBatchResult(false, "PLUGIN_STAGE_REJECTED", List.of());
                }
                files.rejectLinks(stagedJar);
            } catch (Exception failure) {
                return new StagedBatchResult(false, "PLUGIN_STAGE_REJECTED", List.of());
            }
            if (CORE_ID.equals(prepared.descriptor().id())) {
                return new StagedBatchResult(false, "PLUGIN_RESERVED_ID", List.of());
            }
            if (!matchesStagedArtifact(
                    stagedJar,
                    prepared.isPythonZip(),
                    prepared.descriptor().id(),
                    prepared.descriptor().version(),
                    prepared.descriptorSha256(),
                    prepared.jarSha256(),
                    prepared.jarSize())) {
                return new StagedBatchResult(false, "PLUGIN_TAMPERED", List.of());
            }
        }

        final List<Operation> previous;
        try {
            previous = readOperations();
        } catch (PendingJournalInvalidException failure) {
            return new StagedBatchResult(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", List.of());
        } catch (RuntimeException failure) {
            return new StagedBatchResult(false, "PLUGIN_PENDING_WRITE_FAILED", List.of());
        }

        final List<Operation> operations = previous.stream()
                .filter(op -> !batchIds.contains(op.pluginId))
                .collect(Collectors.toCollection(ArrayList::new));
        for (final PreparedPluginJar prepared : batch) {
            operations.add(Operation.install(prepared));
        }

        try {
            writeOperations(operations);
        } catch (PendingJournalInvalidException failure) {
            return new StagedBatchResult(false, "PLUGIN_PENDING_RECOVERY_REQUIRED", List.of());
        } catch (RuntimeException failure) {
            return new StagedBatchResult(false, "PLUGIN_PENDING_WRITE_FAILED", List.of());
        }

        final Set<Path> activeStaged = operations.stream()
                .filter(op -> op.type.equals("INSTALL"))
                .map(op -> Path.of(op.stagedJar).toAbsolutePath().normalize())
                .collect(Collectors.toSet());
        previous.stream()
                .filter(op -> batchIds.contains(op.pluginId) && op.type.equals("INSTALL"))
                .map(op -> Path.of(op.stagedJar).toAbsolutePath().normalize())
                .filter(path -> !activeStaged.contains(path))
                .forEach(PendingPluginOperations::deleteQuietly);

        return new StagedBatchResult(true, "PLUGIN_BATCH_STAGED", List.copyOf(batch));
    }

    /** Keeps packages referenced by the journal, including when the journal cannot safely be read. */
    synchronized void discardIfUnreferenced(final Path candidate) {
        try {
            withJournalLock(() -> {
                discardIfUnreferencedLocked(candidate);
                return Boolean.TRUE;
            });
        } catch (Exception ignored) {
            // Recovery must retain potentially journalled packages; startup can collect proven orphans.
        }
    }

    private void discardIfUnreferencedLocked(final Path candidate) {
        try {
            final Path path = files.confined(candidate);
            if (!path.startsWith(packages)) return;
            files.rejectLinks(path);
            final boolean referenced = operations().stream()
                    .filter(operation -> operation.type.equals("INSTALL"))
                    .anyMatch(operation -> Path.of(operation.stagedJar)
                            .toAbsolutePath()
                            .normalize()
                            .equals(path));
            if (!referenced) deleteQuietly(path);
        } catch (Exception ignored) {
            // Recovery must retain potentially journalled packages; startup can collect proven orphans.
        }
    }

    synchronized StagedUninstall stageUninstall(final String pluginId) {
        try {
            return withJournalLock(() -> stageUninstallLocked(pluginId));
        } catch (JournalLockFailure failure) {
            return new StagedUninstall(false, "PLUGIN_PENDING_WRITE_FAILED");
        }
    }

    private StagedUninstall stageUninstallLocked(final String pluginId) {
        if (CORE_ID.equals(pluginId)) return new StagedUninstall(false, "PLUGIN_CORE_PROTECTED");
        if (recoveryRequired()) return new StagedUninstall(false, "PLUGIN_PENDING_RECOVERY_REQUIRED");
        try {
            final List<Operation> previous = readOperations();
            final List<Operation> operations = withoutPlugin(previous, pluginId);
            operations.add(Operation.uninstall(pluginId));
            writeOperations(operations);
            final Set<Path> activeStaged = operations.stream()
                    .filter(op -> op.type.equals("INSTALL"))
                    .map(op -> Path.of(op.stagedJar).toAbsolutePath().normalize())
                    .collect(Collectors.toSet());
            previous.stream()
                    .filter(operation -> operation.pluginId.equals(pluginId) && operation.type.equals("INSTALL"))
                    .map(operation ->
                            Path.of(operation.stagedJar).toAbsolutePath().normalize())
                    .filter(path -> !activeStaged.contains(path))
                    .forEach(PendingPluginOperations::deleteQuietly);
            return new StagedUninstall(true, "PLUGIN_UNINSTALL_PENDING");
        } catch (PendingJournalInvalidException failure) {
            return new StagedUninstall(false, "PLUGIN_PENDING_RECOVERY_REQUIRED");
        } catch (RuntimeException failure) {
            return new StagedUninstall(false, "PLUGIN_PENDING_WRITE_FAILED");
        }
    }

    synchronized List<Operation> operations() {
        final List<Operation> known = new ArrayList<>();
        if (hasSuspendedIntent()) known.addAll(readJournal(failedJournal).operations());
        known.addAll(readOperations());
        return List.copyOf(known);
    }

    synchronized CorePluginManagement.PendingChanges pendingChanges() {
        try {
            final JournalSnapshot observed = reviewedJournal();
            final List<Operation> current = observed.operations();
            final String code = observed.file().equals(failedJournal)
                    ? (current.isEmpty() ? "PLUGIN_PENDING_RECOVERY_REQUIRED" : "PLUGIN_PENDING_FAILED")
                    : (current.isEmpty() ? "PLUGIN_PENDING_EMPTY" : "PLUGIN_PENDING_READY");
            return new CorePluginManagement.PendingChanges(
                    observed.snapshot(),
                    code,
                    current.stream()
                            .map(op -> new CorePluginManagement.PendingChange(op.pluginId, op.type, op.version))
                            .toList());
        } catch (RuntimeException failure) {
            return new CorePluginManagement.PendingChanges("", "PLUGIN_PENDING_RECOVERY_REQUIRED", List.of());
        }
    }

    /** Caller owns the root update lease; CAS protects the exact intent shown before consent. */
    synchronized CorePluginManagement.OperationResult discardPendingChanges(final String expectedSnapshot) {
        try {
            return withJournalLock(() -> discardPendingChangesLocked(expectedSnapshot));
        } catch (JournalLockFailure failure) {
            return CorePluginManagement.OperationResult.rejected(
                    "PLUGIN_PENDING_RECOVERY_REQUIRED", "Pending changes could not be safely cancelled.");
        }
    }

    private CorePluginManagement.OperationResult discardPendingChangesLocked(final String expectedSnapshot) {
        try {
            final JournalSnapshot observed = reviewedJournal();
            final List<Operation> current = observed.operations();
            if (expectedSnapshot == null || !observed.snapshot().equals(expectedSnapshot)) {
                return CorePluginManagement.OperationResult.rejected(
                        "PLUGIN_PLAN_CHANGED", "Pending changes changed; review them again.");
            }
            if (current.isEmpty()) {
                return CorePluginManagement.OperationResult.rejected("PLUGIN_PENDING_EMPTY", "No pending changes.");
            }
            files.delete(observed.file(), files.parent(observed.file()));
            // Only the reviewed active OR suspended journal is cancelled, never the other one.
            // The journal is committed first. Cleanup may leave an orphan, never delete user/live files.
            for (Operation op : current) {
                try {
                    if (!op.type.equals("INSTALL") || !Sha256.isHex(op.jarSha256)) continue;
                    final String suffix = op.isPythonZip() ? ".zip" : ".jar";
                    final String prefix =
                            op.isPythonZip() ? PythonPluginZipInstaller.sanitizeDirName(op.pluginId) : op.pluginId;
                    final Path owned = packages.resolve(prefix + "-" + op.jarSha256 + suffix)
                            .normalize();
                    if (owned.getParent().equals(packages)
                            && owned.equals(
                                    Path.of(op.stagedJar).toAbsolutePath().normalize())) {
                        discardIfUnreferenced(owned);
                    }
                } catch (RuntimeException orphanRetained) {
                    // Intent was already cancelled; unsafe/unrecognized cleanup paths are preserved.
                }
            }
            clearCancelledCatalogEntries(current);
            return CorePluginManagement.OperationResult.accepted(
                    "PLUGIN_PENDING_DISCARDED", "Pending changes cancelled; installed plugins were not changed.");
        } catch (RuntimeException | IOException failure) {
            return CorePluginManagement.OperationResult.rejected(
                    "PLUGIN_PENDING_RECOVERY_REQUIRED", "Pending changes could not be safely cancelled.");
        }
    }

    private JournalSnapshot reviewedJournal() {
        return readJournal(hasSuspendedIntent() ? failedJournal : journal);
    }

    private boolean hasSuspendedIntent() {
        try {
            files.rejectLinks(failedJournal);
            Files.readAttributes(failedJournal, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return true;
        } catch (NoSuchFileException absent) {
            return false;
        } catch (IOException | RuntimeException unsafe) {
            throw new PendingJournalInvalidException(unsafe);
        }
    }

    private String snapshotOf(final Path file, final byte[] journalBytes) {
        final var digest = Sha256.digest();
        digest.update(home.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        digest.update((byte) 0);
        digest.update(file.getFileName().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        digest.update((byte) 0);
        digest.update(journalBytes);
        return Sha256.hex(digest);
    }

    /** Completes an exact install after hot apply or confirmed rollback; retains other pending work. */
    synchronized void completeHotApply(final PreparedPluginJar prepared) {
        withJournalLock(() -> {
            completeHotApplyLocked(prepared);
            return Boolean.TRUE;
        });
    }

    private void completeHotApplyLocked(final PreparedPluginJar prepared) {
        final Path applied = prepared.stagedJar().toAbsolutePath().normalize();
        final List<Operation> previous = readOperations();
        final List<Operation> remaining = previous.stream()
                .filter(operation -> !(operation.type.equals("INSTALL")
                        && operation.pluginId.equals(prepared.descriptor().id())
                        && Path.of(operation.stagedJar)
                                .toAbsolutePath()
                                .normalize()
                                .equals(applied)))
                .toList();
        if (remaining.size() != previous.size()) writeOperations(remaining);
        discardIfUnreferenced(applied);
    }

    synchronized boolean canHotApply(final String pluginId) {
        try {
            final List<Path> existing = installed(pluginId);
            // Renaming or consolidating packages needs the startup transaction:
            // no live classloader may retain a competing archive on Windows.
            final Path canonicalJar = plugins.resolve(pluginId + ".jar");
            final Path canonicalPythonDir = plugins.resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
            return existing.isEmpty()
                    || (existing.size() == 1
                            && (existing.get(0).equals(canonicalJar)
                                    || (existing.get(0).equals(canonicalPythonDir)
                                            && PythonPluginZipInstaller.isPythonPluginDirectory(existing.get(0)))));
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    synchronized boolean recoveryRequired() {
        try {
            readOperations();
            return hasSuspendedIntent();
        } catch (PendingJournalInvalidException failure) {
            return true;
        }
    }

    /**
     * Applies the journalled install and uninstall operations at startup, before plugins are loaded.
     * The current plugin directory is backed up first and restored wholesale if any single operation
     * fails. Incomplete backup preparation never restores over live files; incomplete rollback
     * blocks startup. Symlinks on touched paths are rejected. After a complete rollback, original
     * intent is moved to failed-pending.json and packages retained for explicit native review.
     * Suspended intent is not retried, even by older runtimes ignoring that filename.
     * Active intent is deleted only after every operation succeeded.
     *
     * <p>An empty or absent journal is a success. Failures are reported as a status, never thrown.
     *
     * @return {@code APPLIED} when the journal was applied and cleared, {@code ROLLED_BACK} when the
     *     previous directory was restored intact, {@code DEFERRED} while failed intent awaits review,
     *     or {@code RECOVERY_REQUIRED} when the journal could
     *     not be read, backup preparation failed, or rollback itself failed and manual repair is needed
     */
    public synchronized ApplyResult apply() {
        try {
            return withJournalLock(this::applyLocked);
        } catch (JournalLockFailure failure) {
            return new ApplyResult(Status.RECOVERY_REQUIRED, "PLUGIN_PENDING_LOCK_FAILED");
        }
    }

    private ApplyResult applyLocked() {
        final List<Operation> operations;
        final JournalSnapshot intent;
        try {
            files.rejectLinks(home);
            files.rejectLinks(staging);
            files.rejectLinks(packages);
            intent = readJournal(journal);
            operations = intent.operations();
            if (hasSuspendedIntent()) {
                return new ApplyResult(Status.DEFERRED, "PLUGIN_PENDING_REVIEW_REQUIRED");
            }
        } catch (Exception failure) {
            return new ApplyResult(Status.RECOVERY_REQUIRED, "PLUGIN_PENDING_INVALID");
        }
        if (operations.isEmpty()) return new ApplyResult(Status.APPLIED, "PLUGIN_PENDING_EMPTY");
        final Path backup = staging.resolve("backup-" + UUID.randomUUID());
        boolean backupCreated = false;
        try {
            Files.createDirectories(plugins);
            files.rejectLinks(plugins);
            Files.createDirectory(backup);
            backupCreated = true;
            files.rejectLinks(backup);
            backupCurrent(backup);
        } catch (Exception failure) {
            // No live mutation has started. Never restore an incomplete snapshot over good plugins.
            if (backupCreated) deleteTreeQuietly(backup);
            return new ApplyResult(Status.RECOVERY_REQUIRED, "PLUGIN_PENDING_BACKUP_FAILED");
        }
        try {
            for (Operation operation : operations) applyOne(operation);
        } catch (Exception failure) {
            return rollbackAndSuspend(backup, intent.snapshot());
        }
        try {
            if (!readJournal(journal).snapshot().equals(intent.snapshot())) {
                throw new IOException("pending intent changed during apply");
            }
            final ConfinedPluginFiles.ParentIdentity journalParent = files.parent(journal);
            files.delete(journal, journalParent);
        } catch (IOException | RuntimeException failure) {
            return rollbackAndSuspend(backup, intent.snapshot());
        }
        deleteTreeQuietly(backup);
        operations.stream()
                .filter(operation -> operation.type.equals("INSTALL"))
                .forEach(operation -> deleteQuietly(Path.of(operation.stagedJar)));
        cleanupOrphans();
        clearStagedUpdatesQuietly();
        return new ApplyResult(Status.APPLIED, "PLUGIN_PENDING_APPLIED");
    }

    private ApplyResult rollbackAndSuspend(final Path backup, final String expectedSnapshot) {
        try {
            restore(backup);
            if (!readJournal(journal).snapshot().equals(expectedSnapshot) || hasSuspendedIntent()) {
                throw new IOException("pending intent changed during rollback");
            }
            // Inactive name is intentionally ignored by older runtimes after a framework rollback.
            // Keep the complete original intent and packages; do not retry corrupt bytes every launch.
            files.publish(journal, failedJournal, files.parent(journal), false);
            return new ApplyResult(Status.ROLLED_BACK, "PLUGIN_PENDING_ROLLED_BACK");
        } catch (Exception unsafeRecovery) {
            return new ApplyResult(Status.RECOVERY_REQUIRED, "PLUGIN_PENDING_RECOVERY_REQUIRED");
        }
    }

    private void clearCancelledCatalogEntries(final List<Operation> cancelled) {
        try {
            final Set<String> active =
                    readOperations().stream().map(Operation::pluginId).collect(Collectors.toSet());
            final Set<String> removed =
                    cancelled.stream().map(Operation::pluginId).collect(Collectors.toSet());
            final PluginCatalogStateStore store = new PluginCatalogStateStore(home);
            final var current = store.read();
            final var staged = new java.util.HashMap<>(current.stagedUpdates());
            staged.keySet().removeIf(id -> removed.contains(id) && !active.contains(id));
            if (!staged.equals(current.stagedUpdates())) store.save(current.withStagedUpdates(staged));
        } catch (RuntimeException orphanedHint) {
            // Diagnostic cache is not execution authority; cancellation already committed.
        }
    }

    private void clearStagedUpdatesQuietly() {
        try {
            final PluginCatalogStateStore catalogState = new PluginCatalogStateStore(home);
            final PluginCatalogStateStore.State current = catalogState.read();
            if (!current.stagedUpdates().isEmpty()) {
                catalogState.save(current.withStagedUpdates(java.util.Map.of()));
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void applyOne(final Operation operation) throws Exception {
        if (operation.pluginId.equals(CORE_ID)) throw new IOException("reserved plugin ID");
        final List<Path> existing = installed(operation.pluginId);
        final ConfinedPluginFiles.ParentIdentity pluginParent = files.parent(plugins.resolve("identity"));
        if (operation.type.equals("UNINSTALL")) {
            for (Path path : existing) deleteInstalledPluginPath(path, pluginParent);
            return;
        }
        final Path stagedArtifact = files.confined(Path.of(operation.stagedJar));
        if (!stagedArtifact.startsWith(packages) || Files.isSymbolicLink(stagedArtifact))
            throw new IOException("staged path rejected");
        files.rejectLinks(stagedArtifact);
        if (operation.isPythonZip()) {
            applyPythonZipInstall(operation, stagedArtifact, existing, pluginParent);
            return;
        }
        final Path target = plugins.resolve(operation.pluginId + ".jar");
        final Path temporary = plugins.resolve("." + operation.pluginId + "-" + UUID.randomUUID() + ".tmp");
        try {
            snapshotCopier.copy(stagedArtifact, temporary, pluginParent);
            if (!PluginJarPreflight.matches(
                    temporary,
                    operation.pluginId,
                    operation.version,
                    operation.descriptorSha256,
                    operation.jarSha256,
                    operation.jarSize)) {
                throw new IOException("staged package identity mismatch");
            }
            try (FileChannel snapshot =
                    FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                snapshot.force(true);
            }
            files.publish(temporary, target, pluginParent, true);
            for (Path path : existing) if (!path.equals(target)) deleteInstalledPluginPath(path, pluginParent);
        } finally {
            files.delete(temporary, pluginParent);
        }
    }

    private void applyPythonZipInstall(
            final Operation operation,
            final Path stagedZip,
            final List<Path> existing,
            final ConfinedPluginFiles.ParentIdentity pluginParent)
            throws Exception {
        final String sanitized = PythonPluginZipInstaller.sanitizeDirName(operation.pluginId);
        final Path targetDir = plugins.resolve(sanitized);
        final Path tempZip = plugins.resolve("." + sanitized + "-" + UUID.randomUUID() + ".zip.tmp");
        final Path extractDir = plugins.resolve("." + sanitized + "-" + UUID.randomUUID() + ".extract");
        Path swappedOut = null;
        try {
            snapshotCopier.copy(stagedZip, tempZip, pluginParent);
            if (!PythonPluginZipInstaller.matches(
                    tempZip,
                    operation.pluginId,
                    operation.version,
                    operation.descriptorSha256,
                    operation.jarSha256,
                    operation.jarSize)) {
                throw new IOException("staged Python plugin ZIP identity mismatch");
            }
            final Path candidateRoot = PythonPluginZipInstaller.extractToDirectory(tempZip, extractDir);
            verifyNoLinksInTree(candidateRoot);
            pluginParent.verify();
            if (Files.exists(targetDir, LinkOption.NOFOLLOW_LINKS)) {
                files.rejectLinks(targetDir);
                swappedOut = plugins.resolve("." + sanitized + "-" + UUID.randomUUID() + ".old");
                Files.move(targetDir, swappedOut);
            }
            try {
                Files.move(candidateRoot, targetDir);
            } catch (IOException | RuntimeException swapFailure) {
                if (swappedOut != null && Files.exists(swappedOut, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        Files.move(swappedOut, targetDir);
                        swappedOut = null;
                    } catch (IOException ignored) {
                        // Outer rollbackAndSuspend will restore the full backup.
                    }
                }
                throw swapFailure;
            }
            for (Path path : existing) {
                if (!path.toAbsolutePath()
                        .normalize()
                        .equals(targetDir.toAbsolutePath().normalize())) {
                    deleteInstalledPluginPath(path, pluginParent);
                }
            }
        } finally {
            deleteTreeQuietly(swappedOut);
            deleteTreeQuietly(extractDir);
            files.delete(tempZip, pluginParent);
        }
    }

    private void deleteInstalledPluginPath(final Path path, final ConfinedPluginFiles.ParentIdentity pluginParent)
            throws IOException {
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            files.rejectLinks(path);
            deleteTree(path);
        } else {
            files.delete(path, pluginParent);
        }
    }

    private List<Path> installed(final String pluginId) throws IOException {
        if (!Files.isDirectory(plugins, LinkOption.NOFOLLOW_LINKS)) return List.of();
        files.rejectLinks(plugins);
        final List<Path> matches = new ArrayList<>();
        try (var entries = Files.list(plugins)) {
            for (Path path : entries.toList()) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && path.getFileName().toString().endsWith(".jar")) {
                    if (PluginArchiveMetadata.read(path)
                            .map(PluginArchiveMetadata::id)
                            .orElse("")
                            .equals(pluginId)) matches.add(path);
                } else if (PythonPluginZipInstaller.isPythonPluginDirectory(path)) {
                    if (PythonPluginZipInstaller.readMetadata(path, java.util.Locale.ROOT, false)
                            .map(PluginArchiveMetadata::id)
                            .orElse("")
                            .equals(pluginId)) matches.add(path);
                }
            }
        }
        return matches.stream().sorted().toList();
    }

    private void backupCurrent(final Path backup) throws IOException {
        if (!Files.isDirectory(plugins, LinkOption.NOFOLLOW_LINKS)) return;
        files.rejectLinks(plugins);
        final ConfinedPluginFiles.ParentIdentity parent = files.parent(backup.resolve("identity"));
        try (var entries = Files.list(plugins)) {
            for (Path path : entries.toList()) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && path.getFileName().toString().endsWith(".jar")) {
                    final Path target = backup.resolve(path.getFileName());
                    backupCopier.copy(path, target, parent);
                } else if (PythonPluginZipInstaller.isPythonPluginDirectory(path)) {
                    final Path targetDir = backup.resolve(path.getFileName());
                    copyDirectoryTree(path, targetDir);
                }
            }
        }
    }

    private void restore(final Path backup) throws IOException {
        if (!Files.isDirectory(backup, LinkOption.NOFOLLOW_LINKS)) throw new IOException("backup missing");
        final ConfinedPluginFiles.ParentIdentity pluginParent = files.parent(plugins.resolve("identity"));
        try (var entries = Files.list(plugins)) {
            for (Path path : entries.toList()) {
                if (path.getFileName().toString().endsWith(".jar")) {
                    files.delete(path, pluginParent);
                } else if (PythonPluginZipInstaller.isPythonPluginDirectory(path)) {
                    deleteTree(path);
                }
            }
        }
        try (var entries = Files.list(backup)) {
            for (Path path : entries.toList()) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    final Path target = plugins.resolve(path.getFileName());
                    final Path temporary = plugins.resolve(".restore-" + UUID.randomUUID() + ".tmp");
                    try {
                        copySnapshot(path, temporary, pluginParent);
                        files.publish(temporary, target, pluginParent, false);
                    } finally {
                        files.delete(temporary, pluginParent);
                    }
                } else if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    final Path target = plugins.resolve(path.getFileName());
                    final Path temporary = plugins.resolve(".restore-" + UUID.randomUUID() + ".dir");
                    try {
                        copyDirectoryTree(path, temporary);
                        Files.move(temporary, target);
                    } finally {
                        deleteTreeQuietly(temporary);
                    }
                }
            }
        }
        deleteTree(backup);
    }

    private void copyDirectoryTree(final Path sourceDir, final Path targetDir) throws IOException {
        verifyNoLinksInTree(sourceDir);
        Files.createDirectories(targetDir);
        try (var walk = Files.walk(sourceDir)) {
            for (Path entry : walk.toList()) {
                if (Files.isSymbolicLink(entry)) throw new IOException("symbolic link rejected: " + entry);
                final Path relative = sourceDir.relativize(entry);
                final Path dest = targetDir.resolve(relative).normalize();
                if (!dest.startsWith(targetDir)) throw new IOException("directory copy escaped target");
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(dest);
                } else if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    if (dest.getParent() != null) Files.createDirectories(dest.getParent());
                    final ConfinedPluginFiles.ParentIdentity destParent = files.parent(dest);
                    backupCopier.copy(entry, dest, destParent);
                } else {
                    throw new IOException("unsupported file type in plugin directory: " + entry);
                }
            }
        }
    }

    private static void verifyNoLinksInTree(final Path root) throws IOException {
        if (Files.isSymbolicLink(root)) throw new IOException("symbolic link rejected: " + root);
        try (var walk = Files.walk(root)) {
            for (Path path : walk.toList()) {
                if (Files.isSymbolicLink(path)) throw new IOException("symbolic link rejected: " + path);
            }
        }
    }

    private static boolean matchesStagedArtifact(
            final Path stagedPath,
            final boolean pythonZip,
            final String pluginId,
            final String version,
            final String descriptorSha256,
            final String artifactSha256,
            final long artifactSize) {
        if (pythonZip) {
            return PythonPluginZipInstaller.matches(
                    stagedPath, pluginId, version, descriptorSha256, artifactSha256, artifactSize);
        }
        return PluginJarPreflight.matches(
                stagedPath, pluginId, version, descriptorSha256, artifactSha256, artifactSize);
    }

    private List<Operation> readOperations() {
        return readJournal(journal).operations();
    }

    private record JournalSnapshot(Path file, List<Operation> operations, String snapshot) {}

    private JournalSnapshot readJournal(final Path file) {
        try {
            files.rejectLinks(file);
            final BasicFileAttributes attributes =
                    Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.size() > MAX_JOURNAL_BYTES) throw new IOException();
            final byte[] bytes;
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                bytes = input.readNBytes(MAX_JOURNAL_BYTES + 1);
            }
            if (bytes.length > MAX_JOURNAL_BYTES) throw new IOException();
            final JsonNode root = JSON.readTree(bytes);
            if (!(root instanceof ObjectNode journal)
                    || !hasOnlyFields(journal, JOURNAL_FIELDS)
                    || !journal.path("format").asText().equals("turboism.plugin.pending")
                    || journal.path("schemaVersion").asInt() != 1
                    || !journal.path("operations").isArray()) throw new IOException();
            final List<Operation> result = new ArrayList<>();
            for (JsonNode node : journal.path("operations")) result.add(Operation.from(node));
            return new JournalSnapshot(file, result, snapshotOf(file, bytes));
        } catch (NoSuchFileException missing) {
            return new JournalSnapshot(file, new ArrayList<>(), snapshotOf(file, new byte[0]));
        } catch (IOException | RuntimeException failure) {
            throw new PendingJournalInvalidException(failure);
        }
    }

    private void writeOperations(final List<Operation> operations) {
        try {
            Files.createDirectories(staging);
            final ConfinedPluginFiles.ParentIdentity parent = files.parent(journal);
            final ObjectNode root = JSON.createObjectNode();
            root.put("format", "turboism.plugin.pending");
            root.put("schemaVersion", 1);
            // Generation changes even when a user re-stages byte-identical operations (ABA protection).
            root.put("revision", UUID.randomUUID().toString());
            final ArrayNode values = root.putArray("operations");
            operations.stream()
                    .sorted(Comparator.comparing(operation -> operation.pluginId))
                    .forEach(operation -> values.add(operation.json()));
            final byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
            if (bytes.length > MAX_JOURNAL_BYTES) throw new IOException("pending journal too large");
            files.writeBytes(journal, bytes, parent, true);
        } catch (IOException failure) {
            throw new IllegalStateException("PLUGIN_PENDING_WRITE_FAILED", failure);
        }
    }

    private void cleanupOrphans() {
        try {
            if (!Files.isDirectory(packages, LinkOption.NOFOLLOW_LINKS)) return;
            files.rejectLinks(packages);
            try (var entries = Files.list(packages)) {
                for (Path path : entries.toList()) deleteQuietly(path);
            }
        } catch (IOException ignored) {
        }
    }

    private static List<Operation> withoutPlugin(final List<Operation> input, final String pluginId) {
        final List<Operation> result = new ArrayList<>(input);
        result.removeIf(operation -> operation.pluginId.equals(pluginId));
        return result;
    }

    /** A transaction journal is authoritative: unknown fields must not be applied by an older reader. */
    private static boolean hasOnlyFields(final ObjectNode node, final java.util.Set<String> allowed) {
        return hasOnlyFields(node, allowed, java.util.Set.of());
    }

    private static boolean hasOnlyFields(
            final ObjectNode node, final java.util.Set<String> allowed, final java.util.Set<String> optional) {
        final var names = node.fieldNames();
        while (names.hasNext()) {
            final String name = names.next();
            if (!allowed.contains(name) && !optional.contains(name)) return false;
        }
        return true;
    }

    /** Retired fields are optional; every field this build writes is still mandatory. */
    private static boolean hasAllFields(final ObjectNode node, final java.util.Set<String> required) {
        for (final String field : required) {
            if (!node.has(field)) return false;
        }
        return true;
    }

    @FunctionalInterface
    private interface LockedAction<T> {
        T run();
    }

    /** The OS lock and its channel; both are released together when the outermost action returns. */
    private record HeldLock(FileChannel channel, FileLock lock) {}

    /**
     * The journal transaction could not take its cross-process lock. Callers map it to their own
     * fail-closed outcome rather than writing a journal they cannot serialize.
     */
    private static final class JournalLockFailure extends IllegalStateException {
        JournalLockFailure(final Throwable cause) {
            super("PLUGIN_PENDING_LOCK_FAILED", cause);
        }
    }

    /**
     * Runs one journal transaction under both locks: the per-path JVM monitor from {@link PathLocks}
     * (so two {@code PendingPluginOperations} instances in one process serialize) and an operating-
     * system file lock on {@code state/runtime/plugin-management/pending.lock} (so two processes do).
     *
     * <p>The monitor is reentrant and the file lock is acquired only at nesting depth zero, so the
     * nested entry points ({@code stage(Path)} → {@code stage(PreparedPluginJar)} → {@code
     * discardIfUnreferenced}, {@code stageBatch(List)} → {@code stageBatch(List, List)}, {@code
     * discardPendingChanges} → {@code discardIfUnreferenced}) never try to lock the same file
     * twice, which would raise {@link java.nio.channels.OverlappingFileLockException} even in one
     * process.</p>
     */
    private <T> T withJournalLock(final LockedAction<T> action) {
        synchronized (journalLock) {
            final int depth = journalLockDepth.get();
            if (depth == 0) acquireJournalFileLock();
            journalLockDepth.set(depth + 1);
            try {
                return action.run();
            } finally {
                final int remaining = journalLockDepth.get() - 1;
                journalLockDepth.set(remaining);
                if (remaining == 0) releaseJournalFileLock();
            }
        }
    }

    /**
     * Creates the private staging directory and takes the journal's OS lock. A symlinked or
     * non-regular lock file is refused instead of followed, exactly like every other runtime-owned
     * path. The lock is released by the operating system if this process dies, so a crash never
     * leaves a lock a later run has to interpret or break.
     *
     * <p>{@link java.nio.channels.OverlappingFileLockException} cannot occur through this method:
     * the monitor is held and the file lock is taken once at nesting depth zero. It is still mapped
     * to {@link JournalLockFailure} with every other acquisition failure, so a foreign locker in the
     * same JVM degrades to the caller's fail-closed outcome instead of escaping as a runtime error.
     */
    private void acquireJournalFileLock() {
        try {
            Files.createDirectories(staging);
            files.rejectLinks(staging);
            final Path lockFile = staging.resolve(LOCK_FILE);
            if (Files.isSymbolicLink(lockFile)) throw new IOException("pending.lock is a symbolic link");
            if (Files.exists(lockFile, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(lockFile, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("pending.lock is not a regular file");
            }
            final FileChannel channel = FileChannel.open(
                    lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            try {
                journalFileLock.set(new HeldLock(channel, channel.lock()));
            } catch (IOException | RuntimeException failure) {
                channel.close();
                throw failure;
            }
        } catch (IOException | RuntimeException failure) {
            throw new JournalLockFailure(failure);
        }
    }

    private void releaseJournalFileLock() {
        final HeldLock held = journalFileLock.get();
        journalFileLock.remove();
        if (held == null) return;
        try {
            held.lock().release();
        } catch (IOException ignored) {
            // Closing the channel below releases the lock in every case.
        } finally {
            try {
                held.channel().close();
            } catch (IOException ignored) {
                // best effort; the OS releases the lock when the descriptor closes
            }
        }
    }

    private static void copySnapshot(
            final Path source, final Path snapshot, final ConfinedPluginFiles.ParentIdentity parent)
            throws IOException {
        parent.verify();
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(source)) {
            throw new IOException("staged path rejected");
        }
        try (FileChannel input = FileChannel.open(source, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                FileChannel output = FileChannel.open(
                        snapshot, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            final ByteBuffer buffer = ByteBuffer.allocateDirect(64 * 1024);
            while (input.read(buffer) >= 0) {
                buffer.flip();
                while (buffer.hasRemaining()) output.write(buffer);
                buffer.clear();
            }
            output.force(true);
        }
        parent.verify();
    }

    private static void deleteQuietly(final Path path) {
        if (path != null)
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
            }
    }

    private static void deleteTreeQuietly(final Path path) {
        try {
            deleteTree(path);
        } catch (IOException ignored) {
        }
    }

    private static void deleteTree(final Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                if (Files.isSymbolicLink(path)) throw new IOException("symbolic link rejected");
                Files.deleteIfExists(path);
            }
        }
    }

    @FunctionalInterface
    interface SnapshotCopier {
        void copy(Path source, Path snapshot, ConfinedPluginFiles.ParentIdentity parent) throws IOException;
    }

    record StagedInstall(boolean accepted, String code, PreparedPluginJar prepared) {}

    record StagedUninstall(boolean accepted, String code) {}
    /** What happened to the plugin directory when the pending journal was applied. */
    public enum Status {
        /** All journalled operations were applied. */
        APPLIED,
        /** The apply failed and the staged changes were rolled back. */
        ROLLED_BACK,
        /** Failed intent is suspended; installed plugins are untouched and may run. */
        DEFERRED,
        /** The journal could not be applied safely; manual recovery is required. */
        RECOVERY_REQUIRED
    }
    /**
     * Outcome of applying the pending-operations journal.
     *
     * @param status what happened to the plugin directory
     * @param code stable diagnostic code identifying the specific outcome, for logs and tests
     */
    public record ApplyResult(Status status, String code) {
        /**
         * @return {@code true} only when {@link #status()} is {@link Status#APPLIED}; a
         *         rolled-back or recovery-required apply does not count
         */
        public boolean applied() {
            return status == Status.APPLIED;
        }
    }

    private static final class PendingJournalInvalidException extends IllegalStateException {
        PendingJournalInvalidException(final Throwable cause) {
            super("PLUGIN_PENDING_INVALID", cause);
        }
    }

    record Operation(
            String type,
            String pluginId,
            String stagedJar,
            String version,
            String descriptorSha256,
            String jarSha256,
            long jarSize,
            String artifactType) {
        Operation(
                final String type,
                final String pluginId,
                final String stagedJar,
                final String version,
                final String descriptorSha256,
                final String jarSha256,
                final long jarSize) {
            this(type, pluginId, stagedJar, version, descriptorSha256, jarSha256, jarSize, ARTIFACT_TYPE_JAR);
        }

        boolean isPythonZip() {
            return ARTIFACT_TYPE_PYTHON_ZIP.equals(artifactType);
        }

        static Operation install(final PreparedPluginJar prepared) {
            return new Operation(
                    TYPE_INSTALL,
                    prepared.descriptor().id(),
                    prepared.stagedJar().toString(),
                    prepared.descriptor().version(),
                    prepared.descriptorSha256(),
                    prepared.jarSha256(),
                    prepared.jarSize(),
                    prepared.isPythonZip() ? ARTIFACT_TYPE_PYTHON_ZIP : ARTIFACT_TYPE_JAR);
        }

        static Operation uninstall(final String id) {
            return new Operation(TYPE_UNINSTALL, id, "", "", "", "", 0, ARTIFACT_TYPE_JAR);
        }

        ObjectNode json() {
            final ObjectNode node = JSON.createObjectNode();
            node.put("type", type);
            node.put("pluginId", pluginId);
            node.put("stagedJar", stagedJar);
            node.put("version", version);
            node.put("descriptorSha256", descriptorSha256);
            node.put("jarSha256", jarSha256);
            node.put("jarSize", jarSize);
            node.put("artifactType", artifactType);
            return node;
        }

        /**
         * Reads one operation, accepting the optional {@code artifactType} field (defaulting to
         * {@code JAR} for legacy journals) and the retired {@code rawSha256} field. Every other
         * unknown field still fails closed: a journal is execution authority, so an older reader
         * must never act on a semantic field it cannot interpret.
         */
        static Operation from(final JsonNode node) {
            if (!(node instanceof ObjectNode operation)
                    || !hasOnlyFields(operation, OPERATION_FIELDS, OPTIONAL_OPERATION_FIELDS)
                    || !hasAllFields(operation, OPERATION_FIELDS)) throw new IllegalArgumentException();
            final String type = node.path("type").asText();
            final String pluginId = node.path("pluginId").asText();
            if (!(type.equals(TYPE_INSTALL) || type.equals(TYPE_UNINSTALL)) || pluginId.isBlank())
                throw new IllegalArgumentException();
            final String artifactType =
                    operation.has("artifactType") ? node.path("artifactType").asText() : ARTIFACT_TYPE_JAR;
            if (!(ARTIFACT_TYPE_JAR.equals(artifactType) || ARTIFACT_TYPE_PYTHON_ZIP.equals(artifactType))) {
                throw new IllegalArgumentException();
            }
            return new Operation(
                    type,
                    pluginId,
                    node.path("stagedJar").asText(),
                    node.path("version").asText(),
                    node.path("descriptorSha256").asText(),
                    node.path("jarSha256").asText(),
                    node.path("jarSize").asLong(),
                    artifactType);
        }
    }
}
