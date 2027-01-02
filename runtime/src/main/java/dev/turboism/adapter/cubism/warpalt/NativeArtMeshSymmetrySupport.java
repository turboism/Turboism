package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.*;
import static dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryHandles.*;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.mesh.MirrorAxisColors;
import dev.turboism.adapter.cubism.mesh.MirrorAxisImage;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Cached MethodHandle resolvers, drawing resources, and angle-label widget backing
 * {@link NativeArtMeshSymmetryBridge}.
 */
final class NativeArtMeshSymmetrySupport {
    private static final String HOST_GET_COORD = hostSymbol("getCoord");
    private static final String HOST_GET_FORM = hostSymbol("getForm");
    private static final String HOST_GET_INDEX = hostSymbol("getIndex");
    private static final String HOST_GET_POSITIONS = hostSymbol("getPositions");
    private static final String HOST_GET_SOURCE = hostSymbol("getSource");
    private static final String HOST_GET_STEP = hostSymbol("getStep");
    private static final String HOST_MOVE_REF_METHOD = hostSymbol("moveRefMethod");
    private static final String REF = "com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRef";
    private static final String EX = REF + "Ex";
    private static final String ARTMESH_SOURCE_CLASS = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource";
    private static final String ART_MESH_FORM_CLASS = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";
    private static final String TRANSFORM_CLASS = "com.live2d.doc.selection.ITransformBetweenLocalAndCanvas";
    private static final String TRANSFORM_FIELD = hostSymbol("nativeArtMeshSymmetryBridge.transformField");

    private static final int ORDER_LABEL_FILL = 98;
    private static final float LABEL_FONT_SIZE_PT = 20.0f;
    private static final int LABEL_FONT_CTOR_SIZE = 18;
    private static final int LABEL_IMAGE_WIDTH = 112;
    private static final int LABEL_IMAGE_HEIGHT = 28;
    private static final int LABEL_DRAW_X = 2;
    private static final int LABEL_DRAW_BASELINE_Y = 21;
    private static final String ANGLE_LABEL_ENTITY_NAME = "ArtMeshMirrorAngleLabel";
    private static final Color LABEL_OUTLINE_COLOR = MirrorAxisColors.OUTLINE_DARK_AWT_COLOR;
    private static final Color LABEL_FILL_COLOR = MirrorAxisColors.LIGHT_AWT_COLOR;
    private static final MethodType INT_GETTER_TYPE = MethodType.methodType(int.class, Object.class);

    private NativeArtMeshSymmetrySupport() {}

    static final ReflectCaches.PerClassCache<CounterpartHandles> COUNTERPARTS =
            ReflectCaches.perClass(CounterpartHandles::resolve);

