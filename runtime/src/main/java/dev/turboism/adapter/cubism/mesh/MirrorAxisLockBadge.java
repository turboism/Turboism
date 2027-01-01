package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import java.util.function.Function;

/** Keeps a mirror axis widget available in both lock states. */
public final class MirrorAxisLockBadge {
    /** Sort order. */
    public static final int SORT_ORDER = 96;

    private static final String COMPONENT_ROOT = hostSymbol("gSceneGraph.getObjectsOnComponent");
    private static final MethodType COMPONENT_ROOT_TYPE = MethodType.methodType(Object.class, Object.class);
    private static final ReflectCaches.PerClassCache<Optional<ComponentLayer>> COMPONENT_LAYERS =
            ReflectCaches.perClass(graphType -> {
                ClassLoader loader = graphType.getClassLoader();
                MirrorAxisImage.Host images = MirrorAxisImage.Host.tryResolve(loader);
                if (images == null) return Optional.empty();
                try {
                    var method = HostHandleBinder.open(HostHandleBinder.publicMethod(graphType, COMPONENT_ROOT));
                    var root = MethodHandles.lookup().unreflect(method).asType(COMPONENT_ROOT_TYPE);
                    return Optional.of(new ComponentLayer(root, MirrorAxisImage.sortingLayer(loader), images));
                } catch (ReflectiveOperationException unavailable) {
                    return Optional.empty();
                }
            });

    private final String lockedEntityName;
    private final String unlockedEntityName;
    private final Function<Boolean, BufferedImage> icon;
    private final int order;
    private Object parent;
    private MirrorAxisImage lockedImage;
    private MirrorAxisImage unlockedImage;

    /**
     * Creates a new {@code MirrorAxisLockBadge} instance.
     *
     * @param lockedEntityName the locked entity name
     * @param unlockedEntityName the unlocked entity name
     */
    public MirrorAxisLockBadge(String lockedEntityName, String unlockedEntityName) {
        this(lockedEntityName, unlockedEntityName, MirrorAxisIcons::lockIcon, SORT_ORDER);
    }

    MirrorAxisLockBadge(
            String lockedEntityName, String unlockedEntityName, Function<Boolean, BufferedImage> icon, int order) {
        this.lockedEntityName = lockedEntityName;
        this.unlockedEntityName = unlockedEntityName;
        this.icon = icon;
        this.order = order;
    }

    /** Returns false if the host cannot draw a textured badge. */
    boolean draw(Object graph, float x, float y, boolean locked) {
        try {
            var component = COMPONENT_LAYERS.get(graph.getClass()).orElse(null);
            if (component != null) {
                Object root = component.root().invokeExact(graph);
                draw(graph, root, component.layer(), component.images(), x, y, locked);
                return true;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        hide();
        return false;
    }

    /**
     * Displays the badge without changing the host line drawer's current layer.
     *
     * @param graph the graph
     * @param root the root
     * @param layer the layer
     * @param images the images
     * @param x the x-coordinate
     * @param y the y-coordinate
     * @param locked whether locked is enabled
     * @throws java.lang.Throwable if an error occurs
     */
    public synchronized void draw(
            Object graph, Object root, Object layer, MirrorAxisImage.Host images, float x, float y, boolean locked)
            throws Throwable {
        if (parent != root) {
            clear();
            parent = root;
        }
        if (locked) {
            if (unlockedImage != null) unlockedImage.hide();
            if (lockedImage == null) {
                lockedImage = images.create(lockedEntityName, icon.apply(true), layer, order);
            }
            lockedImage.show(graph, root, x, y);
        } else {
            if (lockedImage != null) lockedImage.hide();
            if (unlockedImage == null) {
                unlockedImage = images.create(unlockedEntityName, icon.apply(false), layer, order);
            }
            unlockedImage.show(graph, root, x, y);
        }
    }

    /** Hides both badges while the axis is inactive. */
    public synchronized void hide() {
        if (lockedImage != null) lockedImage.hide();
        if (unlockedImage != null) unlockedImage.hide();
    }

    /** Releases the badges when the edit context changes. */
    synchronized void clear() {
        hide();
        if (lockedImage != null) lockedImage.detach(parent);
        if (unlockedImage != null) unlockedImage.detach(parent);
        lockedImage = null;
        unlockedImage = null;
        parent = null;
    }

    private record ComponentLayer(MethodHandle root, Object layer, MirrorAxisImage.Host images) {}
}
