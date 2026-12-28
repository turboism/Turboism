package dev.turboism.plugin.recentpreview;

import dev.turboism.plugin.recentpreview.cache.PreviewCache;
import dev.turboism.plugin.recentpreview.cache.PreviewCacheWriteResult;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewDeletedEvent;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Captures preview thumbnails for recent files and serves them from an in-memory
 * copy of the disk cache. The disk cache ({@link PreviewCache}) remains the
 * source of truth across sessions; the memory map exists only so the popup renderer
 * can answer synchronously on the host UI thread.
 */
public final class RecentPreviewController {

    static final int THUMBNAIL_SIZE = 300;
    private static final String ANIMATION_PROJECT_EXTENSION = ".can3";

    private final RecentFileService recentFiles;
    private final ScreenshotCaptureService screenshots;
    private final PreviewCache cache;
    private final Consumer<RecentPreviewCapturedEvent> capturedListener;
    private final Consumer<RecentPreviewDeletedEvent> deletedListener;
    private volatile boolean enabled;
    private final java.util.concurrent.atomic.AtomicLong generation = new java.util.concurrent.atomic.AtomicLong();
    private final Object filesLock = new Object();
    private volatile List<RecentFileSummary> files = List.of();
    private final Map<RecentFileId, byte[]> images = new ConcurrentHashMap<>();
    private final Map<RecentFileId, Long> inFlight = new ConcurrentHashMap<>();

    /** Last last-modified value successfully cached for each id (poll-track dedupe). */
    private final Map<RecentFileId, Long> lastCapturedModified = new ConcurrentHashMap<>();

    /**
     * Creates a new {@code RecentPreviewController} instance.
     *
     * @param recentFiles the recent files
     * @param screenshots the screenshots
     * @param cache the cache
     */
    public RecentPreviewController(
            final RecentFileService recentFiles, final ScreenshotCaptureService screenshots, final PreviewCache cache) {
        this(recentFiles, screenshots, cache, ignored -> {});
    }

    /**
     * Creates a controller that also publishes each committed capture to
     * {@code capturedListener}. The listener is a side channel: a listener failure must
     * never fail the cache write or popup refresh.
     *
     * @param recentFiles the recent files
     * @param screenshots the screenshots
     * @param cache the cache
     * @param capturedListener the captured listener
     */
    public RecentPreviewController(
            final RecentFileService recentFiles,
            final ScreenshotCaptureService screenshots,
            final PreviewCache cache,
            final Consumer<RecentPreviewCapturedEvent> capturedListener) {
        this(recentFiles, screenshots, cache, capturedListener, ignored -> {});
    }

    /**
     * Creates a controller that publishes committed captures and deletions. Both listeners
     * are side channels: a listener failure never fails the cache operation.
     *
     * @param recentFiles the recent files
     * @param screenshots the screenshots
     * @param cache the cache
     * @param capturedListener the captured listener
     * @param deletedListener the deleted listener
     */
    public RecentPreviewController(
            final RecentFileService recentFiles,
            final ScreenshotCaptureService screenshots,
            final PreviewCache cache,
            final Consumer<RecentPreviewCapturedEvent> capturedListener,
            final Consumer<RecentPreviewDeletedEvent> deletedListener) {
        this.recentFiles = Objects.requireNonNull(recentFiles, "recentFiles");
        this.screenshots = Objects.requireNonNull(screenshots, "screenshots");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.capturedListener = Objects.requireNonNull(capturedListener, "capturedListener");
        this.deletedListener = Objects.requireNonNull(deletedListener, "deletedListener");
    }

    /**
     * Allows capture and serving of previews. Does not itself read the host recent-file
     * list or populate the memory cache; call {@code refresh()} for that.
     */
    public void enable() {
        generation.incrementAndGet();
        enabled = true;
    }

    /**
     * Stops preview activity and drops all in-memory state: cached images, the recent-file
     * projection, in-flight capture tracking, and capture dedupe marks.
     *
     * <p>The on-disk cache is left untouched, so previews survive to the next session.</p>
     */
    public void disable() {
        enabled = false;
        generation.incrementAndGet();
        images.clear();
        inFlight.clear();
        lastCapturedModified.clear();
        synchronized (filesLock) {
            files = List.of();
        }
    }

    /**
     * @return whether previews are currently being served and captured; read from a
     *     volatile field, so it is safe to call from the host UI thread
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Re-reads the host recent-file projection; empty once disabled.
     *
     * @return the refresh
     */
    public CompletionStage<List<RecentFileSummary>> refresh() {
        return CompletableFuture.completedStage(refreshFiles());
    }

    List<RecentFileSummary> refreshFiles() {
        synchronized (filesLock) {
            if (!enabled) {
                return List.of();
            }
            final List<RecentFileSummary> refreshed = List.copyOf(recentFiles.list());
            if (!enabled) {
                return List.of();
            }
            files = refreshed;
            pruneToLive(refreshed);
            return refreshed;
        }
    }

