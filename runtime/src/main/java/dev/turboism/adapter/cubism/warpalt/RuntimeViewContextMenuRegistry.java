package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runtime implementation of the canvas-top GL strip state button surface.
 *
 * <p>Target: the GL-drawn view context strip ({@code a.b} through 5.3.03,
 * {@code b.b} on 5.3.04), supplied by the reviewed per-version hook. The strip's H group
 * only accepts {@code GToggleIconButtonEntity}, so the contributed control is a
 * SINGLE icon toggle button whose icon set cycles through the three user-provided
 * state images (off / vertical / horizontal). Each click destroys the current
 * button entity and recreates it with the next state's icon, so the strip
 * re-layout picks up the new icon automatically. The host factory
 * {@code a(b, String, CFont, GRectF, Z, Z, q, int, Object)} is reused for
 * construction to guarantee native hover/selected/pressed appearances.</p>
 */
public final class RuntimeViewContextMenuRegistry implements ViewContextMenuRegistry {

    private static final RuntimeViewContextMenuRegistry INSTANCE = new RuntimeViewContextMenuRegistry();

    private static final String BINDING_TABLE = "view-context-menu-registry";
    private static final int FACTORY_DEFAULT_MASK = 30;
    private static final String INVOKE_METHOD = "invoke";
    private static final String SET_BUTTON_ENABLED_METHOD = hostSymbol("aGButtonEntity.setButtonEnabled");
    private static final String SET_ENABLED_METHOD = "setEnabled";
    private static final String GET_PARENT_ENTITY_METHOD = hostSymbol("gEntity.getParentEntity");
    private static final String GET_CHILDREN_METHOD = hostSymbol("gEntity.getChildren");
    private static final String REMOVE_METHOD = "remove";
    private static final String DISPOSE_METHOD = "dispose";
    private static final String GROUP_FIELD_LEGACY = hostSymbol("groupFieldLegacy");
    private static final String GROUP_FIELD_CURRENT = hostSymbol("groupFieldCurrent");
    private static final String WARP_ALT_CONTRIBUTION_ID = "warp-deformer-alt-symmetry.axis";
    private static final String WARP_ALT_ENTITY_PREFIX = "warpAltMirrorAxis";
    private static final String ARTMESH_MIRROR_CONTRIBUTION_ID = "artmesh-mirror.toggle";
    private static final String ARTMESH_MIRROR_ENTITY_PREFIX = "artMeshMirrorToggle";
    private static final String LOG_CATEGORY = "warp-alt-mirror";
    private static final float DEFAULT_BUTTON_WIDTH = 40f;
    private static final float DEFAULT_BUTTON_HEIGHT = 24f;
    private static final float DEFAULT_BOUNDS_SCALE = 1.0f;
    private static final int APPEND_CHILD_INDEX = -1;
    private static final Color HOVER_PLATE_COLOR = new Color(128, 128, 128, 32);
    private static final Color PRESSED_PLATE_COLOR = new Color(128, 128, 128, 64);
    private static final Comparator<OrderedContribution> CONTRIBUTION_ORDER = Comparator.comparingInt(
                    OrderedContribution::order)
            .thenComparing(item -> item.contribution().contributionId());

    private static final MethodHandles.Lookup PUBLIC_LOOKUP = MethodHandles.publicLookup();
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

    private static final ReflectCaches.PerClassLoaderCache<StripHostHandles> HOST_HANDLES =
            ReflectCaches.perClassLoader(RuntimeViewContextMenuRegistry::resolveHostHandles);

    private record StripHostHandles(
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
            MethodHandle entitiesRemove) {}

