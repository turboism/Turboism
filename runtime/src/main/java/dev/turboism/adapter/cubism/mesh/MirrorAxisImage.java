package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Displays a textured mirror axis control in the host component layer. */
public final class MirrorAxisImage {

    private static final String LAYER_ENUM_CLASS = hostSymbol("layerEnumClass");

    private static final String LAYER_BASE_CLASS = hostSymbol("layerBaseClass");
    private static final String OVERLAY_LAYER_FIELD = hostSymbol("overlayLayerField");
    private static final float LOCAL_ORIGIN = 0f;
    private static final int OVERLAY_CHILD_INDEX = 0;
    private static final MethodType OBJECT_GETTER_TYPE = MethodType.methodType(Object.class, Object.class);
    private static final MethodType VOID_OBJECT_TYPE = MethodType.methodType(void.class, Object.class);
    private static final MethodType VOID_TWO_OBJECTS_TYPE =
            MethodType.methodType(void.class, Object.class, Object.class);

    private final Host host;
    private final Object texture;
    private final Object entity;

    private MirrorAxisImage(Host host, String name, BufferedImage image, Object layer, int order) throws Throwable {
        this.host = host;
        Object resource = host.resourceCtor.invokeExact(image, true);
        texture = host.textureCtor.invokeExact(resource, (Object) null, true);
        Object filterMode = host.getFilterMode.invokeExact(texture);
        host.setMinFilter.invokeExact(filterMode, host.minFilterLinear);
        host.setMagFilter.invokeExact(filterMode, host.magFilterLinear);
        host.setPreload.invokeExact(texture, true);
        Object bounds = host.rectCtor.invokeExact(
                LOCAL_ORIGIN, LOCAL_ORIGIN, (float) image.getWidth(), (float) image.getHeight());
        entity = host.imageEntityCtor.invokeExact(name, texture, false, bounds);
        Object renderer = host.getMeshRenderer.invokeExact(entity);
        host.setSortingLayer.invokeExact(renderer, layer);
        host.setOrderInLayer.invokeExact(renderer, order);
    }

    /**
     * Gets the sorting layer shared with the mirror axis lines.
     *
     * @param loader the loader
     * @return the sorting layer
     * @throws java.lang.ReflectiveOperationException if an error occurs
     */
    public static Object sortingLayer(ClassLoader loader) throws ReflectiveOperationException {
        return HostHandleBinder.publicField(HostClassCache.load(loader, LAYER_ENUM_CLASS, false), OVERLAY_LAYER_FIELD)
                .get(null);
    }

    /**
     * Keeps the overlay fixed in component pixels while the camera moves.
     *
     * @param graph the graph
     * @param parent the parent
     * @param x the x-coordinate
     * @param y the y-coordinate
     * @throws java.lang.Throwable if an error occurs
     */
    public void show(Object graph, Object parent, float x, float y) throws Throwable {
        Object transform = host.getTransform.invokeExact(entity);
        Object pos = host.getPosition.invokeExact(transform);
        host.setVector3.invokeExact(pos, x, y, LOCAL_ORIGIN);
        if (host.getParentEntity.invokeExact(entity) != parent) {
            Object children = host.getChildren.invokeExact(parent);
            host.addEntity.invokeExact(children, entity, OVERLAY_CHILD_INDEX);
        }
        host.setVolatile.invokeExact(graph, entity);
    }

