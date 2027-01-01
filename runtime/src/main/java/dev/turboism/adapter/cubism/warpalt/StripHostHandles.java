package dev.turboism.adapter.cubism.warpalt;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;

/**
 * Declaratively bound Cubism host handles for {@link RuntimeViewContextMenuRegistry}.
 */
record StripHostHandles(
        Class<?> stripClass,
        Class<?> buttonBaseClass,
        Class<?> entityClass,
        Class<?> sceneGraphClass,
        Class<?> function3Class,
        MethodHandle stripButtonFactory,
        MethodHandle stripSceneGraph,
        MethodHandle stripGroupList,
        MethodHandle newImageResource,
        MethodHandle newIconSet,
        MethodHandle buttonSetOnAction,
        MethodHandle buttonSetButtonEnabled,
        MethodHandle buttonSetButtonSelected,
        MethodHandle buttonSetSelected,
        MethodHandle buttonGetRectOnComponent,
        MethodHandle buttonSetBoundsOnComponent,
        MethodHandle newRectF,
        MethodHandle rectGetWidth,
        MethodHandle rectGetHeight,
        MethodHandle entitySetEnabled,
        MethodHandle entityGetParentEntity,
        MethodHandle entityGetChildren,
        MethodHandle entityDispose,
        MethodHandle sceneGraphGetObjectsOnComponent,
        MethodHandle entitiesGetList,
        MethodHandle entitiesAdd,
        MethodHandle entitiesRemove) {

    private static final String BINDING_TABLE = "view-context-menu-registry";

    private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJ_TO_VOID = MethodType.methodType(void.class, Object.class);
    private static final MethodType OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
    private static final MethodType OBJ_BOOL_TO_VOID = MethodType.methodType(void.class, Object.class, boolean.class);
    private static final MethodType OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType OBJ_OBJ_INT_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, int.class);
    private static final MethodType OBJ_OBJ_FLOAT_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, float.class);
    private static final MethodType IMAGE_RESOURCE_CTOR =
            MethodType.methodType(Object.class, BufferedImage.class, boolean.class);
    private static final MethodType ICON_SET_CTOR = MethodType.methodType(
            Object.class,
            Object.class,
            Object.class,
            Object.class,
            Object.class,
            Object.class,
            Object.class,
            Object.class);
    private static final MethodType RECT_CTOR =
            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class);
    private static final MethodType FACTORY_CALL = MethodType.methodType(
            Object.class,
            Object.class,
            String.class,
            Object.class,
            Object.class,
            boolean.class,
            boolean.class,
            Object.class,
            int.class,
            Object.class);

    private static final ReflectCaches.PerClassLoaderCache<StripHostHandles> CACHE =
            ReflectCaches.perClassLoader(StripHostHandles::resolve);

    static StripHostHandles forLoader(final ClassLoader loader) {
        return CACHE.get(loader);
    }

    private static StripHostHandles resolve(final ClassLoader loader) {
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(BINDING_TABLE, loader);
        return new StripHostHandles(
                binder.optionalClass("strip"),
                binder.optionalClass("buttonBase"),
                binder.optionalClass("entity"),
                binder.optionalClass("sceneGraph"),
                binder.optionalClass("function3"),
                bindOptional(() -> binder.optionalStaticCall("stripButtonFactory", FACTORY_CALL)),
                bindOptional(() -> binder.optionalVirtual("stripSceneGraph", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalGetter("stripGroupList", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalConstruct("newImageResource", IMAGE_RESOURCE_CTOR)),
                bindOptional(() -> binder.optionalConstruct("newIconSet", ICON_SET_CTOR)),
                bindOptional(() -> binder.optionalVirtual("buttonSetOnAction", OBJ_OBJ_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("buttonSetButtonEnabled", OBJ_BOOL_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("buttonSetButtonSelected", OBJ_BOOL_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("buttonSetSelected", OBJ_OBJ_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("buttonGetRectOnComponent", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalVirtual("buttonSetBoundsOnComponent", OBJ_OBJ_FLOAT_TO_VOID)),
                bindOptional(() -> binder.optionalConstruct("newRectF", RECT_CTOR)),
                bindOptional(() -> binder.optionalVirtual("rectGetWidth", OBJ_TO_FLOAT)),
                bindOptional(() -> binder.optionalVirtual("rectGetHeight", OBJ_TO_FLOAT)),
                bindOptional(() -> binder.optionalVirtual("entitySetEnabled", OBJ_BOOL_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("entityGetParentEntity", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalVirtual("entityGetChildren", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalVirtual("entityDispose", OBJ_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("sceneGraphGetObjectsOnComponent", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalVirtual("entitiesGetList", OBJ_TO_OBJ)),
                bindOptional(() -> binder.optionalVirtual("entitiesAdd", OBJ_OBJ_INT_TO_VOID)),
                bindOptional(() -> binder.optionalVirtual("entitiesRemove", OBJ_OBJ_TO_VOID)));
    }

    @FunctionalInterface
    private interface HandleSupplier {
        MethodHandle get() throws Exception;
    }

    private static MethodHandle bindOptional(final HandleSupplier supplier) {
        try {
            return supplier.get();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }
}
