package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** Static bridge called only by verified host bytecode transformers. */
public final class NativeProjectLifecycleBridge {

    private static final AtomicReference<NativeProjectLifecycleBridge> INSTALLED = new AtomicReference<>();
    private static final AtomicReference<ArchiveLifecycleSink> ARCHIVE_SINK = new AtomicReference<>();
    private static final java.util.concurrent.atomic.AtomicBoolean CONTENT_INGRESS_SEEN =
            new java.util.concurrent.atomic.AtomicBoolean();
    // Pre-initialize inner frame records with the outer bridge class so a later in-place JAR
    // replacement on disk never triggers a deferred NoClassDefFoundError during open or exit.
    private static final FileInvocation SKIPPED_FILE = new FileInvocation(null, null, null, null);
    private static final ExitFrame EMPTY_EXIT = new ExitFrame(null);

    private final ProjectFileLifecycleCoordinator projectFiles;
    private final EditorLifecycleCoordinator editor;
    private final String hostVersion;
    private final ThreadLocal<Deque<FileInvocation>> files = ThreadLocal.withInitial(ArrayDeque::new);
    private final ThreadLocal<Deque<ExitFrame>> exits = ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * Creates a new {@code NativeProjectLifecycleBridge} instance.
     *
     * @param projectFiles the project files
     * @param editor the editor
     * @param hostVersion the host version
     */
    public NativeProjectLifecycleBridge(
            final ProjectFileLifecycleCoordinator projectFiles,
            final EditorLifecycleCoordinator editor,
            final String hostVersion) {
        this.projectFiles = Objects.requireNonNull(projectFiles, "projectFiles");
        this.editor = Objects.requireNonNull(editor, "editor");
        this.hostVersion = Requirements.text(hostVersion, "hostVersion");
    }

    /**
     * Publishes the bridge instance the transformed host bytecode calls into. Exactly one bridge may be
     * installed at a time; the previous one must be uninstalled first.
     *
     * @param bridge the bridge to make current
     * @throws NullPointerException when {@code bridge} is null
     * @throws IllegalStateException when a bridge is already installed
     */
    public static void install(final NativeProjectLifecycleBridge bridge) {
        if (!INSTALLED.compareAndSet(null, Objects.requireNonNull(bridge, "bridge"))) {
            throw new IllegalStateException("Native project lifecycle bridge is already installed.");
        }
    }

    /**
     * Registers a runtime-owned sink notified on native project open and save path correlation.
     *
     * @param sink archive lifecycle sink, or {@code null} to clear
     */
    public static void setArchiveLifecycleSink(final ArchiveLifecycleSink sink) {
        ARCHIVE_SINK.set(sink);
    }

    /**
     * Clears the archive lifecycle sink only if {@code expectedSink} is still installed, preventing
     * a stale session close from clearing a newer session's sink.
     *
     * @param expectedSink sink instance expected to be currently installed
     * @return {@code true} if the sink matched and was cleared
     */
    public static boolean clearArchiveLifecycleSink(final ArchiveLifecycleSink expectedSink) {
        return ARCHIVE_SINK.compareAndSet(Objects.requireNonNull(expectedSink, "expectedSink"), null);
    }

    /**
     * Returns the currently installed archive lifecycle sink, or {@code null} when none is set.
     *
     * @return active archive lifecycle sink, or {@code null}
     */
    public static ArchiveLifecycleSink archiveLifecycleSink() {
        return ARCHIVE_SINK.get();
    }

    /** Callback sink decoupling native project lifecycle ingress from document archive persistence. */
    public interface ArchiveLifecycleSink {

        /**
         * Associates a document identifier with its backing project archive path.
         *
         * @param documentId active document identifier
         * @param archivePath backing project archive path
         */
        void associateDocumentPath(String documentId, Path archivePath);

        /**
         * Enriches the current thread's active save context with candidate document identifiers and path.
         *
         * @param candidateDocumentIds ordered candidate document identifiers
         * @param targetPath known backing archive path, or {@code null} when unknown
         */
        void enrichActiveSaveContext(List<String> candidateDocumentIds, Path targetPath);

