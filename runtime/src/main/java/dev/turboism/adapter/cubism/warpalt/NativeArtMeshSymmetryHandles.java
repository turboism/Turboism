package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.BOOLEAN_GETTER_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.CCOLOR_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.CFONT_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.CPOINT_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.FLOAT_GETTER_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.GVECTOR2_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_AWT_FIELD;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_COMPONENT_POINT_FIELD;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_DRAWER_METHOD;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_DRAWER_SET_ORDER;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_DRAWER_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_FIND_DRAWER_LINE_DRAWER_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_FIND_DRAWER_SETTER_DRAWER_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_GET_ART_MESH;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.HOST_RAW_DRAWER_OF;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.LAYER_BASE_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.MAIN_EDIT_MODE_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.MODELING_VIEW_CLASS;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.OBJECT_ARG_OBJECT_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.OBJECT_GETTER_TYPE;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.VOID_OBJECT_TYPE;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Optional;

/** Cached reflective handles for {@link NativeArtMeshSymmetryBridge}. */
final class NativeArtMeshSymmetryHandles {
    private NativeArtMeshSymmetryHandles() {}

    static final ReflectCaches.PerClassCache<StateHandles> STATE_HANDLES = ReflectCaches.perClass(viewType -> {
        if (!viewType.getName().equals(MODELING_VIEW_CLASS)) {
            return StateHandles.UNAVAILABLE;
        }
        try {
            return new StateHandles(viewType);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> MODEL_SOURCE_GUID =
            ReflectCaches.perClass(sourceType -> {
                return Optional.ofNullable(tryUnreflectObjectGetter(sourceType, "getGuid"));
            });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> GUID_UUID_STRING =
            ReflectCaches.perClass(guidType -> {
                return Optional.ofNullable(tryUnreflectObjectGetter(guidType, "getUuidString"));
            });

    private static MethodHandle tryUnreflectObjectGetter(Class<?> type, String name) {
        try {
            return ViewUiHandles.unreflect(type, name, 0).asType(OBJECT_GETTER_TYPE);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    static String resolveModelGuid(Object source) {
        if (source == null) {
            return null;
        }
        MethodHandle getter = MODEL_SOURCE_GUID.get(source.getClass()).orElse(null);
        if (getter == null) {
            return null;
        }
        try {
            return extractGuidString(getter.invokeExact(source));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static String extractGuidString(Object rawGuid) {
        if (rawGuid == null) {
            return null;
        }
        String text;
        if (rawGuid instanceof String value) {
            text = value;
        } else {
            MethodHandle uuidGetter = GUID_UUID_STRING.get(rawGuid.getClass()).orElse(null);
            if (uuidGetter != null) {
                try {
                    Object uuid = uuidGetter.invokeExact(rawGuid);
                    text = uuid == null ? null : String.valueOf(uuid);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    text = null;
                }
            } else {
                text = String.valueOf(rawGuid);
            }
        }
        if (text == null) {
            return null;
        }
        String stripped = text.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private static final ReflectCaches.PerClassCache<MethodHandle> MODEL_SOURCES = ReflectCaches.perClass(modelType -> {
        try {
            return ViewUiHandles.unreflect(modelType, "getSource", 0).asType(OBJECT_GETTER_TYPE);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    static final class StateHandles {
        static final StateHandles UNAVAILABLE = new StateHandles();

        final boolean isModelingView;
        final Class<?> editType;
        final MethodHandle getCurrentEditMode;
        final MethodHandle getCurrentModel;

        private StateHandles() {
            this.isModelingView = false;
            this.editType = null;
            this.getCurrentEditMode = null;
            this.getCurrentModel = null;
        }

        StateHandles(Class<?> viewType) throws ReflectiveOperationException {
            this.isModelingView = true;
            ClassLoader loader = viewType.getClassLoader();
            getCurrentEditMode =
                    ViewUiHandles.unreflect(viewType, "getCurrentEditMode", 0).asType(OBJECT_GETTER_TYPE);
            editType = HostClassCache.load(loader, MAIN_EDIT_MODE_CLASS, false);
            getCurrentModel =
                    ViewUiHandles.unreflect(editType, "getCurrentModel", 0).asType(OBJECT_GETTER_TYPE);
        }

        MethodHandle getModelSource(Object model) {
            return MODEL_SOURCES.get(model.getClass());
        }
    }

    static final ReflectCaches.PerClassCache<EventHandles> EVENT_HANDLES = ReflectCaches.perClass(eventType -> {
        return new EventHandles(eventType);
    });

    static final class EventHandles {
        final MethodHandle awt;
        final MethodHandle componentPoint;

        EventHandles(Class<?> eventType) {
            awt = tryUnreflect(eventType, HOST_AWT_FIELD);
            componentPoint = tryUnreflect(eventType, HOST_COMPONENT_POINT_FIELD);
        }

        private static MethodHandle tryUnreflect(Class<?> type, String name) {
            try {
                return ViewUiHandles.unreflect(type, name, 0).asType(OBJECT_GETTER_TYPE);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
    }

    static final ReflectCaches.PerClassCache<SelectionHandles> SELECTION_HANDLES =
            ReflectCaches.perClass(selectionType -> {
                return new SelectionHandles(selectionType);
            });

    static final class SelectionHandles {
        final MethodHandle getSource;
        final MethodHandle getGuid;

        SelectionHandles(Class<?> selectionType) {
            getSource = tryUnreflect(selectionType, "getSource");
            getGuid = tryUnreflect(selectionType, "getGuid");
        }

        private static MethodHandle tryUnreflect(Class<?> type, String name) {
            try {
                return ViewUiHandles.unreflect(type, name, 0).asType(OBJECT_GETTER_TYPE);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
    }

    static final ReflectCaches.PerClassCache<ViewUiHandles> VIEW_UI_HANDLES = ReflectCaches.perClass(viewType -> {
        try {
            return new ViewUiHandles(viewType);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    static final class ViewUiHandles {
        final MethodHandle getCurrentEditMode;
        final MethodHandle getCameraManager;
        final MethodHandle getRenderSystem;
        final MethodHandle getSceneGraph;
        final MethodHandle repaintCanvas;
        final MethodHandle getCurrentModel;
        final MethodHandle getSelector;
        final Class<?> modelType;
        final MethodHandle getArtMeshByGuid;
        final MethodHandle getArtMeshById;
        final MethodHandle getArtMeshByString;
        final MethodHandle getCalculatedForm;
        final MethodHandle getSelected;
        final MethodHandle isSafeEditOnPlaneXY;
        final MethodHandle componentToDocument;
        final MethodHandle documentToComponent;
        final MethodHandle getComponentRect;
        final MethodHandle rectX;
        final MethodHandle rectY;
        final MethodHandle rectWidth;
        final MethodHandle rectHeight;
        final MethodHandle vectorCtor;
        final MethodHandle vectorX;
        final MethodHandle vectorY;
        final MethodHandle drawerOf;
        final MethodHandle getObjectsOnComponent;
        final MethodHandle drawerSetEntity;
        final MethodHandle drawerSetLayer;
        final MethodHandle drawerSetOrder;
        final MethodHandle drawerLine;
        final MethodHandle drawerText;

        ViewUiHandles(Class<?> viewType) throws ReflectiveOperationException {
            ClassLoader loader = viewType.getClassLoader();
            getCurrentEditMode = unreflect(viewType, "getCurrentEditMode", 0).asType(OBJECT_GETTER_TYPE);
            MethodHandle rawCamera = unreflect(viewType, "getCameraManager", 0);
            Class<?> cameraType = rawCamera.type().returnType();
            getCameraManager = rawCamera.asType(OBJECT_GETTER_TYPE);

            MethodHandle rawRenderSystem = unreflect(viewType, "getRenderSystem", 0);
            Class<?> renderSystemType = rawRenderSystem.type().returnType();
            getRenderSystem = rawRenderSystem.asType(OBJECT_GETTER_TYPE);

            MethodHandle rawSceneGraph = unreflect(viewType, "getSceneGraph", 0);
            Class<?> graphType = rawSceneGraph.type().returnType();
            getSceneGraph = rawSceneGraph.asType(OBJECT_GETTER_TYPE);

            repaintCanvas = unreflect(viewType, "repaintCanvas", 0).asType(VOID_OBJECT_TYPE);

            Class<?> editType = HostClassCache.load(loader, MAIN_EDIT_MODE_CLASS, false);
            MethodHandle rawModel = unreflect(editType, "getCurrentModel", 0);
            modelType = rawModel.type().returnType();
            getCurrentModel = rawModel.asType(OBJECT_GETTER_TYPE);
            MethodHandle rawSelector = unreflect(editType, "getSelector", 0);
            Class<?> selectorType = rawSelector.type().returnType();
            getSelector = rawSelector.asType(OBJECT_GETTER_TYPE);
            MethodHandle rawByGuid = findArtMeshLookup(modelType, "Guid");
            MethodHandle rawById = findArtMeshLookup(modelType, "Id");
            MethodHandle rawByString = findArtMeshLookup(modelType, "String");
            MethodHandle sampleArtMesh = rawByGuid != null ? rawByGuid : rawById != null ? rawById : rawByString;
            if (sampleArtMesh == null) {
                throw new NoSuchMethodException(modelType.getName() + "#getArtMesh/1");
            }
            getCalculatedForm = unreflect(sampleArtMesh.type().returnType(), "getCalculatedForm", 0)
                    .asType(OBJECT_GETTER_TYPE);
            getArtMeshByGuid = rawByGuid == null ? null : rawByGuid.asType(OBJECT_ARG_OBJECT_TYPE);
            getArtMeshById = rawById == null ? null : rawById.asType(OBJECT_ARG_OBJECT_TYPE);
            getArtMeshByString = rawByString == null ? null : rawByString.asType(OBJECT_ARG_OBJECT_TYPE);

            getSelected = unreflect(selectorType, "getSelected", 0).asType(OBJECT_GETTER_TYPE);

            isSafeEditOnPlaneXY =
                    unreflect(cameraType, "isSafeEditOnPlaneXY", 0).asType(BOOLEAN_GETTER_TYPE);
            Class<?> cpointType = HostClassCache.load(loader, CPOINT_CLASS, false);
            Class<?> vectorType = HostClassCache.load(loader, GVECTOR2_CLASS, false);
            componentToDocument = unreflectExact(cameraType, "componentToDocument", cpointType)
                    .asType(OBJECT_ARG_OBJECT_TYPE);
            documentToComponent = unreflectExact(cameraType, "documentToComponent", vectorType)
                    .asType(OBJECT_ARG_OBJECT_TYPE);
            MethodHandle rawComponentRect = unreflect(cameraType, "getComponentRect", 0);
            Class<?> rectType = rawComponentRect.type().returnType();
            getComponentRect = rawComponentRect.asType(OBJECT_GETTER_TYPE);
            rectX = unreflect(rectType, "getX", 0).asType(FLOAT_GETTER_TYPE);
            rectY = unreflect(rectType, "getY", 0).asType(FLOAT_GETTER_TYPE);
            rectWidth = unreflect(rectType, "getWidth", 0).asType(FLOAT_GETTER_TYPE);
            rectHeight = unreflect(rectType, "getHeight", 0).asType(FLOAT_GETTER_TYPE);

            Constructor<?> vCtor = HostHandleBinder.publicConstructor(vectorType, float.class, float.class);
            HostHandleBinder.open(vCtor);
            vectorCtor = HostMemberReflector.unreflectConstructor(vCtor)
                    .asType(MethodType.methodType(Object.class, float.class, float.class));
            vectorX = unreflect(vectorType, "getX", 0).asType(FLOAT_GETTER_TYPE);
            vectorY = unreflect(vectorType, "getY", 0).asType(FLOAT_GETTER_TYPE);

            MethodHandle rawDrawerOf = unreflect(renderSystemType, HOST_RAW_DRAWER_OF, 0);
            drawerOf = rawDrawerOf.asType(OBJECT_GETTER_TYPE);
            getObjectsOnComponent =
                    unreflect(graphType, "getObjectsOnComponent", 0).asType(OBJECT_GETTER_TYPE);

            Class<?> drawerType = rawDrawerOf.type().returnType();
            drawerSetEntity = findDrawerSetter(drawerType, Object.class)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            drawerSetLayer = findDrawerLayerSetter(drawerType, loader)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            drawerSetOrder = unreflectExact(drawerType, HOST_DRAWER_SET_ORDER, int.class)
                    .asType(MethodType.methodType(void.class, Object.class, int.class));
            drawerLine = findDrawerLine(drawerType, vectorType, loader)
                    .asType(MethodType.methodType(
                            void.class,
                            Object.class,
                            Object.class,
                            Object.class,
                            Object.class,
                            float.class,
                            float.class));
            drawerText = findDrawerText(drawerType, loader)
                    .asType(MethodType.methodType(
                            void.class,
                            Object.class,
                            String.class,
                            Object.class,
                            float.class,
                            float.class,
                            float.class,
                            float.class,
                            Object.class));
        }

        MethodHandle getArtMeshForGuid(Class<?> idType) throws NoSuchMethodException {
            if (idType == String.class && getArtMeshByString != null) {
                return getArtMeshByString;
            }
            if (idType.getName().endsWith("Guid") && getArtMeshByGuid != null) {
                return getArtMeshByGuid;
            }
            if (idType.getName().endsWith("Id") && getArtMeshById != null) {
                return getArtMeshById;
            }
            if (getArtMeshByGuid != null) {
                return getArtMeshByGuid;
            }
            if (getArtMeshById != null) {
                return getArtMeshById;
            }
            if (getArtMeshByString != null) {
                return getArtMeshByString;
            }
            throw new NoSuchMethodException(modelType.getName() + "#getArtMesh(" + idType.getName() + ")");
        }

        private static MethodHandle findArtMeshLookup(Class<?> modelType, String suffix)
                throws ReflectiveOperationException {
            for (Method method : HostMemberReflector.overloads(modelType, HOST_GET_ART_MESH, 1)) {
                Class<?> param = method.getParameterTypes()[0];
                if ("String".equals(suffix) && param == String.class) {
                    HostHandleBinder.open(method);
                    return HostMemberReflector.unreflectMethod(method);
                }
                if (!"String".equals(suffix)
                        && param != String.class
                        && param.getName().endsWith(suffix)) {
                    HostHandleBinder.open(method);
                    return HostMemberReflector.unreflectMethod(method);
                }
            }
            return null;
        }

        static MethodHandle unreflect(Class<?> owner, String name, int arity) throws ReflectiveOperationException {
            for (Method method : HostMemberReflector.overloads(owner, name, arity)) {
                if (method.isBridge() || method.isSynthetic()) continue;
                HostHandleBinder.open(method);
                return HostMemberReflector.unreflectMethod(method);
            }
            throw new NoSuchMethodException(owner.getName() + "#" + name + "/" + arity);
        }

        static MethodHandle unreflectExact(Class<?> owner, String name, Class<?>... params)
                throws ReflectiveOperationException {
            Method method = HostHandleBinder.publicMethod(owner, name, params);
            HostHandleBinder.open(method);
            return HostMemberReflector.unreflectMethod(method);
        }

        private static MethodHandle findDrawerSetter(Class<?> drawerType, Class<?> fallback)
                throws ReflectiveOperationException {
            for (Method method : HostMemberReflector.overloads(drawerType, HOST_FIND_DRAWER_SETTER_DRAWER_TYPE, 1)) {
                Class<?> param = method.getParameterTypes()[0];
                if (param.getName().endsWith("GEntity") || param == fallback) {
                    HostHandleBinder.open(method);
                    return HostMemberReflector.unreflectMethod(method);
                }
            }
            throw new NoSuchMethodException(drawerType.getName() + "#a(GEntity)");
        }

        private static MethodHandle findDrawerLayerSetter(Class<?> drawerType, ClassLoader loader)
                throws ReflectiveOperationException {
            try {
                Class<?> layerType = HostClassCache.load(loader, LAYER_BASE_CLASS, false);
                return unreflectExact(drawerType, HOST_DRAWER_TYPE, layerType);
            } catch (ClassNotFoundException | NoSuchMethodException ignored) {
                return findDrawerSetter(drawerType, Object.class);
            }
        }

        private static MethodHandle findDrawerLine(Class<?> drawerType, Class<?> vectorType, ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> colorType = HostClassCache.load(loader, CCOLOR_CLASS, false);
            return unreflectExact(
                    drawerType,
                    HOST_FIND_DRAWER_LINE_DRAWER_TYPE,
                    vectorType,
                    vectorType,
                    colorType,
                    float.class,
                    float.class);
        }

        private static MethodHandle findDrawerText(Class<?> drawerType, ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> fontType = HostClassCache.load(loader, CFONT_CLASS, false);
            Class<?> colorType = HostClassCache.load(loader, CCOLOR_CLASS, false);
            return unreflectExact(
                    drawerType,
                    HOST_DRAWER_METHOD,
                    String.class,
                    fontType,
                    float.class,
                    float.class,
                    float.class,
                    float.class,
                    colorType);
        }
    }
}