    /** Drops memory entries whose id left the recent list; live ids keep their data. */
    private void pruneToLive(final List<RecentFileSummary> liveFiles) {
        final java.util.Set<RecentFileId> live = new java.util.HashSet<>();
        for (RecentFileSummary file : liveFiles) live.add(file.id());
        images.keySet().retainAll(live);
        lastCapturedModified.keySet().retainAll(live);
    }

    /**
     * Fills the memory map and last-modified dedupe table from the disk cache for the current recent files.
     *
     * @return the preload
     */
    public CompletionStage<Void> preload() {
        final long loadGeneration = generation.get();
        return refresh().thenCompose(current -> {
            if (current.isEmpty()) return CompletableFuture.completedStage(null);
            return cache.loadPng(current).thenAccept(loaded -> {
                if (!enabled || generation.get() != loadGeneration) return;
                images.clear();
                images.putAll(loaded);
                lastCapturedModified.clear();
                for (RecentFileSummary file : current) {
                    if (loaded.containsKey(file.id())) {
                        file.lastModified()
                                .ifPresent(modified -> lastCapturedModified.put(file.id(), modified.toEpochMilli()));
                    }
                }
            });
        });
    }

    /**
     * Hook-track capture (exact timing): always dispatches for the id; only truly
     * concurrent duplicates are suppressed via the in-flight set. Successful writes
     * record the file's last-modified value so deduplicated captures do not re-fire for
     * the same content state.
     *
     * @param id the id
     * @return the capture
     */
    public CompletionStage<PreviewCacheWriteResult> capture(final RecentFileId id) {
        return dispatchCapture(id, false);
    }

    /**
     * Event-driven capture with optional cache deduplication. When {@code dedupe} is {@code true}
     * and the entry is already cached with an unchanged {@code lastModified} timestamp, capture is
     * skipped without invoking the screenshot service.
     *
     * @param id recent-file identity
     * @param dedupe {@code true} to skip capture when the in-memory cache is already up to date
     * @return a completion stage yielding the cache write result
     */
    public CompletionStage<PreviewCacheWriteResult> capture(final RecentFileId id, final boolean dedupe) {
        return dispatchCapture(id, dedupe);
    }

    /**
     * Poll-track capture (robustness): skipped when a capture was already stored
     * for the same id + last-modified (by the hook track or an earlier poll tick).
     * Failed captures remain eligible for a later tick.
     *
     * @param id the id
     * @return the poll capture
     */
    public CompletionStage<PreviewCacheWriteResult> pollCapture(final RecentFileId id) {
        return dispatchCapture(id, true);
    }

