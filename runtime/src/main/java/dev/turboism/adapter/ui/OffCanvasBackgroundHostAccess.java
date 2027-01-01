package dev.turboism.adapter.ui;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.awt.Color;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** Updates both Cubism's lazy background color and the material copies in existing views. */
public final class OffCanvasBackgroundHostAccess implements Consumer<Color> {

    private final Field background;
    private final Method appInstance;
    private final Method completePack;
    private final Method allViews;
    private final Method appearance;
    private final Method backgroundPanel;
    private final Method meshRenderer;
    private final Method material;
    private final Constructor<?> color;
    private final Method setColor;
    private final Method updateManager;
    private final Method repaintCanvas;

    /**
     * Binds the background contract only to an exact reviewed artifact and its defining loader.
     * Host classes are resolved without initialization; binding never constructs a scene.
     *
     * @param artifact the admitted Editor JAR
     * @param loader its defining class loader
     * @throws IOException if the artifact cannot be read
     * @throws ReflectiveOperationException if the reviewed member contract is unavailable
     */
    public OffCanvasBackgroundHostAccess(final Path artifact, final ClassLoader loader)
            throws IOException, ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        final VersionFacts facts = HOST_FACTS.requireForArtifact(HostArtifactDigestCache.cached(artifact));
        final Path source = artifact.toRealPath();
        final Class<?> colors = type(facts.binaryClassName(COLORS_HOLDER_ID), loader, source);
        background = HostHandleBinder.declaredField(colors, facts.value(LAZY_COLOR_FIELD_ID));
        if (!Modifier.isStatic(background.getModifiers())
                || !background.getType().getName().equals(KOTLIN_LAZY_CLASS)) {
            throw new IllegalArgumentException("Off-canvas lazy color contract changed");
        }
        final Class<?> app = type(facts.binaryClassName(APP_CONTROLLER_ID), loader, source);
        final Class<?> pack = type(facts.binaryClassName(COMPLETE_PACK_ID), loader, source);
        final Class<?> view = type(facts.binaryClassName(VIEW_CONTEXT_ID), loader, source);
        final Class<?> settings = type(appearanceSettingsClass(facts), loader, source);
        final Class<?> panel = type(facts.binaryClassName(MESH_ENTITY_ID), loader, source);
        final Class<?> renderer = type(facts.binaryClassName(MESH_RENDERER_ID), loader, source);
        final Class<?> rendererBase = type(facts.binaryClassName(RENDERER_BASE_ID), loader, source);
        final Class<?> nativeMaterial = type(facts.binaryClassName(MATERIAL_ID), loader, source);
        final Class<?> nativeColor = type(facts.binaryClassName(NATIVE_COLOR_ID), loader, source);
        final Class<?> updates = type(facts.binaryClassName(UPDATE_MANAGER_ID), loader, source);
        appInstance = HostHandleBinder.publicMethod(app, APP_INSTANCE_METHOD);
        completePack = HostHandleBinder.publicMethod(app, COMPLETE_PACK_METHOD);
        allViews = HostHandleBinder.publicMethod(pack, ALL_VIEWS_METHOD);
        appearance = HostHandleBinder.publicMethod(view, APPEARANCE_SETTING_METHOD);
        if (appearance.getReturnType() != settings) {
            throw new IllegalArgumentException("Off-canvas appearance settings contract changed");
        }
        backgroundPanel = HostHandleBinder.publicMethod(settings, facts.value(BACKGROUND_PANEL_METHOD_ID));
        meshRenderer = HostHandleBinder.publicMethod(panel, MESH_RENDERER_METHOD);
        material = HostHandleBinder.publicMethod(rendererBase, MATERIAL_METHOD);
        color = HostHandleBinder.publicConstructor(nativeColor, Color.class);
        setColor = materialColorSetter(facts.version(), nativeMaterial, nativeColor);
        updateManager = HostHandleBinder.publicMethod(pack, UPDATE_MANAGER_METHOD);
        repaintCanvas = HostHandleBinder.publicMethod(updates, REPAINT_CANVAS_METHOD, boolean.class);
        if (backgroundPanel.getReturnType() != panel || meshRenderer.getReturnType() != renderer) {
            throw new IllegalArgumentException("Off-canvas background panel contract changed");
        }
    }

    /** Synchronizes the color and all view materials, then requests a native canvas repaint. */
    @Override
    public void accept(final Color value) {
        Objects.requireNonNull(value, "value");
        try {
            updateCachedColor(background.get(null), value);
            final Object app = HostHandleBinder.invokeMethod(appInstance, null);
            if (app == null) {
                return;
            }
            final Object pack = HostHandleBinder.invokeMethod(completePack, app);
            if (pack == null) {
                return;
            }
            for (Object view : (List<?>) HostHandleBinder.invokeMethod(allViews, pack)) {
                updateAppearance(HostHandleBinder.invokeMethod(appearance, view), value);
            }
            HostHandleBinder.invokeMethod(repaintCanvas, HostHandleBinder.invokeMethod(updateManager, pack), true);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not refresh the off-canvas background", exception);
        }
    }

    static Method materialColorSetter(final String version, final Class<?> material, final Class<?> color)
            throws NoSuchMethodException {
        final List<Method> matches = java.util.Arrays.stream(material.getMethods())
                .filter(method -> method.getName().equals(SET_COLOR_METHOD))
                .filter(method -> method.getReturnType() == void.class)
                .filter(method -> !Modifier.isStatic(method.getModifiers()))
                .filter(method -> java.util.Arrays.equals(
                                method.getParameterTypes(), new Class<?>[] {String.class, color})
                        || java.util.Arrays.equals(
                                method.getParameterTypes(), new Class<?>[] {String.class, color, Integer.class}))
                .toList();
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one off-canvas material setColor contract for " + version);
        }
        return matches.get(0);
    }

    /** Copies the updated color into the view material instantiated during scene setup. */
    void updateAppearance(final Object settings, final Color value) throws ReflectiveOperationException {
        final Object panel = HostHandleBinder.invokeMethod(backgroundPanel, settings);
        final Object renderer = HostHandleBinder.invokeMethod(meshRenderer, panel);
        final Object target = HostHandleBinder.invokeMethod(material, renderer);
        if (target != null) {
            if (setColor.getParameterCount() == LAYERED_COLOR_ARITY) {
                HostHandleBinder.invokeMethod(
                        setColor, target, BASE_COLOR_UNIFORM, HostHandleBinder.newInstance(color, value), null);
            } else {
                HostHandleBinder.invokeMethod(
                        setColor, target, BASE_COLOR_UNIFORM, HostHandleBinder.newInstance(color, value));
            }
        }
    }

    static void updateCachedColor(final Object lazy, final Color value) throws ReflectiveOperationException {
        final Class<?> type = lazy.getClass();
        if (!type.getName().equals(SYNCHRONIZED_LAZY_CLASS)) {
            throw new IllegalArgumentException("Unexpected off-canvas color Lazy implementation");
        }
        final LazyHandles handles = LAZY_HANDLES.get(type).requireReady();
        try {
            final Object monitor = handles.lockGetter().invokeExact(lazy);
            synchronized (monitor) {
                if (!(handles.getValue().invokeExact(lazy) instanceof Color)) {
                    throw new IllegalArgumentException("Off-canvas Lazy did not resolve to a color");
                }
                handles.valueSetter().invokeExact(lazy, (Object) value);
            }
        } catch (IllegalArgumentException | ReflectiveOperationException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    private static final MethodType LAZY_GET_SHAPE = MethodType.methodType(Object.class, Object.class);
    private static final MethodType LAZY_SET_SHAPE = MethodType.methodType(void.class, Object.class, Object.class);

    private static final ReflectCaches.PerClassCache<LazyHandles> LAZY_HANDLES =
            ReflectCaches.perClass(OffCanvasBackgroundHostAccess::resolveLazyHandles);

    private static LazyHandles resolveLazyHandles(final Class<?> type) {
        try {
            final Field lock = HostHandleBinder.declaredField(type, LAZY_LOCK_FIELD);
            final Field cached = HostHandleBinder.declaredField(type, LAZY_VALUE_FIELD);
            if (cached.getType() != Object.class || !Modifier.isVolatile(cached.getModifiers())) {
                return LazyHandles.failed(
                        new IllegalArgumentException("Off-canvas color Lazy storage contract changed"));
            }
            final Method getValue = HostHandleBinder.publicMethod(type, LAZY_GETTER_METHOD);
            return LazyHandles.ready(
                    HostHandles.getter(lock, LAZY_GET_SHAPE),
                    HostHandles.setter(cached, LAZY_SET_SHAPE),
                    HostHandles.virtual(getValue, LAZY_GET_SHAPE));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return LazyHandles.failed(failure);
        }
    }

    private record LazyHandles(
            MethodHandle lockGetter, MethodHandle valueSetter, MethodHandle getValue, Throwable failure) {
        static LazyHandles ready(
                final MethodHandle lockGetter, final MethodHandle valueSetter, final MethodHandle getValue) {
            return new LazyHandles(lockGetter, valueSetter, getValue, null);
        }

        static LazyHandles failed(final Throwable failure) {
            return new LazyHandles(null, null, null, failure);
        }

        LazyHandles requireReady() throws ReflectiveOperationException {
            if (failure == null) {
                return this;
            }
            if (failure instanceof ReflectiveOperationException reflective) {
                throw reflective;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Could not initialize off-canvas Lazy handles", failure);
        }
    }

    private static Class<?> type(final String name, final ClassLoader loader, final Path artifact)
            throws ReflectiveOperationException, IOException {
        final Class<?> result = HostClassCache.load(loader, name, false);
        try {
            if (result.getClassLoader() != loader
                    || result.getProtectionDomain().getCodeSource() == null
                    || !Path.of(result.getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toURI())
                            .toRealPath()
                            .equals(artifact)) {
                throw new IllegalArgumentException("Off-canvas host source mismatch: " + name);
            }
        } catch (java.net.URISyntaxException exception) {
            throw new IllegalArgumentException("Invalid off-canvas host source", exception);
        }
        return result;
    }

    /** Reviewed table naming every host class and obfuscated member this accessor reads. */
    private static final String TABLE = "off-canvas-background";

    /** Table value naming the holder class of the static lazy background color. */
    private static final String COLORS_HOLDER_ID = "colorsHolder";

    /** Table value naming the field of {@link #COLORS_HOLDER_ID} that holds the lazy color. */
    private static final String LAZY_COLOR_FIELD_ID = "lazyColorField";

    /** Table value naming the application controller that owns the loaded pack. */
    private static final String APP_CONTROLLER_ID = "appController";

    /** Table value naming the pack that owns every view context. */
    private static final String COMPLETE_PACK_ID = "completePack";

    /** Table value naming the view context that publishes the appearance settings. */
    private static final String VIEW_CONTEXT_ID = "viewContext";

    /** Table value naming the package every reviewed appearance settings class lives in. */
    private static final String APPEARANCE_PACKAGE_ID = "appearanceSettingsPackage";

    /** Table value naming the inner-class suffix of an appearance settings class. */
    private static final String APPEARANCE_SUFFIX_ID = "appearanceSettingsSuffix";

    /** Table value naming the method of an appearance settings class that returns its panel. */
    private static final String BACKGROUND_PANEL_METHOD_ID = "backgroundPanelMethod";

    /** Table value naming the mesh entity that carries the background panel. */
    private static final String MESH_ENTITY_ID = "meshEntity";

    /** Table value naming the renderer of that mesh entity. */
    private static final String MESH_RENDERER_ID = "meshRenderer";

    /** Table value naming the renderer base class that publishes the material getter. */
    private static final String RENDERER_BASE_ID = "rendererBase";

    /** Table value naming the native material that carries the background color copy. */
    private static final String MATERIAL_ID = "material";

    /** Table value naming the native color type the material setter expects. */
    private static final String NATIVE_COLOR_ID = "nativeColor";

    /** Table value naming the update manager that repaints the native canvas. */
    private static final String UPDATE_MANAGER_ID = "updateManager";

    /** Table value naming the dark-theme setup class that registers host custom defaults. */
    private static final String DARK_THEME_SETUP_OWNER_ID = "darkThemeSetupOwner";

    /** Table value naming the light-theme setup class that registers host custom defaults. */
    private static final String LIGHT_THEME_SETUP_OWNER_ID = "lightThemeSetupOwner";

    /** Table value naming the static setup method signalling host defaults readiness. */
    private static final String DEFAULTS_READY_METHOD_ID = "defaultsReadyMethod";

    /** Table value naming the JVM descriptor of the static setup method. */
    private static final String DEFAULTS_READY_DESCRIPTOR_ID = "defaultsReadyDescriptor";

    /** JVM internal package separator inside a reviewed class name. */
    private static final char INTERNAL_SEPARATOR = '/';

    /** Package separator a class loader resolves. */
    private static final char BINARY_SEPARATOR = '.';

    /** Kotlin Lazy interface name backing the static host background color. */
    private static final String KOTLIN_LAZY_CLASS = "kotlin.Lazy";

    /** Kotlin synchronized Lazy implementation whose volatile slot holds the cached color. */
    private static final String SYNCHRONIZED_LAZY_CLASS = "kotlin.SynchronizedLazyImpl";

    /** Monitor field inside {@link #SYNCHRONIZED_LAZY_CLASS} serializing initialization and updates. */
    private static final String LAZY_LOCK_FIELD = "lock";

    /** Volatile storage field inside {@link #SYNCHRONIZED_LAZY_CLASS}. */
    private static final String LAZY_VALUE_FIELD = "_value";

    /** Getter on {@link #SYNCHRONIZED_LAZY_CLASS} forcing initial evaluation before replacement. */
    private static final String LAZY_GETTER_METHOD = "getValue";

    /** Static accessor on the application controller returning the active singleton. */
    private static final String APP_INSTANCE_METHOD = hostSymbol("appCtrl.accessGetInstanceCp");

    /** Accessor on the application controller returning the loaded pack. */
    private static final String COMPLETE_PACK_METHOD = hostSymbol("meshGeneratorExtension.getCompletePack");

    /** Accessor on the loaded pack returning all view contexts. */
    private static final String ALL_VIEWS_METHOD = hostSymbol("cEAppCtrl.getAllViewContext");

    /** Accessor on a view context returning its appearance settings. */
    private static final String APPEARANCE_SETTING_METHOD = hostSymbol("cEViewContext.getAppearanceSetting");

    /** Accessor on a mesh entity returning its mesh renderer. */
    private static final String MESH_RENDERER_METHOD = hostSymbol("gSimpleMeshEntity.getMeshRenderer");

    /** Accessor on a renderer base returning its native material. */
    private static final String MATERIAL_METHOD = hostSymbol("aGRenderer.getMaterial");

    /** Accessor on the loaded pack returning its update manager. */
    private static final String UPDATE_MANAGER_METHOD = hostSymbol("cEAppCtrl.getUpdateManager");

    /** Method on the update manager scheduling a native canvas repaint. */
    private static final String REPAINT_CANVAS_METHOD = hostSymbol("modelingGuide.repaintMethod");

    /** Material setter name updating shader color uniforms. */
    private static final String SET_COLOR_METHOD = "setColor";

    /** Shader uniform name holding the off-canvas background color. */
    private static final String BASE_COLOR_UNIFORM = "baseColor";

    /** Parameter count of the layered material color setter overload. */
    private static final int LAYERED_COLOR_ARITY = 3;

    /**
     * Host facts of every reviewed generation the runtime admits.
     *
     * <p>Binding runs once, so a table edit that drops a class or a named member stops the first
     * scene appearance read instead of failing silently on some later build.</p>
     */
    private static final CubismVersionAdapter<VersionFacts> HOST_FACTS =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, Function.identity());

    /**
     * One reviewed host method target whose completion signals that Cubism's FlatLaf custom
     * defaults (including {@code CubismCommon.gl.viewArea.background}) have been registered.
     *
     * @param ownerInternalName JVM internal name of the host theme class
     * @param methodName static setup method name
     * @param methodDescriptor JVM method descriptor
     */
    public record DefaultsReadyHookTarget(String ownerInternalName, String methodName, String methodDescriptor) {
        /**
         * Validates that all target coordinates are non-null.
         *
         * @param ownerInternalName JVM internal name of the host theme class
         * @param methodName static setup method name
         * @param methodDescriptor JVM method descriptor
         */
        public DefaultsReadyHookTarget {
            Objects.requireNonNull(ownerInternalName, "ownerInternalName");
            Objects.requireNonNull(methodName, "methodName");
            Objects.requireNonNull(methodDescriptor, "methodDescriptor");
        }
    }

    /**
     * Returns the JSON-externalized host defaults-ready hook targets for a reviewed Cubism version.
     *
     * @param cubismVersion an exact reviewed Cubism version string
     * @return immutable list of host defaults-ready hook targets
     */
    public static List<DefaultsReadyHookTarget> defaultsReadyTargets(final String cubismVersion) {
        final VersionFacts facts = HOST_FACTS.requireForVersion(cubismVersion);
        final String method = facts.value(DEFAULTS_READY_METHOD_ID);
        final String descriptor = facts.value(DEFAULTS_READY_DESCRIPTOR_ID);
        return List.of(
                new DefaultsReadyHookTarget(facts.value(DARK_THEME_SETUP_OWNER_ID), method, descriptor),
                new DefaultsReadyHookTarget(facts.value(LIGHT_THEME_SETUP_OWNER_ID), method, descriptor));
    }

    /**
     * Returns the appearance settings class of a reviewed generation.
     *
     * <p>The table states the package and the inner-class suffix, and the generation's class scope
     * names the obfuscated owner. The reviewed pins and this lookup therefore cannot disagree.</p>
     *
     * @param cubismVersion an exact reviewed Cubism version string
     * @return the binary name of the generation's appearance settings class
     */
    static String appearanceClass(final String cubismVersion) {
        return appearanceSettingsClass(HOST_FACTS.requireForVersion(cubismVersion));
    }

    private static String appearanceSettingsClass(final VersionFacts facts) {
        final String packagePrefix = facts.value(APPEARANCE_PACKAGE_ID);
        final String suffix = facts.value(APPEARANCE_SUFFIX_ID);
        final List<String> matches = facts.classes().stream()
                .filter(name -> name.startsWith(packagePrefix) && name.endsWith(suffix))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalStateException("Off-canvas appearance settings contract changed for " + facts.version());
        }
        return matches.get(0).replace(INTERNAL_SEPARATOR, BINARY_SEPARATOR);
    }
}
