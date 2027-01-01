package dev.turboism.adapter.cubism.optimization.clipmask;

import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.Set;

/**
 * Package-private collaborator managing cross-frame renderer-to-{@code GClipping} resolution and
 * reusable per-renderer mask-snapshot buffers for {@link ClipMaskDeduplicationBridge}.
 */
final class ClipMaskRendererResolver {

    private static final int MAX_FRAME_RENDERERS = 4096;
    private static final Object[] EMPTY_MASKS = new Object[0];

    private final Class<?> clippingType;
    private final MethodHandle getValidMasks;
    private final MethodHandle isRemove;
    private final MethodHandle getEntity;
    private final MethodHandle getComponents;
    private final MethodHandle getComponentList;

    private final DualWeakIdentityMap<ResolvedClip> resolvedRenderers =
            new DualWeakIdentityMap<>(ResolvedClip.class, 64, 8192, ResolvedClip::onEvict);
    private final ArrayList<ResolvedClip> touchedClips = new ArrayList<>(64);
    private final Set<Object> noClipThisFrame = Collections.newSetFromMap(new IdentityHashMap<>(64));
    private long frameGeneration = 1L;

    /**
     * One renderer's cross-frame structural clip state and reusable mask-snapshot buffer.
     *
     * <p>The {@code GClipping} component is held weakly so host reverse references cannot keep an
     * {@code AGRenderer} alive. {@link #lastValidatedFrame} ensures {@code isRemove} is checked
     * once per frame; {@link #masks} retains its allocated capacity across frames while its active
     * slots are nulled at every frame boundary so no strong {@code GEntity} reference survives.</p>
     */
    static final class ResolvedClip {
        DualWeakIdentityMap.SecondaryRef clippingRef;
        boolean remove;
        long lastValidatedFrame;
        boolean touchedThisFrame;
        Object[] masks;
        int maskCount;
        long digest;

        ResolvedClip(final boolean remove, final long frameGeneration) {
            this.remove = remove;
            this.lastValidatedFrame = frameGeneration;
            this.masks = EMPTY_MASKS;
            this.maskCount = 0;
            this.digest = 0L;
        }

        Object clipping() {
            final DualWeakIdentityMap.SecondaryRef ref = clippingRef;
            return ref == null ? null : ref.get();
        }

        void onEvict() {
            clearMasks();
            clippingRef = null;
        }

        void clearMasks() {
            if (maskCount > 0) {
                Arrays.fill(masks, 0, maskCount, null);
                maskCount = 0;
            }
            digest = 0L;
            touchedThisFrame = false;
        }
    }

    ClipMaskRendererResolver(
            final Class<?> clippingType,
            final MethodHandle getValidMasks,
            final MethodHandle isRemove,
            final MethodHandle getEntity,
            final MethodHandle getComponents,
            final MethodHandle getComponentList) {
        this.clippingType = clippingType;
        this.getValidMasks = getValidMasks;
        this.isRemove = isRemove;
        this.getEntity = getEntity;
        this.getComponents = getComponents;
        this.getComponentList = getComponentList;
    }

    static MethodHandle resolveComponentListHandle(final HostTableHandleBinder binder, final Class<?> componentsType) {
        if (componentsType == null) {
            return null;
        }
        try {
            return binder.optionalVirtual(
                    componentsType, "componentsGetList", MethodType.methodType(Object.class, Object.class));
        } catch (ReflectiveOperationException ignored) {
            // Test stubs may implement Iterable directly on the components container.
            return null;
        }
    }

    int cachedRendererCount() {
        return resolvedRenderers.size();
    }

    void onFrameBoundary() {
        for (int index = 0, count = touchedClips.size(); index < count; index++) {
            touchedClips.get(index).clearMasks();
        }
        touchedClips.clear();
        noClipThisFrame.clear();
        resolvedRenderers.expungeAll();
        frameGeneration++;
    }

    void clear() {
        resolvedRenderers.clear();
    }