        /**
         * Notifies the archive subsystem that a document archive has been opened.
         *
         * @param documentId active document identifier
         * @param archivePath opened archive path
         * @param hostLoader optional Cubism host class loader
         * @throws IOException when reading archive extensions fails
         */
        void onDocumentOpened(String documentId, Path archivePath, ClassLoader hostLoader) throws IOException;
    }

    /**
     * Clears the installed bridge only if {@code bridge} is still the current one, so a stale uninstall
     * cannot detach a newer bridge. Instrumented call sites then become no-ops.
     *
     * @param bridge the bridge expected to be current
     * @throws NullPointerException when {@code bridge} is null
     */
    public static void uninstall(final NativeProjectLifecycleBridge bridge) {
        INSTALLED.compareAndSet(Objects.requireNonNull(bridge, "bridge"), null);
    }

    /**
     * Ingress for the host's model open call, injected at method entry. Opens a project-file lifecycle
     * invocation of kind {@code MODEL} typed {@code OPEN}, or {@code CREATE} when no file is supplied.
     * Called on the host thread performing the open; no-op when no bridge is installed, and any failure
     * inside the bridge is swallowed so the host open always proceeds.
     *
     * @param displayName host-supplied document name; blank or null falls back to the file name
     * @param file the file being opened, or null for a newly created document
     * @return {@code true} to proceed with the host operation, or {@code false} when vetoed
     */
    public static boolean beginModelOpen(final String displayName, final File file) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return true;
        return bridge.safeBeginOpen(ProjectContentKind.MODEL, displayName, file, null);
    }

    /**
     * Ingress for the host's animation open call, injected at method entry. Opens a project-file
     * lifecycle invocation of kind {@code ANIMATION}, naming it from the animation object when it
     * exposes a name and otherwise from the file. Fails open exactly like the model variant.
     *
     * @param animation the host animation object being opened, inspected reflectively for its name
     * @param file the file being opened, or null for a newly created animation
     * @return {@code true} to proceed with the host operation, or {@code false} when vetoed
     */
    public static boolean beginAnimationOpen(final Object animation, final File file) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return true;
        return bridge.safeBeginOpen(
                ProjectContentKind.ANIMATION,
                bridge.stringProperty(animation, "getName").orElseGet(() -> fileName(file)),
                file,
                null);
    }

    /**
     * Ingress for save and close calls on already-open content, injected at method entry. Captures a
     * before snapshot of the content and opens a lifecycle invocation for it. Ordinals are passed
     * rather than enum references so the injected bytecode carries no SDK constant-pool dependency; an
     * out-of-range ordinal is treated as a bridge failure and the invocation is skipped rather than
     * disturbing the host call.
     *
     * @param content the open host content object
     * @param kindOrdinal ordinal into {@code ProjectContentKind}
     * @param operationOrdinal ordinal into {@code ProjectFileOperationType}
     * @return {@code true} to proceed with the host operation, or {@code false} when vetoed
     */
    public static boolean beginContent(final Object content, final int kindOrdinal, final int operationOrdinal) {
        if (CONTENT_INGRESS_SEEN.compareAndSet(false, true)) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "lifecycle",
                    "First lifecycle content ingress: content="
                            + (content == null ? "null" : content.getClass().getName())
                            + " kind=" + enumNameOrDash(ProjectContentKind.values(), kindOrdinal)
                            + " operation="
                            + enumNameOrDash(ProjectFileOperationType.values(), operationOrdinal));
        }
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return true;
        return bridge.safeBeginExisting(
                content,
                enumValue(ProjectContentKind.values(), kindOrdinal, "kindOrdinal"),
                enumValue(ProjectFileOperationType.values(), operationOrdinal, "operationOrdinal"));
    }

    /**
     * Normal-return completion for host methods that return the content object. The operation counts as
     * successful when the returned reference is non-null, and the returned object is preferred over the
     * entry-time subject when taking the after snapshot.
     *
     * @param content the value the instrumented host method is returning, possibly null
     */
    public static void completeObject(final Object content) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return;
        bridge.safeCompleteFile(content, content != null, null);
    }

    /**
     * Normal-return completion for host methods that report success as a boolean, such as save and
     * close. The after snapshot is taken from the content captured at entry.
     *
     * @param succeeded the boolean the instrumented host method is returning
     */
    public static void completeBoolean(final boolean succeeded) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return;
        bridge.safeCompleteFile(null, succeeded, null);
    }

    /**
     * Exceptional-return completion for an open project-file invocation: publishes the operation as
     * failed together with the throwable the host is propagating. Does not suppress that throwable.
     *
     * @param failure the exception leaving the instrumented host method
     * @throws NullPointerException when {@code failure} is null and a bridge is installed
     */
    public static void failedFile(final Throwable failure) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return;
        bridge.safeCompleteFile(null, false, Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Ingress for the host's exit command, injected at method entry. Runs the synchronous
     * {@code beforeEditorExit} phase and pushes the resulting invocation onto this thread's exit stack.
     * A failure to begin leaves an empty frame, so the matching completion becomes a no-op and the host
     * exit is never blocked by plugin state. A synchronous veto short-circuits here: no frame is
     * pushed and no completion runs, so no orphan {@code After} phase is published.
     *
     * @return {@code true} to proceed with the host exit, or {@code false} when vetoed
     */
    public static boolean beforeEditorExit() {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return true;
        try {
            EditorLifecycleCoordinator.ExitInvocation invocation = null;
            try {
                invocation = bridge.editor.beginExit(bridge.hostVersion);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Preserve a frame so a nested failed begin cannot complete the outer exit.
            }
            if (invocation != null && invocation.isCancelled()) {
                // A vetoed exit publishes no further phase and records no frame, so the completion
                // stays unreachable and no orphan after event reaches the other subscribers.
                return false;
            }
            bridge.exits.get().push(invocation == null ? EMPTY_EXIT : new ExitFrame(invocation));
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Frame allocation and delayed class resolution are part of native ingress too.
            reportSwallowed("beforeEditorExit", ignored);
        }
        return true;
    }

    /**
     * Normal-return completion for the host's exit command. Publishes the exiting and after-exit
     * callbacks synchronously, because the process may terminate as soon as the host method returns.
     * Only reached when the entry phase was not vetoed, which is why the after phase never appears
     * without its before phase.
     *
     * @param accepted whether the host actually accepted the exit; a rejected exit publishes only the
     *     after phase
     */
    public static void completeEditorExit(final boolean accepted) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return;
        bridge.safeCompleteExit(accepted, null);
    }

    /**
     * Exceptional-return completion for the host's exit command: publishes a rejected exit carrying the
     * failure's class name. Does not suppress the throwable.
     *
     * @param failure the exception leaving the host exit command
     * @throws NullPointerException when {@code failure} is null and a bridge is installed
     */
    public static void failedEditorExit(final Throwable failure) {
        final NativeProjectLifecycleBridge bridge = INSTALLED.get();
        if (bridge == null) return;
        bridge.safeCompleteExit(false, Objects.requireNonNull(failure, "failure"));
    }

    private boolean safeBeginOpen(
            final ProjectContentKind kind, final String displayName, final File file, final Object subject) {
        try {
            return beginOpen(kind, displayName, file, subject);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            reportSwallowed("beginOpen", ignored);
            pushSkippedFileSafely();
            return true;
        }
    }

    private boolean beginOpen(
            final ProjectContentKind kind, final String displayName, final File file, final Object subject) {
        final ProjectFileOperationType operation =
                file == null ? ProjectFileOperationType.CREATE : ProjectFileOperationType.OPEN;
        final ProjectFileOperation request = new ProjectFileOperation(
                kind,
                operation,
                Optional.empty(),
                normalizedDisplayName(displayName, file),
                Optional.ofNullable(file).map(File::getName));
        final ProjectFileLifecycleCoordinator.Invocation invocation = projectFiles.begin(request);
        if (invocation.isCancelled()) {
            // The veto is the whole lifecycle for this call: no before, on, or after phase follows,
            // and no file frame is pushed for a completion that never runs.
            DeferredSemanticLifecycleScope.recordVeto();
            return false;
        }
        DeferredSemanticLifecycleScope.activateBeforeIfPresent();
        files.get().push(new FileInvocation(invocation, subject, null, file));
        return true;
    }

    private boolean safeBeginExisting(
            final Object content, final ProjectContentKind kind, final ProjectFileOperationType operation) {
        try {
            return beginExisting(content, kind, operation);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            reportSwallowed("beginContent", ignored);
            pushSkippedFileSafely();
            return true;
        }
    }

    private void pushSkippedFileSafely() {
        try {
            files.get().push(SKIPPED_FILE);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private boolean beginExisting(
            final Object content, final ProjectContentKind kind, final ProjectFileOperationType operation) {
        final ProjectContentSnapshot beforeSnapshot = snapshot(content, kind, null);
        final Optional<File> contentFile = fileProperty(content);
        final List<String> candidateIds = candidateDocumentIds(beforeSnapshot);
        if (contentFile.isPresent()) {
            associateArchivePathsSafely(candidateIds, contentFile.get());
        }
        final ProjectFileOperation request = new ProjectFileOperation(
                kind,
                operation,
                Optional.of(beforeSnapshot.contentId()),
                beforeSnapshot.name(),
                contentFile.map(File::getName));
        final ProjectFileLifecycleCoordinator.Invocation invocation = projectFiles.begin(request);
        if (invocation.isCancelled()) {
            // Same short-circuit as the open ingress: a vetoed save or close publishes nothing else.
            DeferredSemanticLifecycleScope.recordVeto();
            return false;
        }
        DeferredSemanticLifecycleScope.activateBeforeIfPresent();
        if (operation == ProjectFileOperationType.SAVE) {
            enrichArchiveSaveContextSafely(candidateIds, contentFile.orElse(null));
        }
        files.get().push(new FileInvocation(invocation, content, beforeSnapshot, contentFile.orElse(null)));
        return true;
    }

    private void safeCompleteFile(final Object returnedContent, final boolean succeeded, final Throwable failure) {
        try {
            completeFile(returnedContent, succeeded, failure);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Native completion must never destabilize Cubism.
            reportSwallowed("completeFile", ignored);
        }
    }

    private void completeFile(final Object returnedContent, final boolean succeeded, final Throwable failure) {
        final Deque<FileInvocation> stack = files.get();
        final FileInvocation invocation = stack.poll();
        if (stack.isEmpty()) files.remove();
        if (invocation == null || invocation.lifecycle() == null) return;
        ProjectContentSnapshot completionSnapshot = invocation.beforeSnapshot();
        final Object content = returnedContent != null ? returnedContent : invocation.subject();
        if (content != null) {
            try {
                completionSnapshot = snapshot(
                        content,
                        invocation.lifecycle().operation().kind(),
                        invocation.lifecycle().operation());
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Closing content may already be detached; retain the immutable before snapshot.
            }
        }
        if (completionSnapshot == null) {
            completionSnapshot = placeholder(invocation.lifecycle().operation());
        }
        final ProjectFileOperationType operationType =
                invocation.lifecycle().operation().operation();
        final File resolvedFile = succeeded ? fileProperty(content).orElse(invocation.file()) : null;
        final ClassLoader hostLoader =
                content == null ? null : content.getClass().getClassLoader();
        if (succeeded && resolvedFile != null) {
            final List<String> ids = candidateDocumentIds(completionSnapshot);
            if (operationType == ProjectFileOperationType.OPEN) {
                if (!projectFiles.hasInternalArchiveListeners()) {
                    notifyArchiveOpenedSafely(ids, resolvedFile, hostLoader);
                } else {
                    associateArchivePathsSafely(ids, resolvedFile);
                }
            } else if (operationType == ProjectFileOperationType.SAVE) {
                associateArchivePathsSafely(ids, resolvedFile);
            }
        }
        projectFiles.complete(
                invocation.lifecycle(),
                completionSnapshot,
                succeeded,
                failure,
                resolvedFile == null ? null : resolvedFile.toPath(),
                hostLoader);
    }

    private void safeCompleteExit(final boolean accepted, final Throwable failure) {
        try {
            completeExit(accepted, failure);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Native completion must never destabilize Cubism.
        }
    }

    private void completeExit(final boolean accepted, final Throwable failure) {
        final Deque<ExitFrame> stack = exits.get();
        final ExitFrame frame = stack.poll();
        if (stack.isEmpty()) exits.remove();
        if (frame != null && frame.invocation() != null) {
            editor.completeExit(frame.invocation(), accepted, failure);
        }
    }

    private ProjectContentSnapshot snapshot(
            final Object content, final ProjectContentKind kind, final ProjectFileOperation fallback) {
        Objects.requireNonNull(content, "content");
        final String id = kind == ProjectContentKind.MODEL || kind == ProjectContentKind.ANIMATION
                ? ProjectContentIdentity.forLifecycleContent(kind, content)
                : kind.name().toLowerCase(java.util.Locale.ROOT) + ":"
                        + Integer.toUnsignedString(System.identityHashCode(content), 16);
        final Optional<File> file = fileProperty(content);
        if (kind == ProjectContentKind.MODEL) {
            final String name =
                    stringProperty(content, "getModelName").orElseGet(() -> fallbackName(fallback, file.orElse(null)));
            final List<String> documents =
                    stringProperty(content, "getDocumentUID").map(List::of).orElseGet(List::of);
            return new ProjectContentSnapshot(id, name, kind, Optional.empty(), documents, List.of());
        }
        if (kind == ProjectContentKind.ANIMATION) {
            final Object animation = invoke(content, "getAnimation").orElse(null);
            final String name =
                    stringProperty(animation, "getName").orElseGet(() -> fallbackName(fallback, file.orElse(null)));
            final List<String> documents = new ArrayList<>();
            final Object sceneDocs = invoke(content, "getSceneDocs").orElse(null);
            if (sceneDocs instanceof Iterable<?> iterable) {
                for (Object document : iterable) {
                    stringProperty(document, "getDocumentUID").ifPresent(documents::add);
                }
            }
            return new ProjectContentSnapshot(id, name, kind, Optional.empty(), documents, List.of());
        }
        return new ProjectContentSnapshot(
                id, fallbackName(fallback, file.orElse(null)), kind, Optional.empty(), List.of(), List.of());
    }

    private static ProjectContentSnapshot placeholder(final ProjectFileOperation operation) {
        return new ProjectContentSnapshot(
                operation
                        .contentId()
                        .orElseGet(() -> operation.kind().name().toLowerCase(java.util.Locale.ROOT) + ":pending"),
                operation.displayName(),
                operation.kind(),
                Optional.empty(),
                List.of(),
                List.of());
    }

    private Optional<String> fileName(final Object content) {
        return fileProperty(content).map(File::getName);
    }

    private Optional<File> fileProperty(final Object content) {
        return invoke(content, "getFile").filter(File.class::isInstance).map(File.class::cast);
    }

    private static Optional<String> stringProperty(final Object target, final String method) {
        return invoke(target, method)
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(value -> !value.isBlank());
    }

    private static Optional<Object> invoke(final Object target, final String methodName) {
        if (target == null) return Optional.empty();
        try {
            final Method method = MethodHandleCache.method(target.getClass(), methodName);
            return Optional.ofNullable(HostHandleBinder.invokeMethod(method, target));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static String normalizedDisplayName(final String displayName, final File file) {
        if (displayName != null && !displayName.isBlank()) return displayName;
        return fileName(file);
    }

    private static String fallbackName(final ProjectFileOperation fallback, final File file) {
        if (fallback != null && !fallback.displayName().isBlank()) return fallback.displayName();
        return fileName(file);
    }

    private static String fileName(final File file) {
        if (file == null || file.getName().isBlank()) return "Untitled";
        return file.getName();
    }

    private static <T> T enumValue(final T[] values, final int ordinal, final String name) {
        if (ordinal < 0 || ordinal >= values.length) {
            throw new IllegalArgumentException(name + " is out of range");
        }
        return values[ordinal];
    }

    private static String enumNameOrDash(final Enum<?>[] values, final int ordinal) {
        return ordinal >= 0 && ordinal < values.length ? values[ordinal].name() : "-";
    }

    /**
     * Native ingress still fails open, but the swallowed cause is reported to runtime diagnostics
     * so host-validation evidence keeps the real failure instead of a silent event gap.
     */
    private static void reportSwallowed(final String phase, final Throwable failure) {
        dev.turboism.runtime.log.RuntimeDiagnostics.error(
                "lifecycle",
                "Lifecycle ingress swallowed at " + phase + " ("
                        + failure.getClass().getName() + ": " + failure.getMessage() + ")",
                null);
    }

    /**
     * Resolves the primary document identifier for a host modeling document, preferring
     * {@code getDocumentUID()} when present and falling back to {@link ProjectContentIdentity}.
     *
     * @param modelingDocument active host modeling document
     * @return resolved document identifier
     */
    public static String resolveModelDocumentId(final Object modelingDocument) {
        Objects.requireNonNull(modelingDocument, "modelingDocument");
        return stringProperty(modelingDocument, "getDocumentUID")
                .orElseGet(
                        () -> ProjectContentIdentity.forLifecycleContent(ProjectContentKind.MODEL, modelingDocument));
    }

    private static List<String> candidateDocumentIds(final ProjectContentSnapshot snapshot) {
        final List<String> ids = new ArrayList<>(snapshot.documentIds().size() + 1);
        for (final String docId : snapshot.documentIds()) {
            if (docId != null && !docId.isBlank() && !ids.contains(docId)) {
                ids.add(docId);
            }
        }
        if (snapshot.contentId() != null && !snapshot.contentId().isBlank() && !ids.contains(snapshot.contentId())) {
            ids.add(snapshot.contentId());
        }
        return ids;
    }

    private static void associateArchivePathsSafely(final List<String> documentIds, final File file) {
        final ArchiveLifecycleSink sink = ARCHIVE_SINK.get();
        if (sink == null) {
            return;
        }
        try {
            final Path path = file.toPath();
            for (final String id : documentIds) {
                sink.associateDocumentPath(id, path);
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            reportSwallowed("associateArchivePaths", ignored);
        }
    }

    private static void enrichArchiveSaveContextSafely(final List<String> documentIds, final File file) {
        final ArchiveLifecycleSink sink = ARCHIVE_SINK.get();
        if (sink == null) {
            return;
        }
        try {
            sink.enrichActiveSaveContext(documentIds, file == null ? null : file.toPath());
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            reportSwallowed("enrichArchiveSaveContext", ignored);
        }
    }

    private static void notifyArchiveOpenedSafely(
            final List<String> documentIds, final File file, final ClassLoader hostLoader) {
        final ArchiveLifecycleSink sink = ARCHIVE_SINK.get();
        if (sink == null || documentIds.isEmpty()) {
            return;
        }
        try {
            final Path path = file.toPath();
            final String primaryId = documentIds.get(0);
            sink.onDocumentOpened(primaryId, path, hostLoader);
            for (int i = 1; i < documentIds.size(); i++) {
                sink.associateDocumentPath(documentIds.get(i), path);
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "archive",
                    "Document archive extension read failed safely on open for " + file + ": "
                            + ignored.getClass().getName() + ": " + ignored.getMessage());
        }
    }

    private record FileInvocation(
            ProjectFileLifecycleCoordinator.Invocation lifecycle,
            Object subject,
            ProjectContentSnapshot beforeSnapshot,
            File file) {}

    private record ExitFrame(EditorLifecycleCoordinator.ExitInvocation invocation) {}
}