    private static StripHostHandles resolveHostHandles(final ClassLoader loader) {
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

    private static ReflectiveOperationException asReflective(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof ReflectiveOperationException reflective) {
            return reflective;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new InvocationTargetException(failure);
    }

    private final Object lock = new Object();
    private final Map<String, ContributionSpec> contributions = new LinkedHashMap<>();
    private final Map<String, Integer> pendingStates = new HashMap<>();
    private final List<StripSlot> stripSlots = new ArrayList<>();

    private record ContributionSpec(
            ViewContextMenuRegistry.StateButtonContribution contribution, int order, int currentState) {}

    /** Registration metadata is kept outside the SDK's stable four-field record. */
    record OrderedContribution(ViewContextMenuRegistry.StateButtonContribution contribution, int order) {}

    /** Button plus the self-built per-state icon entities mounted inside it. */
    private record BuiltButton(Object button, Map<Integer, Object> stateEntities) {}

    private static final class StripSlot {
        final WeakReference<Object> stripRef;
        final Map<String, BuiltButton> buttons = new LinkedHashMap<>();

        StripSlot(final Object stripInstance) {
            this.stripRef = new WeakReference<>(stripInstance);
        }
    }

    /** @return the process-wide registry the injected bridge calls mount through */
    public static RuntimeViewContextMenuRegistry getInstance() {
        return INSTANCE;
    }

    RuntimeViewContextMenuRegistry() {}

    /**
     * Injected at the head of the strip's mount routine with the strip instance.
     * Mounts all registered contributions on {@code stripInstance} without detaching
     * buttons from other concurrently open document strips.
     *
     * @param stripInstance the strip instance
     */
    public void mount(final Object stripInstance) {
        final int mountedCount;
        synchronized (lock) {
            if (stripInstance == null) return;
            final StripSlot slot = findOrCreateStripSlot(stripInstance);
            mountedCount = mountMissingContributions(slot, stripInstance);
        }
        diagnostic("STRIP_MOUNTED instance="
                + Integer.toHexString(System.identityHashCode(this))
                + " strip="
                + Integer.toHexString(System.identityHashCode(stripInstance))
                + (mountedCount > 0 ? " remounted=" + mountedCount : ""));
    }

    @Override
    public Registration contributeStateButtons(final ViewContextMenuRegistry.StateButtonContribution contribution) {
        return contributeStateButtons(contribution, 0);
    }

    @Override
    public Registration contributeStateButtons(
            final ViewContextMenuRegistry.StateButtonContribution contribution, final int order) {
        Objects.requireNonNull(contribution, "contribution");
        final String id = contribution.contributionId();
        synchronized (lock) {
            final int requestedState = pendingStates.getOrDefault(id, contribution.initialState());
            final int initialState = resolveState(contribution, requestedState);
            pendingStates.remove(id);
            final ContributionSpec spec = new ContributionSpec(contribution, order, initialState);
            contributions.put(id, spec);
            pruneDeadStripSlots();
            for (final StripSlot slot : stripSlots) {
                final Object stripInstance = slot.stripRef.get();
                if (stripInstance != null) {
                    buildAndMountOnStrip(slot, stripInstance, spec);
                }
            }
        }
        return () -> {
            synchronized (lock) {
                pendingStates.remove(id);
                contributions.remove(id);
                pruneDeadStripSlots();
                for (final StripSlot slot : stripSlots) {
                    final Object stripInstance = slot.stripRef.get();
                    final BuiltButton existing = slot.buttons.remove(id);
                    if (existing != null) {
                        if (stripInstance != null) {
                            try {
                                removeFromGroup(stripInstance, existing.button());
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                // Teardown continues even when the host strip was already disposed.
                            }
                        }
                        removeButton(stripInstance, existing.button());
                    }
                }
            }
        };
    }

    private StripSlot findOrCreateStripSlot(final Object stripInstance) {
        pruneDeadStripSlots();
        for (final StripSlot slot : stripSlots) {
            if (slot.stripRef.get() == stripInstance) {
                return slot;
            }
        }
        final StripSlot created = new StripSlot(stripInstance);
        stripSlots.add(created);
        return created;
    }

    private void pruneDeadStripSlots() {
        stripSlots.removeIf(slot -> slot.stripRef.get() == null);
    }

    private int mountMissingContributions(final StripSlot slot, final Object stripInstance) {
        if (contributions.isEmpty()) {
            return 0;
        }
        final List<ContributionSpec> missing = new ArrayList<>();
        for (final ContributionSpec spec : contributions.values()) {
            final BuiltButton existing = slot.buttons.get(spec.contribution().contributionId());
            if (existing == null || indexOfInGroup(stripInstance, existing.button()) < 0) {
                missing.add(spec);
            }
        }
        if (missing.isEmpty()) {
            return 0;
        }
        missing.sort(Comparator.comparing(
                spec -> new OrderedContribution(spec.contribution(), spec.order()), CONTRIBUTION_ORDER));
        int mounted = 0;
        for (final ContributionSpec spec : missing) {
            final String id = spec.contribution().contributionId();
            final BuiltButton stale = slot.buttons.remove(id);
            if (stale != null) {
                try {
                    removeFromGroup(stripInstance, stale.button());
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    // Ignore stale strip removal failures before remounting on the current strip.
                }
                removeButton(stripInstance, stale.button());
            }
            buildAndMountOnStrip(slot, stripInstance, spec);
            if (slot.buttons.containsKey(id)) {
                mounted++;
            }
        }
        return mounted;
    }

    private static int resolveState(
            final ViewContextMenuRegistry.StateButtonContribution contribution, final int requestedState) {
        if (contribution.stateIcons().containsKey(requestedState)) {
            return requestedState;
        }
        if (contribution.stateIcons().containsKey(contribution.initialState())) {
            return contribution.initialState();
        }
        return contribution.stateIcons().keySet().iterator().next();
    }

    private void buildAndMountOnStrip(final StripSlot slot, final Object stripInstance, final ContributionSpec spec) {
        final ViewContextMenuRegistry.StateButtonContribution contribution = spec.contribution();
        try {
            final BuiltButton existing = slot.buttons.remove(contribution.contributionId());
            if (existing != null) {
                removeFromGroup(stripInstance, existing.button());
                removeButton(stripInstance, existing.button());
            }
            final int state = resolveState(contribution, spec.currentState());
            final UiRasterImage iconImage = contribution.stateIcons().get(state);
            final int targetIndex = insertionIndexFor(slot, stripInstance, contribution, spec.order());
            final BuiltButton built = createButton(stripInstance, contribution, iconImage, state);
            insertIntoGroup(stripInstance, built.button(), targetIndex);
            slot.buttons.put(contribution.contributionId(), built);
            applyInitialState(built.button(), built.stateEntities(), state);
            diagnostic("BUTTON_MOUNTED id=" + contribution.contributionId()
                    + " state=" + state
                    + " entities=" + built.stateEntities().size());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            final String phase = failure instanceof PhaseTagged tagged ? tagged.phase : "UNKNOWN";
            diagnostic("BUTTON_MOUNT_FAILED phase=" + phase + " reason="
                    + failure.getClass().getName() + ": " + failure.getMessage());
        }
    }

    static String entityNameFor(final String contributionId, final int state) {
        if (WARP_ALT_CONTRIBUTION_ID.equals(contributionId)) {
            return WARP_ALT_ENTITY_PREFIX + state;
        }
        if (ARTMESH_MIRROR_CONTRIBUTION_ID.equals(contributionId)) {
            return ARTMESH_MIRROR_ENTITY_PREFIX + state;
        }
        final StringBuilder sb = new StringBuilder();
        boolean cap = false;
        for (int i = 0; i < contributionId.length(); i++) {
            final char ch = contributionId.charAt(i);
            if (!Character.isLetterOrDigit(ch)) {
                cap = true;
            } else {
                sb.append(cap ? Character.toUpperCase(ch) : ch);
                cap = false;
            }
        }
        return sb.append(state).toString();
    }

    /** Replicates the host's own lock-button construction with a plugin-provided icon. */
    private BuiltButton createButton(
            final Object stripInstance,
            final ViewContextMenuRegistry.StateButtonContribution contribution,
            final UiRasterImage iconImage,
            final int state)
            throws ReflectiveOperationException {
        final StripHostHandles handles =
                HOST_HANDLES.get(stripInstance.getClass().getClassLoader());
        if (handles.stripButtonFactory() == null) {
            throw new IllegalStateException("strip button factory not found");
        }
        final Object iconSet =
                iconSetFor(rasterImage(contribution.stateIcons().getOrDefault(state, iconImage)), handles);
        final Object button;
        try {
            button = handles.stripButtonFactory()
                    .invokeExact(
                            stripInstance,
                            entityNameFor(contribution.contributionId(), state),
                            (Object) null,
                            (Object) null,
                            false,
                            false,
                            iconSet,
                            FACTORY_DEFAULT_MASK,
                            (Object) null);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }

        setOnAction(button, contribution, state, handles);
        return new BuiltButton(button, Map.of());
    }

    static BufferedImage rasterImage(final UiRasterImage source) {
        final BufferedImage image = new BufferedImage(source.width(), source.height(), BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, source.width(), source.height(), source.argb(), 0, source.width());
        return image;
    }

    /**
     * Assembles the seven-slot icon set for the CURRENT state glyph — every
     * slot carries the same glyph, so whichever entity the host's
     * {@code updateAppearance()} enables, the displayed icon matches the
     * armed axis. The button is rebuilt on each state change (see
     * {@link #updateButtonState}) because the baked {@code GImageEntity}
     * images cannot be swapped in place.
     *
     * <p>Keep the strip visible through the icon: normal/selected slots have
     * no background, while hover/pressed slots use translucent neutral feedback.
     * No theme color is baked into the resources, so changing themes also works
     * without rebuilding these GL images.</p>
     */
    private static Object iconSetFor(final BufferedImage glyph, final StripHostHandles handles)
            throws ReflectiveOperationException {
        final MethodHandle resourceCtor = handles.newImageResource();
        final MethodHandle iconSetCtor = handles.newIconSet();
        if (resourceCtor == null || iconSetCtor == null) {
            throw new IllegalStateException("icon set constructor not found");
        }
        try {
            final Object normal = resourceCtor.invokeExact(glyph, true);
            final Object selected = resourceCtor.invokeExact(glyph, true);
            final Object rollover = resourceCtor.invokeExact(plateImage(glyph, HOVER_PLATE_COLOR), true);
            final Object pressed = resourceCtor.invokeExact(plateImage(glyph, PRESSED_PLATE_COLOR), true);
            final Object disabled = resourceCtor.invokeExact(glyph, true);
            final Object selRollover = resourceCtor.invokeExact(plateImage(glyph, HOVER_PLATE_COLOR), true);
            final Object selPressed = resourceCtor.invokeExact(plateImage(glyph, PRESSED_PLATE_COLOR), true);
            return iconSetCtor.invokeExact(normal, selected, rollover, pressed, disabled, selRollover, selPressed);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    /** Composites translucent interaction feedback behind the state glyph. */
    private static BufferedImage plateImage(final BufferedImage glyph, final Color plate) {
        final BufferedImage image = new BufferedImage(glyph.getWidth(), glyph.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = image.createGraphics();
        try {
            g.setColor(plate);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.drawImage(glyph, 0, 0, null);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void setOnAction(
            final Object button,
            final ViewContextMenuRegistry.StateButtonContribution contribution,
            final int state,
            final StripHostHandles handles)
            throws ReflectiveOperationException {
        final Class<?> function3 = handles.function3Class();
        final MethodHandle setOnAction = handles.buttonSetOnAction();
        if (function3 == null || setOnAction == null) {
            throw new IllegalStateException("button setOnAction binding not found");
        }
        final Object handler = Proxy.newProxyInstance(
                function3.getClassLoader(), new Class<?>[] {function3}, (proxy, method, args) -> {
                    if (!method.getName().equals(INVOKE_METHOD)) return null;
                    try {
                        contribution.onClick().accept(state);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        final StringBuilder sb = new StringBuilder();
                        for (Throwable c = failure; c != null; c = c.getCause()) {
                            if (sb.length() > 0) sb.append(" <- ");
                            sb.append(c.getClass().getName()).append(": ").append(c.getMessage());
                            for (final StackTraceElement st : c.getStackTrace()) {
                                if (st.getClassName().contains("turboism")
                                        || st.getClassName().contains("plugin")) {
                                    sb.append(" at ")
                                            .append(st.getClassName())
                                            .append(".")
                                            .append(st.getMethodName())
                                            .append(":")
                                            .append(st.getLineNumber());
                                    break;
                                }
                            }
                        }
                        diagnostic("CLICK_FAILED chain=" + sb);
                    }
                    return null;
                });
        try {
            setOnAction.invokeExact(button, handler);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    /**
     * Applies the initial state visuals while keeping the toggle enabled in every state.
     * The selected flag chooses between Normal (off) and Selected (armed) slots.
     */
    private static void applyInitialState(
            final Object button, final Map<Integer, Object> stateEntities, final int state)
            throws ReflectiveOperationException {
        final StripHostHandles handles = HOST_HANDLES.get(button.getClass().getClassLoader());
        try {
            if (handles.buttonSetButtonEnabled() != null) {
                handles.buttonSetButtonEnabled().invokeExact(button, true);
            }
            if (handles.buttonSetButtonSelected() != null) {
                handles.buttonSetButtonSelected().invokeExact(button, state != 0);
            }
            final Object entity = stateEntities.get(state);
            if (entity != null && handles.buttonSetSelected() != null) {
                handles.buttonSetSelected().invokeExact(button, entity);
            }
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    static Field groupField(final Class<?> stripClass) throws NoSuchFieldException {
        Field fieldH = null;
        for (final Field field : stripClass.getFields()) {
            if (GROUP_FIELD_LEGACY.equals(field.getName()) && List.class.isAssignableFrom(field.getType())) {
                return field;
            }
            if (GROUP_FIELD_CURRENT.equals(field.getName())) {
                fieldH = field;
            }
        }
        if (fieldH != null) {
            return fieldH;
        }
        throw new NoSuchFieldException(stripClass.getName() + "#" + GROUP_FIELD_CURRENT);
    }

    private static String groupFieldName(final Class<?> stripClass) {
        for (final Field field : stripClass.getFields()) {
            if (GROUP_FIELD_LEGACY.equals(field.getName()) && List.class.isAssignableFrom(field.getType())) {
                return GROUP_FIELD_LEGACY;
            }
        }
        return GROUP_FIELD_CURRENT;
    }

    private static Object readGroupField(final Object stripInstance) throws ReflectiveOperationException {
        final Class<?> stripClass = stripInstance.getClass();
        final StripHostHandles handles = HOST_HANDLES.get(stripClass.getClassLoader());
        if (handles.stripClass() != null
                && handles.stripClass().isAssignableFrom(stripClass)
                && handles.stripGroupList() != null) {
            try {
                return handles.stripGroupList().invokeExact(stripInstance);
            } catch (Throwable failure) {
                throw asReflective(failure);
            }
        }
        final Field field = groupField(stripClass);
        try {
            final MethodHandle getter = PUBLIC_LOOKUP
                    .findGetter(stripClass, field.getName(), field.getType())
                    .asType(OBJ_TO_OBJ);
            return getter.invokeExact(stripInstance);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    static int indexOfInGroup(final Object stripInstance, final Object button) {
        if (stripInstance == null || button == null) return -1;
        try {
            final Object group = readGroupField(stripInstance);
            if (group instanceof List<?> list) {
                return list.indexOf(button);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Treat an unreadable strip group as unmounted so remount recovers cleanly.
        }
        return -1;
    }

    /**
     * Resolves the deterministic seat for a contribution among the buttons
     * already mounted. Native entries stay before the contributed cluster; the
     * contributed buttons are ordered by {@code order} and then id, never by
     * the order in which plugins registered them.
     */
    private int insertionIndexFor(
            final StripSlot slot,
            final Object stripInstance,
            final ViewContextMenuRegistry.StateButtonContribution requested,
            final int order)
            throws ReflectiveOperationException {
        final List<Object> mounted = new ArrayList<>(slot.buttons.size());
        final List<OrderedContribution> existing = new ArrayList<>(slot.buttons.size());
        for (final Map.Entry<String, BuiltButton> entry : slot.buttons.entrySet()) {
            final ContributionSpec spec = contributions.get(entry.getKey());
            if (spec != null) {
                mounted.add(entry.getValue().button());
                existing.add(new OrderedContribution(spec.contribution(), spec.order()));
            }
        }
        return insertionIndex(groupList(stripInstance), mounted, existing, new OrderedContribution(requested, order));
    }

    static int insertionIndex(
            final List<?> group,
            final List<?> mountedButtons,
            final List<OrderedContribution> existingContributions,
            final OrderedContribution requested) {
        int firstContributed = group.size();
        for (final Object button : mountedButtons) {
            final int index = group.indexOf(button);
            if (index >= 0) {
                firstContributed = Math.min(firstContributed, index);
            }
        }
        int rank = 0;
        for (final OrderedContribution existing : existingContributions) {
            if (CONTRIBUTION_ORDER.compare(existing, requested) < 0) {
                rank++;
            }
        }
        return Math.min(firstContributed + rank, group.size());
    }

    // instanceof List<?> verifies the strip group field before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    static List<Object> groupList(final Object stripInstance) throws ReflectiveOperationException {
        final Object group = readGroupField(stripInstance);
        if (!(group instanceof List<?> list)) {
            throw new IllegalStateException("strip group is not a list");
        }
        return (List<Object>) list;
    }

    /**
     * Inserts the contributed button into the strip's left tool cluster (group
     * E on 5.0–5.2, group H on 5.3+), after the native entries and at the
     * deterministic slot owned by its contribution order. Disassembly-verified
     * order on the reviewed artifacts: H=[Sep,l,Sep,j,Sep,k,Sep,q,Sep,(m),Sep,n,Sep,r,F]
     * laid out left-flow, followed by I, a divider, J and the right-aligned
     * K view cluster (▼). Contributed buttons are seated between F and the
     * o/I segment, before the divider.
     */
    static void insertIntoGroup(final Object stripInstance, final Object button, final int preferIndex)
            throws ReflectiveOperationException {
        final String groupName = groupFieldName(stripInstance.getClass());
        final List<Object> target = groupList(stripInstance);
        if (target.contains(button)) return;
        if (preferIndex >= 0 && preferIndex <= target.size()) {
            target.add(preferIndex, button);
            diagnostic("BUTTON_INSERTED group=" + groupName + " index=" + preferIndex + " preferIndex=" + preferIndex);
        } else {
            target.add(target.size(), button);
            diagnostic("BUTTON_INSERTED group=" + groupName + " index=" + target.size() + " after=leftClusterEnd(F)");
        }
        reparentToStrip(stripInstance, button);
        ensureRect(button);
    }

    /** Removes the button from the strip's left-cluster group list. */
    static void removeFromGroup(final Object stripInstance, final Object button) throws ReflectiveOperationException {
        if (stripInstance == null || button == null) return;
        final Object group = readGroupField(stripInstance);
        if (group instanceof List<?> list) {
            list.remove(button);
        }
    }

    /**
     * Adds the button to the strip's scene-graph object children, mirroring
     * the host's own {@code sceneGraph.getObjectsOnComponent().getChildren().add}
     * reparent pass. The host appends members ({@code Entities.add} defaults
     * index to {@code -1} → {@code addOrInsertAt} appends), so the button is
     * appended too — inserting at index 0 would seat it under the strip's
     * background pane in draw order and render it invisible.
     */
    private static void reparentToStrip(final Object stripInstance, final Object button)
            throws ReflectiveOperationException {
        final StripHostHandles handles =
                HOST_HANDLES.get(stripInstance.getClass().getClassLoader());
        final Object sceneGraph = sceneGraphOf(stripInstance);
        try {
            final Object objects = handles.sceneGraphGetObjectsOnComponent().invokeExact(sceneGraph);
            final Object children = handles.entityGetChildren().invokeExact(objects);
            final Object list = handles.entitiesGetList().invokeExact(children);
            if (list instanceof List<?> entities && entities.contains(button)) {
                diagnostic("BUTTON_REPARENT_SKIP childIndex=" + entities.indexOf(button));
                return;
            }
            handles.entitiesAdd().invokeExact(children, button, APPEND_CHILD_INDEX);
            final Object after = handles.entitiesGetList().invokeExact(children);
            diagnostic("BUTTON_REPARENTED childIndex="
                    + (after instanceof List<?> entities ? entities.indexOf(button) : -1));
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    /**
     * Resolves the strip's scene graph. The accessor is the strip's unique no-arg
     * method returning {@code GSceneGraph}: named {@code d()} on reviewed 5.2.03
     * and {@code e()} on reviewed 5.3.x, so it is matched by return type rather
     * than by a version-specific name.
     */
    static Object sceneGraphOf(final Object stripInstance) throws ReflectiveOperationException {
        final Class<?> stripClass = stripInstance.getClass();
        final StripHostHandles handles = HOST_HANDLES.get(stripClass.getClassLoader());
        if (handles.stripClass() != null
                && handles.stripClass().isAssignableFrom(stripClass)
                && handles.stripSceneGraph() != null) {
            try {
                return handles.stripSceneGraph().invokeExact(stripInstance);
            } catch (Throwable failure) {
                throw asReflective(failure);
            }
        }
        final Class<?> sceneGraphClass = handles.sceneGraphClass();
        if (sceneGraphClass == null) {
            throw new IllegalStateException("strip scene-graph type not found");
        }
        Method accessor = null;
        for (final Method method : stripClass.getMethods()) {
            if (method.getParameterCount() == 0 && method.getReturnType() == sceneGraphClass) {
                if (accessor != null) {
                    throw new IllegalStateException("strip scene-graph accessor is ambiguous");
                }
                accessor = method;
            }
        }
        if (accessor == null) {
            throw new IllegalStateException("strip scene-graph accessor not found");
        }
        try {
            return PUBLIC_LOOKUP.unreflect(accessor).asType(OBJ_TO_OBJ).invokeExact(stripInstance);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    /**
     * Guarantees a non-empty rect so {@code a(N)}'s per-pass layout reads a
     * real width from {@code getRectOnComponent()} instead of a null or
     * zero-size rect (the factory is invoked with a null rect argument).
     */
    private static void ensureRect(final Object button) throws ReflectiveOperationException {
        final StripHostHandles handles = HOST_HANDLES.get(button.getClass().getClassLoader());
        final Object rect = rectOf(button, handles);
        if (rect == null || width(rect, handles) <= 0f || height(rect, handles) <= 0f) {
            setBoundsOnComponent(
                    button, newRect(0f, 0f, DEFAULT_BUTTON_WIDTH, DEFAULT_BUTTON_HEIGHT, handles), handles);
            diagnostic("BUTTON_RECT_DEFAULTED 40x24");
        }
    }

    private static Object rectOf(final Object entity, final StripHostHandles handles) {
        if (handles.buttonGetRectOnComponent() == null) {
            return null;
        }
        try {
            return handles.buttonGetRectOnComponent().invokeExact(entity);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Object newRect(
            final float x, final float y, final float w, final float h, final StripHostHandles handles)
            throws ReflectiveOperationException {
        try {
            return handles.newRectF().invokeExact(x, y, w, h);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    private static void setBoundsOnComponent(final Object entity, final Object rect, final StripHostHandles handles)
            throws ReflectiveOperationException {
        try {
            handles.buttonSetBoundsOnComponent().invokeExact(entity, rect, DEFAULT_BOUNDS_SCALE);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    private static float width(final Object rect, final StripHostHandles handles) throws ReflectiveOperationException {
        try {
            return (float) handles.rectGetWidth().invokeExact(rect);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    private static float height(final Object rect, final StripHostHandles handles) throws ReflectiveOperationException {
        try {
            return (float) handles.rectGetHeight().invokeExact(rect);
        } catch (Throwable failure) {
            throw asReflective(failure);
        }
    }

    static void removeButton(final Object stripInstance, final Object button) {
        if (button == null) return;
        try {
            final StripHostHandles handles = HOST_HANDLES.get(button.getClass().getClassLoader());
            final boolean isHostEntity =
                    handles.entityClass() != null && handles.entityClass().isInstance(button);
            final boolean isHostButton = handles.buttonBaseClass() != null
                    && handles.buttonBaseClass().isInstance(button);
            try {
                if (isHostButton && handles.buttonSetButtonEnabled() != null) {
                    handles.buttonSetButtonEnabled().invokeExact(button, false);
                } else {
                    invokePublicVoidBool(button, SET_BUTTON_ENABLED_METHOD, false);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort disable before detaching from the scene graph.
            }
            try {
                if (isHostEntity && handles.entitySetEnabled() != null) {
                    handles.entitySetEnabled().invokeExact(button, false);
                } else {
                    invokePublicVoidBool(button, SET_ENABLED_METHOD, false);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort disable before detaching from the scene graph.
            }

            Object children = null;
            try {
                final Object parent = (isHostEntity && handles.entityGetParentEntity() != null)
                        ? handles.entityGetParentEntity().invokeExact(button)
                        : invokePublicZeroArgObject(button, GET_PARENT_ENTITY_METHOD);
                if (parent != null) {
                    children = (isHostEntity && handles.entityGetChildren() != null)
                            ? handles.entityGetChildren().invokeExact(parent)
                            : invokePublicZeroArgObject(parent, GET_CHILDREN_METHOD);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Fall back to the strip scene graph when the entity has no parent pointer.
            }
            if (children == null && stripInstance != null) {
                try {
                    final Object sceneGraph = sceneGraphOf(stripInstance);
                    if (handles.sceneGraphGetObjectsOnComponent() != null && handles.entityGetChildren() != null) {
                        final Object objects =
                                handles.sceneGraphGetObjectsOnComponent().invokeExact(sceneGraph);
                        children = handles.entityGetChildren().invokeExact(objects);
                    }
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                    // Skip scene-graph detach when the strip is already torn down.
                }
            }
            if (children != null) {
                if (isHostEntity && handles.entitiesRemove() != null) {
                    handles.entitiesRemove().invokeExact(children, button);
                } else {
                    for (final Method method : children.getClass().getMethods()) {
                        if (method.getName().equals(REMOVE_METHOD)
                                && method.getParameterCount() == 1
                                && method.getParameterTypes()[0].isAssignableFrom(button.getClass())) {
                            PUBLIC_LOOKUP
                                    .unreflect(method)
                                    .asType(OBJ_OBJ_TO_VOID)
                                    .invokeExact(children, button);
                            break;
                        }
                    }
                }
            }

            try {
                if (isHostEntity && handles.entityDispose() != null) {
                    handles.entityDispose().invokeExact(button);
                } else {
                    invokePublicVoid(button, DISPOSE_METHOD);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort native resource disposal during teardown.
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort button removal never propagates to the host callback.
        }
    }

    private static void invokePublicVoidBool(final Object target, final String name, final boolean value)
            throws Throwable {
        final MethodHandle mh = PUBLIC_LOOKUP
                .findVirtual(target.getClass(), name, MethodType.methodType(void.class, boolean.class))
                .asType(OBJ_BOOL_TO_VOID);
        mh.invokeExact(target, value);
    }

    private static void invokePublicVoid(final Object target, final String name) throws Throwable {
        final MethodHandle mh = PUBLIC_LOOKUP
                .findVirtual(target.getClass(), name, MethodType.methodType(void.class))
                .asType(OBJ_TO_VOID);
        mh.invokeExact(target);
    }

    private static Object invokePublicZeroArgObject(final Object target, final String name) throws Throwable {
        for (final Method method : target.getClass().getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 0) {
                return PUBLIC_LOOKUP.unreflect(method).asType(OBJ_TO_OBJ).invokeExact(target);
            }
        }
        return null;
    }

    /**
     * Updates the button's visual state by REBUILDING it on every currently open
     * strip so concurrent document views stay visually synchronized.
     */
    @Override
    public void updateButtonState(final String contributionId, final int axis) {
        synchronized (lock) {
            final ContributionSpec spec = contributions.get(contributionId);
            if (spec == null) {
                pendingStates.put(contributionId, axis);
                return;
            }
            final ContributionSpec updated = new ContributionSpec(spec.contribution(), spec.order(), axis);
            contributions.put(contributionId, updated);
            pruneDeadStripSlots();
            for (final StripSlot slot : stripSlots) {
                final Object stripInstance = slot.stripRef.get();
                if (stripInstance != null) {
                    buildAndMountOnStrip(slot, stripInstance, updated);
                }
            }
        }
    }

    /**
     * Invoked at the tail of the strip's {@code a(N)} layout dispatch via the
     * bridge's {@code positionStripButton} injection. The contributed button
     * rides the same flow layout as every native member — it is appended to
     * list {@code H} and {@code a(N)} positions each member left-to-right from
     * the component's left edge — so this hook owns no runtime work. It must
     * still resolve: the transformer injects an INVOKESTATIC to it on every
     * {@code a(N)} RETURN, and a missing method would throw
     * {@link NoSuchMethodError} inside the host dispatch.
     *
     * @param stripInstance the strip instance
     */
    public void positionButton(final Object stripInstance) {
        // Deliberately empty: the button's seat is owned by the native a(N)
        // flow layout — appended to list H, it is positioned left-to-right
        // with every other member on each dispatch.
    }

    private static void diagnostic(final String stage) {
        try {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(LOG_CATEGORY, "STRIP_DIAG stage=" + stage);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Diagnostic failures never escape into host callbacks.
        }
    }

    /** Carries the reflective phase that failed, for mount diagnostics. */
    public static final class PhaseTagged extends RuntimeException {
        /** Phase. */
        public final String phase;

        PhaseTagged(final String phase, final Throwable cause) {
            super(phase + ": " + cause, cause);
            this.phase = phase;
        }
    }
}
