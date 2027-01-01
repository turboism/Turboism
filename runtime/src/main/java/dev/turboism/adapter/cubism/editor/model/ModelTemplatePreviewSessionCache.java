package dev.turboism.adapter.cubism.editor.model;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Package-private bounded LRU cache of prepared template preview sessions with lifecycle-driven
 * invalidation for {@link NativeModelTemplateBridge}.
 */
final class ModelTemplatePreviewSessionCache implements AutoCloseable {

    private static final int MAX_PREVIEW_CACHE_ENTRIES = 4;

    private final Object previewCacheLock = new Object();
    private final AtomicLong previewCacheEpoch = new AtomicLong();
    private final Map<PreviewSessionCacheKey, CachedPreviewSession> previewSessionCache =
            new LinkedHashMap<>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        final Map.Entry<PreviewSessionCacheKey, CachedPreviewSession> eldest) {
                    return size() > MAX_PREVIEW_CACHE_ENTRIES;
                }
            };

    private final Object invalidationLock = new Object();
    private RuntimeEventBroker boundBroker;
    private RuntimeEventBroker.Owner invalidationOwner;
    private final List<Registration> invalidationRegistrations = new ArrayList<>();
    private final AtomicReference<Runnable> invalidationObserverForTest = new AtomicReference<>();

    void bindInvalidationEventBroker(final RuntimeEventBroker broker, final Object ownerTarget) {
        synchronized (invalidationLock) {
            if (this.boundBroker == broker && (broker == null || !invalidationRegistrations.isEmpty())) {
                return;
            }
            detachInvalidationLocked();
            invalidate();
            if (broker == null) {
                return;
            }
            this.boundBroker = broker;
            final RuntimeEventBroker.Owner owner =
                    broker.admit("runtime.native-model-template-bridge." + System.identityHashCode(ownerTarget));
            owner.activate();
            this.invalidationOwner = owner;
            invalidationRegistrations.add(broker.subscribeInternal(
                    owner.key(),
                    ProjectDocumentLifecycleEvent.After.class,
                    EventPriority.HIGHEST,
                    event -> invalidate()));
            invalidationRegistrations.add(broker.subscribeInternal(
                    owner.key(), ModelObjectLifecycleEvent.After.class, EventPriority.HIGHEST, event -> invalidate()));
            invalidationRegistrations.add(broker.subscribeInternal(
                    owner.key(), HistoryLifecycleEvent.After.class, EventPriority.HIGHEST, event -> invalidate()));
            invalidationRegistrations.add(broker.subscribeInternal(
                    owner.key(),
                    ModelTemplateLifecycleEvent.After.class,
                    EventPriority.HIGHEST,
                    event -> invalidate()));
        }
    }

    void invalidate() {
        previewCacheEpoch.incrementAndGet();
        synchronized (previewCacheLock) {
            previewSessionCache.clear();
        }
        final Runnable observer = invalidationObserverForTest.get();
        if (observer != null) {
            observer.run();
        }
    }

    long currentEpoch() {
        return previewCacheEpoch.get();
    }

    void setInvalidationObserverForTest(final Runnable observer) {
        invalidationObserverForTest.set(observer);
    }

    int sizeForTest() {
        synchronized (previewCacheLock) {
            return previewSessionCache.size();
        }
    }

    @Override
    public void close() {
        invalidate();
        synchronized (invalidationLock) {
            detachInvalidationLocked();
        }
    }

    PreviewSessionCacheKey buildKey(
            final String canonicalId,
            final File modelFile,
            final Object document,
            final Object source,
            final List<String> requestedTargetArtMeshIds) {
        final FileStamp stamp = FileStamp.of(modelFile);
        final List<String> normalizedTargets =
                requestedTargetArtMeshIds == null ? List.of() : List.copyOf(requestedTargetArtMeshIds);
        return new PreviewSessionCacheKey(
                canonicalId,
                stamp.normalizedPath(),
                stamp.lastModifiedMillis(),
                stamp.fileSizeBytes(),
                System.identityHashCode(document),
                System.identityHashCode(source),
                normalizedTargets);
    }

    boolean hasCandidate(
            final String canonicalId, final FileStamp stamp, final List<String> requestedTargetArtMeshIds) {
        final List<String> normalizedTargets =
                requestedTargetArtMeshIds == null ? List.of() : List.copyOf(requestedTargetArtMeshIds);
        final long currentEpoch = previewCacheEpoch.get();
        synchronized (previewCacheLock) {
            for (Map.Entry<PreviewSessionCacheKey, CachedPreviewSession> entry : previewSessionCache.entrySet()) {
                final PreviewSessionCacheKey key = entry.getKey();
                final CachedPreviewSession value = entry.getValue();
                if (value.epoch() == currentEpoch
                        && key.canonicalTemplateId().equals(canonicalId)
                        && key.normalizedModelPath().equals(stamp.normalizedPath())
                        && key.lastModifiedMillis() == stamp.lastModifiedMillis()
                        && key.fileSizeBytes() == stamp.fileSizeBytes()
                        && key.requestedTargetArtMeshIds().equals(normalizedTargets)) {
                    return true;
                }
            }
            return false;
        }
    }

    CachedPreviewSession lookup(
            final PreviewSessionCacheKey key,
            final Object document,
            final Object source,
            final List<String> currentAllTargetMeshIds,
            final boolean consumeOnHit) {
        final long currentEpoch = previewCacheEpoch.get();
        synchronized (previewCacheLock) {
            final CachedPreviewSession cached =
                    consumeOnHit ? previewSessionCache.remove(key) : previewSessionCache.get(key);
            if (cached == null) {
                return null;
            }
            if (cached.epoch() != currentEpoch
                    || cached.documentRef().get() != document
                    || cached.sourceRef().get() != source
                    || !cached.allTargetMeshIds().equals(currentAllTargetMeshIds)) {
                if (!consumeOnHit) {
                    previewSessionCache.remove(key);
                }
                return null;
            }
            return cached;
        }
    }

    void store(
            final PreviewSessionCacheKey key,
            final long epochAtOpen,
            final Object document,
            final Object source,
            final List<String> allTargetMeshIds,
            final NativeModelTemplateBridge.TemplateSessionHandle session,
            final ModelTemplateService.TemplatePreview preview) {
        if (previewCacheEpoch.get() != epochAtOpen) {
            return;
        }
        synchronized (previewCacheLock) {
            if (previewCacheEpoch.get() != epochAtOpen) {
                return;
            }
            previewSessionCache.put(
                    key,
                    new CachedPreviewSession(
                            epochAtOpen,
                            new WeakReference<>(document),
                            new WeakReference<>(source),
                            List.copyOf(allTargetMeshIds),
                            session,
                            preview));
        }
    }

    private void detachInvalidationLocked() {
        this.boundBroker = null;
        for (final Registration reg : invalidationRegistrations) {
            try {
                reg.close();
            } catch (final RuntimeException ignored) {
                // Best-effort registration cleanup.
            }
        }
        invalidationRegistrations.clear();
        if (invalidationOwner != null) {
            try {
                invalidationOwner.beginClosing();
                invalidationOwner.close();
            } catch (final RuntimeException ignored) {
                // Best-effort owner cleanup.
            } finally {
                invalidationOwner = null;
            }
        }
    }

    record FileStamp(Path normalizedPath, long lastModifiedMillis, long fileSizeBytes) {
        static FileStamp of(final File file) {
            final Path path = file.toPath().toAbsolutePath().normalize();
            long mtime = file.lastModified();
            long size = file.length();
            try {
                mtime = Files.getLastModifiedTime(path).toMillis();
                size = Files.size(path);
            } catch (IOException ignored) {
                // Fall back to File metadata if NIO attribute lookup fails.
            }
            return new FileStamp(path, mtime, size);
        }
    }

    record PreviewSessionCacheKey(
            String canonicalTemplateId,
            Path normalizedModelPath,
            long lastModifiedMillis,
            long fileSizeBytes,
            int documentIdentityHash,
            int sourceIdentityHash,
            List<String> requestedTargetArtMeshIds) {}

    record CachedPreviewSession(
            long epoch,
            WeakReference<Object> documentRef,
            WeakReference<Object> sourceRef,
            List<String> allTargetMeshIds,
            NativeModelTemplateBridge.TemplateSessionHandle session,
            ModelTemplateService.TemplatePreview preview) {}
}
