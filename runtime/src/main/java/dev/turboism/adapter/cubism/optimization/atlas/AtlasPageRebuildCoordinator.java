package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate;
import dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReusePatcher;
import dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasPageScheduler;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Coordinates safe 3-phase atlas rebuilds (both single-page and multi-page) across
 * {@code TextureManagerHandler} and {@code TAE_DataModel} confirm flows: owner-thread prewarm,
 * off-EDT CPU rasterization via {@link AtlasPageScheduler#parallel()}, and owner-thread
 * resource/progress commit.
 */
public final class AtlasPageRebuildCoordinator {

    private static final int PROGRESS_UNIT = 1;
    private static final String CLASS_TEXTURE_ATLAS = "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas";
    private static final String CLASS_TAE_DATA_MODEL =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE_DataModel";
    private static final String CLASS_PROGRESS = OptimizationAtlasHostNames.CLASS_PROGRESS;
    private static final String CLASS_FUNCTION1 = "kotlin.jvm.functions.Function1";
    private static final String CLASS_UNIT = "kotlin.Unit";

    private static final ThreadLocal<List<ConfirmEntry>> CONFIRM_QUEUE = new ThreadLocal<>();

    private static final ReflectCaches.PerClassCache<Optional<HostCommitHandles>> COMMIT_HANDLES =
            ReflectCaches.perClass(callerClass -> {
                return Optional.ofNullable(HostCommitHandles.resolve(callerClass));
            });

    private static final ReflectCaches.PerClassCache<Optional<ConfirmTaskHandles>> CONFIRM_HANDLES =
            ReflectCaches.perClass(taskClass -> {
                return Optional.ofNullable(ConfirmTaskHandles.resolve(taskClass));
            });

    private AtlasPageRebuildCoordinator() {}

    /**
     * Runs coordinated 3-phase rebuilds (both single-page and multi-page) for
     * {@code TextureManagerHandler} ({@code doc.model.texture.G}) using off-EDT CPU rasterization
     * and strictly owner-thread resource/cache commits.
     *
     * @param atlases ordered list of {@code CTextureAtlas} pages
     * @param progress host {@code com.live2d.util.a.a} progress reporter, possibly {@code null}
     * @return {@code true} if handled; {@code false} for host serial fallback
     */
    public static boolean runParallelTextureUpdates(final List<?> atlases, final Object progress) {
        if (atlases == null || atlases.isEmpty()) {
            return false;
        }
        final List<PageWork> works = buildTextureUpdateEntries(atlases);
        if (works.isEmpty()) {
            return false;
        }
        final Class<?> atlasClass = works.get(0).atlas.getClass();
        final HostCommitHandles h = COMMIT_HANDLES.get(atlasClass).orElse(null);
        if (h == null) {
            return false;
        }
        return executeThreePhaseRebuild(atlasClass, h, works, progress);
    }

    /**
     * Captures a queued confirm rebuild step from patched {@code atlasEditor.impl.c} when a batch
     * scope is active, or falls back directly to {@code progress.a(steps, fn)}.
     *
     * @param progress the progress
     * @param steps the steps
     * @param function1 the function1
     */
    public static void enqueueConfirmPage(final Object progress, final int steps, final Object function1) {
        final List<ConfirmEntry> queue = CONFIRM_QUEUE.get();
        if (queue != null && function1 != null) {
            queue.add(new ConfirmEntry(progress, steps, function1));
            return;
        }
        if (progress != null && function1 != null) {
            final HostCommitHandles h = COMMIT_HANDLES.get(progress.getClass()).orElse(null);
            if (h != null) {
                h.invokeProgressSubTask(progress, steps, function1);
            }
        }
    }

    /**
     * Wraps {@code atlasEditor.impl.c.a(progress)} so serial page/layer model updates complete first
     * and unlocked pages bake their CPU rasters in parallel before sequential owner-thread commits.
     *
     * @param callerClass the caller class
     * @param cInstance the c instance
     * @param progress the progress
     * @param origLoop the orig loop
     * @throws java.lang.Throwable if an error occurs
     */
    public static void runConfirmBatch(
            final Class<?> callerClass, final Object cInstance, final Object progress, final MethodHandle origLoop)
            throws Throwable {
        final List<ConfirmEntry> queue = new ArrayList<>();
        CONFIRM_QUEUE.set(queue);
        try {
            origLoop.invoke(cInstance, progress);
        } finally {
            CONFIRM_QUEUE.remove();
        }
        if (queue.isEmpty()) {
            return;
        }
        final HostCommitHandles h = COMMIT_HANDLES.get(callerClass).orElse(null);
        if (h == null) {
            runSerialConfirmQueue(h, queue);
            return;
        }

        final List<PageWork> works = new ArrayList<>(queue.size());
        for (final ConfirmEntry entry : queue) {
            final ConfirmTaskHandles th =
                    CONFIRM_HANDLES.get(entry.function1.getClass()).orElse(null);
            if (th == null) {
                runSerialConfirmQueue(h, queue);
                return;
            }
            final Object atlas = th.getAtlas(entry.function1);
            final Object taeModel = th.getTaeModel(entry.function1);
            if (atlas == null || taeModel == null) {
                runSerialConfirmQueue(h, queue);
                return;
            }
            final boolean edgeFill = th.getEdgeFill(taeModel);
            works.add(new PageWork(atlas, edgeFill, entry.progress, entry.steps, entry.function1));
        }

        final Class<?> atlasClass = works.get(0).atlas.getClass();
        if (!executeThreePhaseRebuild(atlasClass, h, works, progress)) {
            runSerialConfirmQueue(h, queue);
        }
    }

    private static List<PageWork> buildTextureUpdateEntries(final List<?> atlases) {
        final List<PageWork> works = new ArrayList<>(atlases.size());
        for (final Object atlas : atlases) {
            if (atlas != null) {
                works.add(new PageWork(atlas, true, null, PROGRESS_UNIT, null));
            }
        }
        return works;
    }

    private static boolean executeThreePhaseRebuild(
            final Class<?> atlasClass,
            final HostCommitHandles h,
            final List<PageWork> pages,
            final Object outerProgress) {
        if (pages.isEmpty()) {
            return false;
        }
        if (h.isCanceled(outerProgress)) {
            return true;
        }

        final boolean singlePage = pages.size() == 1;
        final boolean cacheReuseActive = AtlasCacheReusePatcher.isPatched();
        final AtlasCacheReuseDelegate.BatchDigestCache digestCache =
                cacheReuseActive ? AtlasCacheReuseDelegate.newBatchDigestCache() : null;
        final AtlasCacheReuseDelegate.BatchDigestCache postEdgeFillDigestCache =
                cacheReuseActive ? AtlasCacheReuseDelegate.newBatchDigestCache() : null;
        final Set<BufferedImage> batchEdgeFillModified = cacheReuseActive
                ? Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()))
                : null;
        final AtomicReferenceArray<AtlasCacheReuseDelegate.PreparedPageReuse> preparedReuses =
                new AtomicReferenceArray<>(pages.size());
        final AtomicReferenceArray<Object> bakedBuffers = new AtomicReferenceArray<>(pages.size());
        final AtomicBoolean batchClosed = new AtomicBoolean(false);
        final AtlasTilePageCompositor.PrewarmCache prewarmCache = AtlasTilePageCompositor.newPrewarmCache();
        final AtlasPageScheduler.BatchSession batch = AtlasPageScheduler.forPolicy(
                        AtlasPageScheduler.Policy.PARALLEL_UNIFORM)
                .openBatch();
        try {
            // Pipeline owner-thread prewarm with background workers: each page submits immediately
            // after its host inputs are prewarmed, without waiting for remaining pages.
            for (int i = 0; i < pages.size(); i++) {
                if (h.isCanceled(outerProgress)) {
                    batch.cancelAll();
                    return true;
                }
                final int idx = i;
                final PageWork page = pages.get(idx);
                final Object prewarmed =
                        AtlasTilePageCompositor.prewarmAtlasInputs(atlasClass, page.atlas, page.edgeFill, prewarmCache);
                if (h.isCanceled(outerProgress)) {
                    batch.cancelAll();
                    return true;
                }
                batch.submit(() -> {
                    if (batchClosed.get() || h.isCanceled(outerProgress)) {
                        return;
                    }
                    AtlasCacheReuseDelegate.PreparedPageReuse decision = null;
                    if (cacheReuseActive) {
                        decision = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                                atlasClass, page.atlas, page.edgeFill, digestCache);
                        preparedReuses.set(idx, decision);
                        if (batchClosed.get() || h.isCanceled(outerProgress)) {
                            final AtlasCacheReuseDelegate.PreparedPageReuse stale = preparedReuses.getAndSet(idx, null);
                            if (stale != null) {
                                final Object unusedCopy = stale.takeSuppliedWritable();
                                if (unusedCopy != null) {
                                    AtlasTilePageCompositor.flushWritableImage(atlasClass, unusedCopy);
                                }
                            }
                            return;
                        }
                        if (decision != null && decision.isReuse()) {
                            return;
                        }
                    }
                    if (!singlePage) {
                        AtlasTilePageCompositor.enterMultiPageWorker();
                    }
                    try {
                        final Object baked = prewarmed != null
                                ? AtlasTilePageCompositor.bakePrewarmedWritableImage(
                                        atlasClass, prewarmed, singlePage, batchEdgeFillModified)
                                : AtlasTilePageCompositor.bakeAtlasWritableImage(
                                        atlasClass, page.atlas, page.edgeFill, null, singlePage, batchEdgeFillModified);
                        bakedBuffers.set(idx, baked);
                        if (baked != null && (batchClosed.get() || h.isCanceled(outerProgress))) {
                            final Object stale = bakedBuffers.getAndSet(idx, null);
                            if (stale != null) {
                                AtlasTilePageCompositor.flushWritableImage(atlasClass, stale);
                            }
                        }
                    } finally {
                        if (!singlePage) {
                            AtlasTilePageCompositor.exitMultiPageWorker();
                        }
                    }
                });
            }
            batch.awaitAll();

            // Commit runs on the owner thread because host resources and Swing progress mutate only there.
            for (int i = 0; i < pages.size(); i++) {
                if (h.isCanceled(outerProgress)) {
                    break;
                }
                final PageWork page = pages.get(i);
                final Object targetProgress = page.progress != null ? page.progress : outerProgress;
                final AtlasCacheReuseDelegate.PreparedPageReuse prep = preparedReuses.getAndSet(i, null);
                final boolean reused = prep != null && prep.isReuse();
                final Object baked = bakedBuffers.getAndSet(i, null);
                if (prep != null) {
                    if (baked != null && !reused && batchEdgeFillModified != null) {
                        prep.recordEdgeFillMutations(batchEdgeFillModified);
                    }
                    AtlasCacheReuseDelegate.beginPreparedCommit(prep, postEdgeFillDigestCache);
                }
                try {
                    if (baked != null && !reused) {
                        AtlasTilePageCompositor.putPrebakedImage(page.atlas, baked);
                    }
                    try {
                        if (page.confirmLambda != null && targetProgress != null) {
                            h.invokeProgressSubTask(targetProgress, page.steps, page.confirmLambda);
                        } else {
                            commitTexturePageWithProgress(h, page.atlas, page.edgeFill, targetProgress);
                        }
                    } finally {
                        if (baked != null) {
                            AtlasTilePageCompositor.consumePrebakedImage(page.atlas);
                        }
                    }
                } finally {
                    if (prep != null) {
                        AtlasCacheReuseDelegate.endPreparedCommit();
                    }
                }
            }
            return true;
        } finally {
            batchClosed.set(true);
            batch.cancelAll();
            for (int i = 0; i < pages.size(); i++) {
                final Object leftover = bakedBuffers.getAndSet(i, null);
                if (leftover != null) {
                    AtlasTilePageCompositor.flushWritableImage(atlasClass, leftover);
                }
                final AtlasCacheReuseDelegate.PreparedPageReuse leftoverReuse = preparedReuses.getAndSet(i, null);
                if (leftoverReuse != null) {
                    final Object unusedCopy = leftoverReuse.takeSuppliedWritable();
                    if (unusedCopy != null) {
                        AtlasTilePageCompositor.flushWritableImage(atlasClass, unusedCopy);
                    }
                }
            }
            AtlasTilePageCompositor.clearPrebakedImages(atlasClass);
        }
    }

    private static void commitTexturePageWithProgress(
            final HostCommitHandles h, final Object atlas, final boolean edgeFill, final Object progress) {
        if (progress == null) {
            h.updateTexture(atlas, true, edgeFill, null);
            return;
        }
        final Object fn = h.createUpdateSubTask(atlas, edgeFill, progress);
        if (fn != null) {
            h.invokeProgressSubTask(progress, PROGRESS_UNIT, fn);
        } else {
            h.updateTexture(atlas, true, edgeFill, progress);
        }
    }

    private static void runSerialConfirmQueue(final HostCommitHandles h, final List<ConfirmEntry> queue) {
        if (h == null) {
            return;
        }
        for (final ConfirmEntry entry : queue) {
            h.invokeProgressSubTask(entry.progress, entry.steps, entry.function1);
        }
    }

    private record ConfirmEntry(Object progress, int steps, Object function1) {}

    private record PageWork(Object atlas, boolean edgeFill, Object progress, int steps, Object confirmLambda) {}

    private static final class ConfirmTaskHandles {
        private final Field atlasField;
        private final Field taeModelField;
        private final MethodHandle getEdgeFill;

        private ConfirmTaskHandles(final Field atlasField, final Field taeModelField, final MethodHandle getEdgeFill) {
            this.atlasField = atlasField;
            this.taeModelField = taeModelField;
            this.getEdgeFill = getEdgeFill;
        }

        static ConfirmTaskHandles resolve(final Class<?> taskClass) {
            try {
                final ClassLoader loader = taskClass.getClassLoader();
                final Class<?> atlasClass = HostClassCache.load(loader, CLASS_TEXTURE_ATLAS, false);
                final Class<?> taeClass = HostClassCache.load(loader, CLASS_TAE_DATA_MODEL, false);
                Field foundAtlas = null;
                Field foundModel = null;
                for (final Field field : HostHandleBinder.declaredFields(taskClass)) {
                    if (atlasClass.equals(field.getType())) {
                        HostHandleBinder.open(field);
                        foundAtlas = field;
                    } else if (taeClass.equals(field.getType())) {
                        HostHandleBinder.open(field);
                        foundModel = field;
                    }
                }
                if (foundAtlas == null || foundModel == null) {
                    return null;
                }
                final Method gMethod = HostHandleBinder.publicMethod(taeClass, OptimizationAtlasHostNames.G_METHOD);
                return new ConfirmTaskHandles(
                        foundAtlas, foundModel, MethodHandles.lookup().unreflect(gMethod));
            } catch (final ReflectiveOperationException | LinkageError failure) {
                return null;
            }
        }

        Object getAtlas(final Object task) {
            try {
                return atlasField.get(task);
            } catch (final IllegalAccessException failure) {
                return null;
            }
        }

        Object getTaeModel(final Object task) {
            try {
                return taeModelField.get(task);
            } catch (final IllegalAccessException failure) {
                return null;
            }
        }

        boolean getEdgeFill(final Object taeModel) {
            try {
                return (boolean) getEdgeFill.invoke(taeModel);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return true;
            }
        }
    }

    private static final class HostCommitHandles {
        private final ClassLoader loader;
        private final MethodHandle updateTexture;
        private final MethodHandle isCanceled;
        private final MethodHandle subTaskProgress;
        private final Class<?> function1Class;
        private final Object unitInstance;

        private HostCommitHandles(
                final ClassLoader loader,
                final MethodHandle updateTexture,
                final MethodHandle isCanceled,
                final MethodHandle subTaskProgress,
                final Class<?> function1Class,
                final Object unitInstance) {
            this.loader = loader;
            this.updateTexture = updateTexture;
            this.isCanceled = isCanceled;
            this.subTaskProgress = subTaskProgress;
            this.function1Class = function1Class;
            this.unitInstance = unitInstance;
        }

        static HostCommitHandles resolve(final Class<?> callerClass) {
            try {
                final ClassLoader loader = callerClass.getClassLoader();
                final MethodHandles.Lookup lookup = MethodHandles.lookup();
                final Class<?> atlasClass = HostClassCache.load(loader, CLASS_TEXTURE_ATLAS, false);
                final Class<?> progressClass = HostClassCache.load(loader, CLASS_PROGRESS, false);
                final Class<?> function1Class = HostClassCache.load(loader, CLASS_FUNCTION1, false);
                final Class<?> unitClass = HostClassCache.load(loader, CLASS_UNIT, false);
                final Object unitInstance =
                        HostHandleBinder.publicField(unitClass, "INSTANCE").get(null);

                final Method updateTexM = HostHandleBinder.publicMethod(
                        atlasClass, "updateTexture", boolean.class, boolean.class, progressClass);
                final Method cancelM =
                        HostHandleBinder.publicMethod(progressClass, OptimizationAtlasHostNames.CANCEL_M);
                final Method subTaskM = HostHandleBinder.publicMethod(
                        progressClass, OptimizationAtlasHostNames.SUB_TASK_M, int.class, function1Class);

                return new HostCommitHandles(
                        loader,
                        lookup.unreflect(updateTexM),
                        lookup.unreflect(cancelM),
                        lookup.unreflect(subTaskM),
                        function1Class,
                        unitInstance);
            } catch (final ReflectiveOperationException | LinkageError failure) {
                return null;
            }
        }

        boolean isCanceled(final Object progress) {
            if (progress == null) {
                return false;
            }
            try {
                return (boolean) isCanceled.invoke(progress);
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return false;
            }
        }

        void invokeProgressSubTask(final Object progress, final int steps, final Object function1) {
            try {
                subTaskProgress.invoke(progress, steps, function1);
            } catch (final RuntimeException | Error e) {
                throw e;
            } catch (final Throwable t) {
                FatalErrors.rethrowIfFatal(t);
                throw new IllegalStateException("Failed progress subtask", t);
            }
        }

        Object createUpdateSubTask(final Object atlas, final boolean edgeFill, final Object progress) {
            return Proxy.newProxyInstance(loader, new Class<?>[] {function1Class}, (proxy, method, args) -> {
                updateTexture(atlas, true, edgeFill, progress);
                return unitInstance;
            });
        }

        void updateTexture(final Object atlas, final boolean rebuild, final boolean edgeFill, final Object progress) {
            try {
                updateTexture.invoke(atlas, rebuild, edgeFill, progress);
            } catch (final RuntimeException | Error e) {
                throw e;
            } catch (final Throwable t) {
                FatalErrors.rethrowIfFatal(t);
                throw new IllegalStateException("Atlas texture update failed", t);
            }
        }
    }
}