    /** Hides the overlay until its next draw. */
    public void hide() {
        try {
            host.setEnabled.invokeExact(entity, false);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Detaches the overlay from its previous component when the host supports removal. */
    void detach(Object parent) {
        if (host.removeEntity == null) return;
        try {
            if (host.getParentEntity.invokeExact(entity) == parent) {
                Object children = host.getChildren.invokeExact(parent);
                host.removeEntity.invokeExact(children, entity);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Refreshes the host texture after the caller edits the image pixels.
     *
     * @throws java.lang.Throwable if refreshing the host texture fails
     */
    public void refreshTexture() throws Throwable {
        host.reinitTexture.invokeExact(texture);
    }

    /** Resolves the native operations required by textured mirror controls. */
    public static final class Host {
        private static final String REMOVE_ENTITY = "remove";
        private final MethodHandle resourceCtor;
        private final MethodHandle textureCtor;
        private final MethodHandle getFilterMode;
        private final MethodHandle setMinFilter;
        private final MethodHandle setMagFilter;
        private final MethodHandle setPreload;
        private final MethodHandle reinitTexture;
        private final MethodHandle rectCtor;
        private final MethodHandle imageEntityCtor;
        private final MethodHandle getMeshRenderer;
        private final MethodHandle setSortingLayer;
        private final MethodHandle setOrderInLayer;
        private final MethodHandle getTransform;
        private final MethodHandle getPosition;
        private final MethodHandle setVector3;
        private final MethodHandle getParentEntity;
        private final MethodHandle getChildren;
        private final MethodHandle addEntity;
        private final MethodHandle removeEntity;
        private final MethodHandle setVolatile;
        private final MethodHandle setEnabled;
        private final Object minFilterLinear;
        private final Object magFilterLinear;

        private Host(ClassLoader loader) throws ReflectiveOperationException {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Class<?> resourceClass = HostClassCache.load(loader, "com.live2d.graphics.CImageResource", false);
            Constructor<?> rCtor =
                    HostHandleBinder.publicConstructor(resourceClass, BufferedImage.class, boolean.class);
            HostHandleBinder.open(rCtor);
            resourceCtor = lookup.unreflectConstructor(rCtor)
                    .asType(MethodType.methodType(Object.class, BufferedImage.class, boolean.class));

            Class<?> affineClass = HostClassCache.load(loader, "com.live2d.type.CAffine", false);
            Class<?> texture2DClass = HostClassCache.load(loader, "com.live2d.graphics3d.texture.GTexture2D", false);
            Constructor<?> tCtor =
                    HostHandleBinder.publicConstructor(texture2DClass, resourceClass, affineClass, boolean.class);
            HostHandleBinder.open(tCtor);
            textureCtor = lookup.unreflectConstructor(tCtor)
                    .asType(MethodType.methodType(Object.class, Object.class, Object.class, boolean.class));

            Class<?> textureClass = HostClassCache.load(loader, "com.live2d.graphics3d.texture.GTexture", false);
            MethodHandle rawFilterMode = unreflect(lookup, textureClass, "getFilterMode");
            Class<?> filterModeClass = rawFilterMode.type().returnType();
            getFilterMode = rawFilterMode.asType(OBJECT_GETTER_TYPE);
            Class<?> minFilterClass = HostClassCache.load(loader, "com.live2d.graphics3d.texture.MinFilter", false);
            Class<?> magFilterClass = HostClassCache.load(loader, "com.live2d.graphics3d.texture.MagFilter", false);
            setMinFilter = unreflect(lookup, filterModeClass, "setMinFilter", minFilterClass)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            setMagFilter = unreflect(lookup, filterModeClass, "setMagFilter", magFilterClass)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            setPreload = unreflect(lookup, textureClass, "setPreload", boolean.class)
                    .asType(MethodType.methodType(void.class, Object.class, boolean.class));
            reinitTexture = unreflect(lookup, textureClass, "reinitTexture").asType(VOID_OBJECT_TYPE);
            minFilterLinear = HostHandleBinder.publicField(minFilterClass, hostSymbol("minFilter.linear"))
                    .get(null);
            magFilterLinear = HostHandleBinder.publicField(magFilterClass, hostSymbol("magFilter.linear"))
                    .get(null);

            Class<?> rectClass = HostClassCache.load(loader, "com.live2d.graphics3d.type.GRectF", false);
            Constructor<?> rectC =
                    HostHandleBinder.publicConstructor(rectClass, float.class, float.class, float.class, float.class);
            HostHandleBinder.open(rectC);
            rectCtor = lookup.unreflectConstructor(rectC)
                    .asType(MethodType.methodType(Object.class, float.class, float.class, float.class, float.class));

            Class<?> imageEntityClass =
                    HostClassCache.load(loader, "com.live2d.graphics3d.geometry.GImageEntity", false);
            Constructor<?> ieCtor = HostHandleBinder.publicConstructor(
                    imageEntityClass, String.class, textureClass, boolean.class, rectClass);
            HostHandleBinder.open(ieCtor);
            imageEntityCtor = lookup.unreflectConstructor(ieCtor)
                    .asType(MethodType.methodType(
                            Object.class, String.class, Object.class, boolean.class, Object.class));

            MethodHandle rawMeshRenderer = unreflect(lookup, imageEntityClass, "getMeshRenderer");
            Class<?> rendererClass = rawMeshRenderer.type().returnType();
            getMeshRenderer = rawMeshRenderer.asType(OBJECT_GETTER_TYPE);
            Class<?> layerClass = HostClassCache.load(loader, LAYER_BASE_CLASS, false);
            setSortingLayer = unreflect(lookup, rendererClass, "setSortingLayer", layerClass)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            setOrderInLayer = unreflect(lookup, rendererClass, "setOrderInLayer", int.class)
                    .asType(MethodType.methodType(void.class, Object.class, int.class));

            Class<?> entityClass = HostClassCache.load(loader, "com.live2d.graphics3d.entity.GEntity", false);
            MethodHandle rawTransform = unreflect(lookup, entityClass, "getTransform");
            Class<?> transformClass = rawTransform.type().returnType();
            getTransform = rawTransform.asType(OBJECT_GETTER_TYPE);
            MethodHandle rawPosition = unreflect(lookup, transformClass, "getPosition");
            Class<?> vec3Class = rawPosition.type().returnType();
            getPosition = rawPosition.asType(OBJECT_GETTER_TYPE);
            setVector3 = unreflect(lookup, vec3Class, "set", float.class, float.class, float.class)
                    .asType(MethodType.methodType(void.class, Object.class, float.class, float.class, float.class));
            getParentEntity = unreflect(lookup, entityClass, "getParentEntity").asType(OBJECT_GETTER_TYPE);
            MethodHandle rawChildren = unreflect(lookup, entityClass, "getChildren");
            Class<?> entitiesClass = rawChildren.type().returnType();
            getChildren = rawChildren.asType(OBJECT_GETTER_TYPE);
            addEntity = unreflect(lookup, entitiesClass, "add", entityClass, int.class)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class, int.class));
            removeEntity = resolveRemoveEntity(lookup, entitiesClass, entityClass);
            setEnabled = unreflect(lookup, entityClass, "setEnabled", boolean.class)
                    .asType(MethodType.methodType(void.class, Object.class, boolean.class));

            Class<?> sceneGraphClass =
                    HostClassCache.load(loader, "com.live2d.graphics3d.sceneGraph.GSceneGraph", false);
            setVolatile = unreflect(lookup, sceneGraphClass, "setVolatile", entityClass)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
        }

        /**
         * Creates a native overlay that retains its texture across frames.
         *
         * @param name the name
         * @param image the image
         * @param layer the layer
         * @param order the order
         * @return the create
         * @throws java.lang.Throwable if an error occurs
         */
        public MirrorAxisImage create(String name, BufferedImage image, Object layer, int order) throws Throwable {
            return new MirrorAxisImage(this, name, image, layer, order);
        }

        /**
         * Returns null on hosts that lack the native image API.
         *
         * @param loader the loader
         * @return the try resolve
         */
        public static Host tryResolve(ClassLoader loader) {
            try {
                return new Host(loader);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private static MethodHandle resolveRemoveEntity(
                MethodHandles.Lookup lookup, Class<?> entitiesClass, Class<?> entityClass) {
            try {
                return unreflect(lookup, entitiesClass, REMOVE_ENTITY, entityClass)
                        .asType(VOID_TWO_OBJECTS_TYPE);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private static MethodHandle unreflect(
                MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?>... params)
                throws ReflectiveOperationException {
            Method method = HostHandleBinder.publicMethod(owner, name, params);
            HostHandleBinder.open(method);
            return lookup.unreflect(method);
        }
    }
}
