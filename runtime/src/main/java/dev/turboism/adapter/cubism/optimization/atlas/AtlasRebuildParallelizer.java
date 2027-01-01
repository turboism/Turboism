package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * Parallelizes multi-page {@code CTextureAtlas.updateTexture} rebuilds with safe source warm-up.
 */
public final class AtlasRebuildParallelizer {

    private static final int MIN_PARALLEL_PAGES = 2;
    private static final String TABLE = "atlas-optimization";
    private static final MethodType UNARY_OBJECT = MethodType.methodType(Object.class, Object.class);
    private static final MethodType UNARY_BOOLEAN = MethodType.methodType(boolean.class, Object.class);

    private static volatile Handles handles;
    private static volatile TextureManagerHandles managerHandles;

    private AtlasRebuildParallelizer() {}

    /**
     * Rebuilds dirty atlas pages on {@code textureManager} concurrently before serial ArtMesh
     * switching calls {@code CTextureAtlas.getCachedImage()} one page at a time.
     *
     * @param textureManager host {@code CTextureManager} switching to atlas input mode
     */
    public static void prewarmDirtyAtlases(final Object textureManager) {
        if (textureManager == null) {
            return;
        }
        try {
            final TextureManagerHandles mh = resolveManagerHandles(textureManager.getClass());
            final Object atlasesObj = mh.getTextureAtlases.invokeExact(textureManager);
            if (!(atlasesObj instanceof List<?> allAtlases) || allAtlases.size() < MIN_PARALLEL_PAGES) {
                return;
            }
            final List<Object> dirtyAtlases = new ArrayList<>(allAtlases.size());
            final Handles h = resolveHandles(allAtlases.get(0).getClass());
            for (final Object atlas : allAtlases) {
                if (atlas == null) {
                    continue;
                }
                final Object cached = h.cachedAtlasImage.invokeExact(atlas);
                final boolean locked = (boolean) h.lockCachedAtlasImage.invokeExact(atlas);
                final boolean dirty = (boolean) h.isDirty.invokeExact(atlas);
                if (cached == null || (!locked && dirty)) {
                    dirtyAtlases.add(atlas);
                }
            }
            if (dirtyAtlases.size() >= MIN_PARALLEL_PAGES) {
                runParallelUpdate(dirtyAtlases, null);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Rebuilds all atlas pages in {@code atlases}, running bounded parallel CPU rasterization with
     * strictly owner-thread resource, cache, and progress commits.
     *
     * @param atlases list of {@code CTextureAtlas} pages queued for update
     * @param progress host progress reporter instance
     * @return {@code true} if handled here, {@code false} to fall back to the stock loop
     */
    public static boolean runParallelUpdate(final List<?> atlases, final Object progress) {
        if (atlases == null || atlases.size() < MIN_PARALLEL_PAGES) {
            return false;
        }
        try {
            return AtlasPageRebuildCoordinator.runParallelTextureUpdates(atlases, progress);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static Handles resolveHandles(final Class<?> atlasClass) throws HostHandles.HostMemberRefused {
        Handles cached = handles;
        if (cached != null && cached.atlasClass == atlasClass) {
            return cached;
        }
        synchronized (AtlasRebuildParallelizer.class) {
            cached = handles;
            if (cached != null && cached.atlasClass == atlasClass) {
                return cached;
            }
            cached = new Handles(atlasClass);
            handles = cached;
            return cached;
        }
    }

    private static TextureManagerHandles resolveManagerHandles(final Class<?> managerClass)
            throws HostHandles.HostMemberRefused {
        TextureManagerHandles cached = managerHandles;
        if (cached != null && cached.managerClass == managerClass) {
            return cached;
        }
        synchronized (AtlasRebuildParallelizer.class) {
            cached = managerHandles;
            if (cached != null && cached.managerClass == managerClass) {
                return cached;
            }
            cached = new TextureManagerHandles(managerClass);
            managerHandles = cached;
            return cached;
        }
    }

    private static final class TextureManagerHandles {
        private final Class<?> managerClass;
        private final MethodHandle getTextureAtlases;

        TextureManagerHandles(final Class<?> managerClass) throws HostHandles.HostMemberRefused {
            this.managerClass = managerClass;
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader(TABLE, managerClass.getClassLoader());
            this.getTextureAtlases = binder.virtual(managerClass, "textureManager.getTextureAtlases", UNARY_OBJECT);
        }
    }

    private static final class Handles {
        private final Class<?> atlasClass;
        private final MethodHandle cachedAtlasImage;
        private final MethodHandle lockCachedAtlasImage;
        private final MethodHandle isDirty;

        Handles(final Class<?> atlasClass) throws HostHandles.HostMemberRefused {
            this.atlasClass = atlasClass;
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, atlasClass.getClassLoader());
            this.cachedAtlasImage = binder.getter(atlasClass, "textureAtlas.cachedAtlasImage", UNARY_OBJECT);
            this.lockCachedAtlasImage = binder.getter(atlasClass, "textureAtlas.lockCachedAtlasImage", UNARY_BOOLEAN);
            this.isDirty = binder.getter(atlasClass, "textureAtlas.isDirtyCachedAtlasImage", UNARY_BOOLEAN);
        }
    }
}