    static final ReflectCaches.PerClassCache<TransformHandles> TRANSFORMS = ReflectCaches.perClass(transformType -> {
        try {
            return new TransformHandles(transformType);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    static final ReflectCaches.PerClassCache<Boolean> ART_MESH_SOURCE_TYPES =
            ReflectCaches.perClass(type -> type.getName().equals(ARTMESH_SOURCE_CLASS));

    static final ReflectCaches.PerClassCache<MethodHandle> FORM_POSITIONS = ReflectCaches.perClass(formType -> {
        try {
            return ViewUiHandles.unreflect(formType, "getPositions", 0)
                    .asType(MethodType.methodType(float[].class, Object.class));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    static final ReflectCaches.PerClassCache<WeightHandles> WEIGHT_HANDLES = ReflectCaches.perClass(sourceType -> {
        try {
            return new WeightHandles(sourceType);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    static final ReflectCaches.PerClassCache<WeightMeshHandles> WEIGHT_MESH_HANDLES =
            ReflectCaches.perClass(meshType -> {
                try {
                    return new WeightMeshHandles(meshType);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException(failure);
                }
            });

    static final ReflectCaches.PerClassCache<WeightModelHandles> WEIGHT_MODEL_HANDLES =
            ReflectCaches.perClass(WeightModelHandles::new);

    static final ReflectCaches.PerClassCache<WeightFormHandles> WEIGHT_FORM_HANDLES =
            ReflectCaches.perClass(formType -> {
                try {
                    return new WeightFormHandles(formType);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException(failure);
                }
            });

    static final ReflectCaches.PerClassCache<SelectorHandles> SELECTOR_HANDLES =
            ReflectCaches.perClass(selectorType -> {
                try {
                    return new SelectorHandles(selectorType);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException(failure);
                }
            });

    static final ReflectCaches.PerClassCache<DrawingResources> DRAWING = ReflectCaches.perClass(type -> {
        try {
            return new DrawingResources(type.getClassLoader());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    /**
     * Per-ref-class handles for zero-reflection point reads, writes, and counterpart construction.
     */
    static final class CounterpartHandles {
        private static final CounterpartHandles UNAVAILABLE = new CounterpartHandles();

        private final Class<?> baseType;
        private final Class<?> formType;
        final Class<?> vectorType;
        final MethodHandle getPositions;
        final MethodHandle getIndex;
        final MethodHandle getStep;
        final MethodHandle getSource;
        final MethodHandle getForm;
        final MethodHandle getCoord;
        final MethodHandle moveRef;
        final MethodHandle getTransform;
        final MethodHandle formSetUpdated;
        final MethodHandle vectorCtor;
        final MethodHandle vectorX;
        final MethodHandle vectorY;
        final MethodHandle vectorSetX;
        final MethodHandle vectorSetY;
        final MethodHandle exCtor;
        private volatile BaseConstructor baseConstructor;

        private CounterpartHandles() {
            this.baseType = null;
            this.formType = null;
            this.vectorType = null;
            this.getPositions = null;
            this.getIndex = null;
            this.getStep = null;
            this.getSource = null;
            this.getForm = null;
            this.getCoord = null;
            this.moveRef = null;
            this.getTransform = null;
            this.formSetUpdated = null;
            this.vectorCtor = null;
            this.vectorX = null;
            this.vectorY = null;
            this.vectorSetX = null;
            this.vectorSetY = null;
            this.exCtor = null;
        }

        private CounterpartHandles(
                Class<?> refType,
                Class<?> baseType,
                Class<?> formType,
                Class<?> vectorType,
                Field transformField,
                Constructor<?> ex)
                throws ReflectiveOperationException {
            this.baseType = baseType;
            this.formType = formType;
            this.vectorType = vectorType;
            this.getPositions = ViewUiHandles.unreflect(refType, HOST_GET_POSITIONS, 0)
                    .asType(MethodType.methodType(float[].class, Object.class));
            this.getIndex = ViewUiHandles.unreflect(refType, HOST_GET_INDEX, 0).asType(INT_GETTER_TYPE);
            this.getStep = ViewUiHandles.unreflect(refType, HOST_GET_STEP, 0).asType(INT_GETTER_TYPE);
            this.getSource =
                    ViewUiHandles.unreflect(refType, HOST_GET_SOURCE, 0).asType(OBJECT_GETTER_TYPE);
            this.getForm = ViewUiHandles.unreflect(refType, HOST_GET_FORM, 0).asType(OBJECT_GETTER_TYPE);
            this.getCoord = ViewUiHandles.unreflect(refType, HOST_GET_COORD, 0).asType(OBJECT_GETTER_TYPE);
            this.moveRef = tryUnreflect(
                    refType,
                    HOST_MOVE_REF_METHOD,
                    MethodType.methodType(void.class, Object.class, Object.class, float.class),
                    vectorType,
                    float.class);
            this.getTransform = transformField == null
                    ? null
                    : HostMemberReflector.unreflectGetter(transformField).asType(OBJECT_GETTER_TYPE);
            this.formSetUpdated = tryUnreflect(formType, "setUpdated", VOID_OBJECT_TYPE);
            Constructor<?> vCtor = HostHandleBinder.publicConstructor(vectorType, float.class, float.class);
            HostHandleBinder.open(vCtor);
            this.vectorCtor = HostMemberReflector.unreflectConstructor(vCtor)
                    .asType(MethodType.methodType(Object.class, float.class, float.class));
            this.vectorX = ViewUiHandles.unreflect(vectorType, "getX", 0).asType(FLOAT_GETTER_TYPE);
            this.vectorY = ViewUiHandles.unreflect(vectorType, "getY", 0).asType(FLOAT_GETTER_TYPE);
            this.vectorSetX = tryUnreflect(
                    vectorType, "setX", MethodType.methodType(void.class, Object.class, float.class), float.class);
            this.vectorSetY = tryUnreflect(
                    vectorType, "setY", MethodType.methodType(void.class, Object.class, float.class), float.class);
            HostHandleBinder.open(ex);
            this.exCtor = HostMemberReflector.unreflectConstructor(ex)
                    .asType(MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
        }

        static CounterpartHandles resolve(Class<?> refType) {
            ClassLoader loader = refType.getClassLoader();
            try {
                Class<?> base = HostClassCache.load(loader, REF, false);
                if (!base.isAssignableFrom(refType)) return UNAVAILABLE;
                Class<?> form = HostClassCache.load(loader, ART_MESH_FORM_CLASS, false);
                Class<?> transformType = HostClassCache.load(loader, TRANSFORM_CLASS, false);
                Class<?> vectorType = HostClassCache.load(loader, GVECTOR2_CLASS, false);
                Constructor<?> ex = HostHandleBinder.publicConstructor(
                        HostClassCache.load(loader, EX, false), base, transformType, form);
                return new CounterpartHandles(refType, base, form, vectorType, transformField(refType), ex);
            } catch (ReflectiveOperationException unavailable) {
                return UNAVAILABLE;
            }
        }

        static MethodHandle tryUnreflect(Class<?> owner, String name, MethodType adapted, Class<?>... params) {
            try {
                return ViewUiHandles.unreflectExact(owner, name, params).asType(adapted);
            } catch (ReflectiveOperationException unavailable) {
                return null;
            }
        }

        private static Field transformField(Class<?> refType) {
            try {
                return HostHandleBinder.open(HostMemberReflector.declaredFieldUp(refType, TRANSFORM_FIELD));
            } catch (NoSuchFieldException absent) {
                return null;
            }
        }

        boolean isMeshPointRef(Object ref) {
            return baseType != null && baseType.isInstance(ref);
        }

        MethodHandle baseConstructor(Class<?> sourceType, Class<?> coordinateType) throws NoSuchMethodException {
            BaseConstructor cached = baseConstructor;
            if (cached != null && cached.sourceType == sourceType && cached.coordinateType == coordinateType) {
                return cached.handle;
            }
            if (baseType == null) throw new NoSuchMethodException(REF);
            Constructor<?> resolved = HostHandleBinder.publicConstructor(
                    baseType, sourceType, int.class, float[].class, int.class, coordinateType, formType);
            HostHandleBinder.open(resolved);
            MethodHandle handle;
            try {
                handle = HostMemberReflector.unreflectConstructor(resolved)
                        .asType(MethodType.methodType(
                                Object.class,
                                Object.class,
                                int.class,
                                float[].class,
                                int.class,
                                Object.class,
                                Object.class));
            } catch (IllegalAccessException failure) {
                throw new NoSuchMethodException(failure.getMessage());
            }
            baseConstructor = new BaseConstructor(sourceType, coordinateType, handle);
            return handle;
        }

        private record BaseConstructor(Class<?> sourceType, Class<?> coordinateType, MethodHandle handle) {}
    }

    static final class TransformHandles {
        private static final MethodType TRANSFORM_METHOD_TYPE =
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class);
        final MethodHandle toLocal;
        final MethodHandle toCanvas;

        TransformHandles(Class<?> transformType) throws ReflectiveOperationException {
            ClassLoader loader = transformType.getClassLoader();
            Class<?> owner = transformType;
            try {
                Class<?> iface = HostClassCache.load(loader, TRANSFORM_CLASS, false);
                if (iface.isAssignableFrom(transformType)) owner = iface;
            } catch (ClassNotFoundException ignored) {
                // Fall back to the concrete runtime class.
            }
            this.toLocal = resolveTransformMethod(owner, "transformCanvasToLocal");
            this.toCanvas = resolveTransformMethod(owner, "transformLocalToCanvas");
        }

        private static MethodHandle resolveTransformMethod(Class<?> owner, String name)
                throws ReflectiveOperationException {
            for (Method candidate : HostMemberReflector.overloads(owner, name, 3)) {
                Class<?>[] params = candidate.getParameterTypes();
                if (params[2] == int.class) {
                    HostHandleBinder.open(candidate);
                    return HostMemberReflector.unreflectMethod(candidate).asType(TRANSFORM_METHOD_TYPE);
                }
            }
            throw new NoSuchMethodException(owner.getName() + "#" + name + "/3");
        }
    }

    static final class WeightHandles {
        final MethodHandle sourceGetId;

        WeightHandles(Class<?> sourceType) throws ReflectiveOperationException {
            sourceGetId = ViewUiHandles.unreflect(sourceType, "getId", 0).asType(OBJECT_GETTER_TYPE);
        }
    }

    static final class WeightMeshHandles {
        final MethodHandle getSource;
        final MethodHandle getTargetDeformerGuid;

        WeightMeshHandles(Class<?> meshType) throws ReflectiveOperationException {
            getSource = ViewUiHandles.unreflect(meshType, "getSource", 0).asType(OBJECT_GETTER_TYPE);
            getTargetDeformerGuid =
                    CounterpartHandles.tryUnreflect(meshType, "getTargetDeformerGuid", OBJECT_GETTER_TYPE);
        }
    }

    static final class WeightModelHandles {
        final MethodHandle getDeformerTransform;

        WeightModelHandles(Class<?> modelType) {
            MethodHandle resolved = null;
            try {
                resolved = ViewUiHandles.unreflect(modelType, "getDeformerTransform", 1)
                        .asType(OBJECT_ARG_OBJECT_TYPE);
            } catch (ReflectiveOperationException ignored) {
                // Absent on synthetic test models without deformer transforms.
            }
            getDeformerTransform = resolved;
        }
    }

    static final class WeightFormHandles {
        final MethodHandle getCompatiblePointRefEx;
        final boolean takesTransform;

        WeightFormHandles(Class<?> formType) throws ReflectiveOperationException {
            MethodHandle raw = ViewUiHandles.unreflect(formType, "getCompatiblePointRefEx", 2);
            takesTransform = raw.type().parameterType(2).getName().equals(TRANSFORM_CLASS);
            getCompatiblePointRefEx =
                    raw.asType(MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
        }
    }

    static final class SelectorHandles {
        final MethodHandle getCompatible;
        final MethodHandle setWeight;
        final MethodHandle add;

        SelectorHandles(Class<?> selectorType) throws ReflectiveOperationException {
            getCompatible =
                    ViewUiHandles.unreflect(selectorType, "getCompatible", 1).asType(OBJECT_ARG_OBJECT_TYPE);
            setWeight = ViewUiHandles.unreflect(selectorType, "setWeight", 2)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class, float.class));
            add = ViewUiHandles.unreflect(selectorType, "add", 3)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class, float.class, boolean.class));
        }
    }

    static final class DrawingResources {
        final Object dark, light, axis, mutedDark, mutedAxis, font, layer;
        final Font awtFont;
        final MirrorAxisImage.Host images;

        DrawingResources(ClassLoader loader) throws ReflectiveOperationException {
            var color = HostHandleBinder.publicConstructor(
                    HostClassCache.load(loader, CCOLOR_CLASS, false), int.class, int.class, int.class);
            dark = HostHandleBinder.newInstance(
                    color,
                    MirrorAxisColors.OUTLINE_DARK_RED,
                    MirrorAxisColors.OUTLINE_DARK_GREEN,
                    MirrorAxisColors.OUTLINE_DARK_BLUE);
            light = HostHandleBinder.newInstance(
                    color, MirrorAxisColors.LIGHT_RGB, MirrorAxisColors.LIGHT_RGB, MirrorAxisColors.LIGHT_RGB);
            axis = HostHandleBinder.newInstance(
                    color, MirrorAxisColors.AXIS_RED, MirrorAxisColors.AXIS_GREEN, MirrorAxisColors.AXIS_BLUE);
            mutedDark = HostHandleBinder.newInstance(
                    color,
                    MirrorAxisColors.MUTED_OUTLINE_DARK_RED,
                    MirrorAxisColors.MUTED_OUTLINE_DARK_GREEN,
                    MirrorAxisColors.MUTED_OUTLINE_DARK_BLUE);
            mutedAxis = HostHandleBinder.newInstance(
                    color,
                    MirrorAxisColors.MUTED_AXIS_RED,
                    MirrorAxisColors.MUTED_AXIS_GREEN,
                    MirrorAxisColors.MUTED_AXIS_BLUE);
            font = HostHandleBinder.newInstance(
                    HostHandleBinder.publicConstructor(HostClassCache.load(loader, CFONT_CLASS, false), int.class),
                    LABEL_FONT_CTOR_SIZE);
            awtFont = resolveAwtFont(font);
            layer = MirrorAxisImage.sortingLayer(loader);
            images = MirrorAxisImage.Host.tryResolve(loader);
        }

        private static Font resolveAwtFont(Object cfont) {
            try {
                Method getJFont = HostHandleBinder.publicMethod(cfont.getClass(), hostSymbol("cFont.getJFont"));
                if (HostHandleBinder.invokeMethod(getJFont, cfont) instanceof Font jfont) {
                    return jfont.deriveFont(LABEL_FONT_SIZE_PT);
                }
            } catch (ReflectiveOperationException ignored) {
                // Fall back to default sans-serif font when synthetic test fixtures omit getJFont.
            }
            return new Font(Font.SANS_SERIF, Font.PLAIN, (int) LABEL_FONT_SIZE_PT);
        }
    }

    static final class AngleLabelWidget {
        final BufferedImage image;
        final Graphics2D graphics;
        final MirrorAxisImage overlay;

        AngleLabelWidget(MirrorAxisImage.Host images, Object layer) throws Throwable {
            image = new BufferedImage(LABEL_IMAGE_WIDTH, LABEL_IMAGE_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            graphics = image.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            overlay = images.create(ANGLE_LABEL_ENTITY_NAME, image, layer, ORDER_LABEL_FILL);
        }

        void updateText(String text, Font font) throws Throwable {
            graphics.setComposite(AlphaComposite.Clear);
            graphics.fillRect(0, 0, LABEL_IMAGE_WIDTH, LABEL_IMAGE_HEIGHT);
            graphics.setComposite(AlphaComposite.SrcOver);
            graphics.setFont(font);
            graphics.setColor(LABEL_OUTLINE_COLOR);
            for (int side = 0; side < 4; side++) {
                int dx = side == 0 ? -1 : side == 1 ? 1 : 0;
                int dy = side == 2 ? -1 : side == 3 ? 1 : 0;
                graphics.drawString(text, LABEL_DRAW_X + dx, LABEL_DRAW_BASELINE_Y + dy);
            }
            graphics.setColor(LABEL_FILL_COLOR);
            graphics.drawString(text, LABEL_DRAW_X, LABEL_DRAW_BASELINE_Y);
            overlay.refreshTexture();
        }
    }
}