    private CompletionStage<PreviewCacheWriteResult> dispatchCapture(final RecentFileId id, final boolean dedupe) {
        Objects.requireNonNull(id, "id");
        if (!enabled) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.DISABLED);
        }
        final long captureGeneration = generation.get();
        if (inFlight.putIfAbsent(id, captureGeneration) != null) {
            // A capture is already running for this id; the first request refreshes the popup.
            return CompletableFuture.completedStage(PreviewCacheWriteResult.DISABLED);
        }
        try {
            return captureFile(id, dedupe, captureGeneration)
                    .whenComplete((ignored, failure) -> inFlight.remove(id, captureGeneration));
        } catch (RuntimeException failure) {
            inFlight.remove(id, captureGeneration);
            return targetUnavailable(failure)
                    ? CompletableFuture.completedStage(PreviewCacheWriteResult.RECENT_FILE_UNAVAILABLE)
                    : CompletableFuture.failedStage(failure);
        }
    }

    private CompletionStage<PreviewCacheWriteResult> captureFile(
            final RecentFileId id, final boolean dedupe, final long captureGeneration) {
        RecentFileSummary file = find(id);
        if (file == null) {
            files = List.copyOf(recentFiles.list());
            pruneToLive(files);
            file = find(id);
        }
        if (file == null) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.RECENT_FILE_UNAVAILABLE);
        }
        if (isAnimationProject(file)) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.DISABLED);
        }
        final Optional<Instant> modified = file.lastModified();
        if (dedupe && isCachedUpToDate(id, modified)) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.DISABLED);
        }
        final RecentFileSummary target = file;
        return screenshots
                .capture(new ScreenshotCaptureRequest(id, THUMBNAIL_SIZE, THUMBNAIL_SIZE))
                .handle((result, failure) -> targetUnavailable(failure)
                        ? CompletableFuture.completedStage(PreviewCacheWriteResult.RECENT_FILE_UNAVAILABLE)
                        : failure != null
                                ? CompletableFuture.<PreviewCacheWriteResult>failedStage(failure)
                                : captureResult(id, target, captureGeneration, result))
                .thenCompose(stage -> stage);
    }

    private CompletionStage<PreviewCacheWriteResult> captureResult(
            final RecentFileId id,
            final RecentFileSummary target,
            final long captureGeneration,
            final dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult result) {
        if (!enabled || generation.get() != captureGeneration) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.DISABLED);
        }
        if (!id.equals(result.id())) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.RECENT_FILE_UNAVAILABLE);
        }
        return cache.store(target, result.image(), () -> enabled && generation.get() == captureGeneration)
                .thenApply(stored -> {
                    if (stored == PreviewCacheWriteResult.STORED && enabled && generation.get() == captureGeneration) {
                        images.put(id, result.image().png());
                        target.lastModified()
                                .ifPresentOrElse(
                                        modified -> lastCapturedModified.put(id, modified.toEpochMilli()),
                                        () -> lastCapturedModified.remove(id));
                        try {
                            capturedListener.accept(
                                    new RecentPreviewCapturedEvent(id, target.displayName(), result.image()));
                        } catch (RuntimeException ignored) {
                            // The capture is already committed; observer failures stay isolated.
                        }
                    }
                    return generation.get() == captureGeneration ? stored : PreviewCacheWriteResult.DISABLED;
                });
    }

    private boolean isCachedUpToDate(final RecentFileId id, final Optional<Instant> modified) {
        if (!images.containsKey(id)) {
            return false;
        }
        if (modified.isPresent()) {
            return modified.get().toEpochMilli() == lastCapturedModified.getOrDefault(id, Long.MIN_VALUE);
        }
        return true;
    }

    private static boolean targetUnavailable(final Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException) {
            if (cause.getCause() == null) break;
            cause = cause.getCause();
        }
        return cause instanceof ScreenshotCaptureTargetUnavailableException;
    }

    /**
     * The cached PNG bytes for one id, or empty when not cached.
     *
     * @param id the id
     * @return the image
     */
    public Optional<byte[]> image(final RecentFileId id) {
        return Optional.ofNullable(images.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Deletes the cached preview of one recent file and publishes the deletion.
     *
     * <p>The in-memory copy and the dedupe mark drop first, so a later poll tick may capture the
     * file again. The disk removal then runs; a successful removal publishes
     * {@link RecentPreviewDeletedEvent} to every dependent surface.</p>
     *
     * @param id the id
     * @return the delete
     */
    public CompletionStage<Boolean> delete(final RecentFileId id) {
        Objects.requireNonNull(id, "id");
        images.remove(id);
        lastCapturedModified.remove(id);
        return cache.delete(id).thenApply(removed -> {
            try {
                deletedListener.accept(new RecentPreviewDeletedEvent(id));
            } catch (RuntimeException ignored) {
                // The deletion is already committed; observer failures stay isolated.
            }
            return removed;
        });
    }

    /**
     * Maps an opened/saved model to a recent-file id. The file-name hint from the
     * {@code before*} hook is preferred (it is the real file name with extension);
     * the model name is matched against the display-name stem as a fallback.
     *
     * @param modelName the model name
     * @param fileNameHint the file name hint
     * @return the resolved id
     */
    public Optional<RecentFileId> resolveId(final String modelName, final Optional<String> fileNameHint) {
        final List<RecentFileSummary> current = files;
        if (current.isEmpty()) {
            files = List.copyOf(recentFiles.list());
        }
        return resolveIdIn(files, modelName, fileNameHint);
    }

    static Optional<RecentFileId> resolveIdIn(
            final List<RecentFileSummary> candidates, final String modelName, final Optional<String> fileNameHint) {
        if (fileNameHint.isPresent()) {
            for (RecentFileSummary candidate : candidates) {
                if (candidate.displayName().equals(fileNameHint.get())) {
                    return Optional.of(candidate.id());
                }
            }
        }
        if (modelName == null || modelName.isBlank()) {
            return Optional.empty();
        }
        for (RecentFileSummary candidate : candidates) {
            if (matchesModelName(candidate.displayName(), modelName)) {
                return Optional.of(candidate.id());
            }
        }
        return Optional.empty();
    }

    private static boolean matchesModelName(final String displayName, final String modelName) {
        if (displayName.equals(modelName)) return true;
        return displayName.startsWith(modelName + ".");
    }

    private RecentFileSummary find(final RecentFileId id) {
        for (RecentFileSummary candidate : files) {
            if (candidate.id().equals(id)) return candidate;
        }
        return null;
    }

    /** Identifies Cubism animation projects ({@code .can3}), which do not use captured preview popups. */
    static boolean isAnimationProject(final RecentFileSummary summary) {
        if (summary == null) {
            return false;
        }
        if (summary.displayName().toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION)) {
            return true;
        }
        return summary.path()
                .map(path -> path.toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION))
                .orElse(false);
    }
}