    /**
     * Resolves the renderer's clipping component via the cross-frame weak cache and refreshes its
     * mask digest.
     *
     * <p>Each cached entry validates {@code clippingRef.get() != null} and {@code !isRemove} once
     * per frame generation; if the clipping was collected or marked removed, this falls back to
     * {@link #findClipping(Object)} immediately to pick up a replaced component. Renderers without
     * a clipping component are memoized only for the current frame so newly added clipping
     * components take effect on the next frame. The mask list is re-read on every consult and
     * compared against the reused snapshot array without iterators.</p>
     */
    ResolvedClip resolve(final Object renderer) throws Throwable {
        final long generation = frameGeneration;
        ResolvedClip resolved = resolvedRenderers.get(renderer);
        Object clipping;
        if (resolved == null) {
            if (noClipThisFrame.contains(renderer)) return null;
            clipping = findClipping(renderer);
            if (clipping == null) {
                recordNoClip(renderer);
                return null;
            }
            final boolean removed = (boolean) isRemove.invokeExact(clipping);
            if (resolvedRenderers.size() >= MAX_FRAME_RENDERERS) {
                resolvedRenderers.expungeAll();
                if (resolvedRenderers.size() >= MAX_FRAME_RENDERERS) {
                    resolvedRenderers.clear();
                }
            }
            resolved = new ResolvedClip(removed, generation);
            resolved.clippingRef = resolvedRenderers.put(renderer, clipping, resolved);
            if (removed) return null;
        } else if (resolved.lastValidatedFrame != generation) {
            clipping = resolved.clipping();
            if (clipping == null || (boolean) isRemove.invokeExact(clipping)) {
                final Object freshClipping = findClipping(renderer);
                if (freshClipping == null) {
                    resolvedRenderers.remove(renderer);
                    recordNoClip(renderer);
                    return null;
                }
                final boolean freshRemoved =
                        (freshClipping == clipping) || (boolean) isRemove.invokeExact(freshClipping);
                updateResolvedClipping(renderer, resolved, freshClipping, freshRemoved, generation);
                if (freshRemoved) {
                    resolved.clearMasks();
                    return null;
                }
                clipping = freshClipping;
            } else {
                resolved.remove = false;
                resolved.lastValidatedFrame = generation;
            }
        } else {
            if (resolved.remove) return null;
            clipping = resolved.clipping();
            if (clipping == null) {
                final Object freshClipping = findClipping(renderer);
                if (freshClipping == null) {
                    resolvedRenderers.remove(renderer);
                    recordNoClip(renderer);
                    return null;
                }
                final boolean freshRemoved = (boolean) isRemove.invokeExact(freshClipping);
                updateResolvedClipping(renderer, resolved, freshClipping, freshRemoved, generation);
                if (freshRemoved) {
                    resolved.clearMasks();
                    return null;
                }
                clipping = freshClipping;
            }
        }

        final Object masksValue = getValidMasks.invokeExact(clipping);
        final List<?> masks = masksValue instanceof List<?> list ? list : List.of();
        if (!masksMatch(masks, resolved.masks, resolved.maskCount)) {
            snapshotMasks(masks, resolved);
            if (resolved.maskCount > 0 && !resolved.touchedThisFrame) {
                resolved.touchedThisFrame = true;
                touchedClips.add(resolved);
            }
            resolved.digest = ClipMaskDeduplicationBridge.digestOf(masks);
        }
        return resolved;
    }

    private void updateResolvedClipping(
            final Object renderer,
            final ResolvedClip resolved,
            final Object clipping,
            final boolean remove,
            final long generation) {
        if (resolved.clipping() == clipping) {
            resolved.remove = remove;
            resolved.lastValidatedFrame = generation;
            return;
        }
        DualWeakIdentityMap.SecondaryRef ref = resolvedRenderers.updateSecondary(renderer, resolved, clipping);
        if (ref == null) {
            ref = resolvedRenderers.put(renderer, clipping, resolved);
        }
        resolved.clippingRef = ref;
        resolved.remove = remove;
        resolved.lastValidatedFrame = generation;
    }

    private void recordNoClip(final Object renderer) {
        if (noClipThisFrame.size() >= MAX_FRAME_RENDERERS) {
            noClipThisFrame.clear();
        }
        noClipThisFrame.add(renderer);
    }

    private Object findClipping(final Object renderer) throws Throwable {
        final Object entity = getEntity.invokeExact(renderer);
        if (entity == null) return null;
        final Object components = getComponents.invokeExact(entity);
        if (components == null) return null;
        final Object container = getComponentList != null ? getComponentList.invokeExact(components) : components;
        if (container instanceof List<?> list && container instanceof RandomAccess) {
            for (int index = 0, size = list.size(); index < size; index++) {
                final Object component = list.get(index);
                if (clippingType.isInstance(component)) return component;
            }
            return null;
        }
        if (container instanceof Iterable<?> iterable) {
            for (final Object component : iterable) {
                if (clippingType.isInstance(component)) return component;
            }
        }
        return null;
    }

    private static boolean masksMatch(final List<?> masks, final Object[] snapshot, final int count) {
        if (masks.size() != count) return false;
        if (masks instanceof RandomAccess) {
            for (int index = 0; index < count; index++) {
                final Object item = masks.get(index);
                final Object cached = snapshot[index];
                if (item != cached && !Objects.equals(item, cached)) return false;
            }
            return true;
        }
        int index = 0;
        for (final Object item : masks) {
            final Object cached = snapshot[index++];
            if (item != cached && !Objects.equals(item, cached)) return false;
        }
        return true;
    }

    private static void snapshotMasks(final List<?> masks, final ResolvedClip resolved) {
        final int count = masks.size();
        if (count == 0) {
            if (resolved.maskCount > 0) {
                Arrays.fill(resolved.masks, 0, resolved.maskCount, null);
                resolved.maskCount = 0;
            }
            return;
        }
        if (resolved.masks.length < count) {
            resolved.masks = new Object[count];
        } else if (resolved.maskCount > count) {
            Arrays.fill(resolved.masks, count, resolved.maskCount, null);
        }
        if (masks instanceof RandomAccess) {
            for (int index = 0; index < count; index++) {
                resolved.masks[index] = masks.get(index);
            }
        } else {
            int index = 0;
            for (final Object item : masks) {
                resolved.masks[index++] = item;
            }
        }
        resolved.maskCount = count;
    }
}
