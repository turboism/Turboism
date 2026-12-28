package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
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

    private static final String BUTTON_CLASS = "com.live2d.cubism.view.context.guiEntity.GToggleIconButtonEntity";
    private static final String ICON_SET_CLASS = hostSymbol("iconSetClass");
    private static final String RESOURCE_CLASS = "com.live2d.graphics.CImageResource";
    private static final String FUNCTION3_CLASS = "kotlin.jvm.functions.Function3";
    private static final String GRECT_F_CLASS = "com.live2d.graphics3d.type.GRectF";
    private static final String GENTITY_CLASS = "com.live2d.graphics3d.entity.GEntity";
    private static final String GSCENE_GRAPH_CLASS = "com.live2d.graphics3d.sceneGraph.GSceneGraph";
    private static final String FACTORY_METHOD_NAME = hostSymbol("factoryMethodName");
    private static final int FACTORY_PARAM_COUNT = 9;
    private static final int FACTORY_ICON_SET_PARAM_INDEX = 6;
    private static final int FACTORY_DEFAULT_MASK = 30;
    private static final String INVOKE_METHOD = "invoke";
    private static final String SET_ON_ACTION_METHOD = hostSymbol("toggleIconButton.setOnAction");
    private static final String SET_BUTTON_ENABLED_METHOD = hostSymbol("aGButtonEntity.setButtonEnabled");
    private static final String SET_BUTTON_SELECTED_METHOD = hostSymbol("aGButtonEntity.setButtonSelected");
    private static final String SET_SELECTED_METHOD = "setSelected";
    private static final String SET_ENABLED_METHOD = "setEnabled";
    private static final String GET_PARENT_ENTITY_METHOD = hostSymbol("gEntity.getParentEntity");
    private static final String GET_OBJECTS_ON_COMPONENT_METHOD = hostSymbol("gSceneGraph.getObjectsOnComponent");
    private static final String GET_CHILDREN_METHOD = hostSymbol("gEntity.getChildren");
    private static final String GET_LIST_METHOD = hostSymbol("sceneBlending.listGetter");
    private static final String ADD_METHOD = "add";
    private static final String REMOVE_METHOD = "remove";
    private static final String DISPOSE_METHOD = "dispose";
    private static final String GET_RECT_ON_COMPONENT_METHOD = hostSymbol("aGButtonEntity.getRectOnComponent");
    private static final String SET_BOUNDS_ON_COMPONENT_METHOD = hostSymbol("gSimplePaneEntity.setBoundsOnComponent");
    private static final String GET_WIDTH_METHOD = "getWidth";
    private static final String GET_HEIGHT_METHOD = "getHeight";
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
        final ClassLoader hostLoader = stripInstance.getClass().getClassLoader();
        final Class<?> barClass = stripInstance.getClass();
        final Class<?> buttonClass = HostClassCache.load(hostLoader, BUTTON_CLASS, false);

        Method factory = null;
        final Class<?> rectClass = HostClassCache.load(hostLoader, GRECT_F_CLASS, false);
        for (final Method method : barClass.getDeclaredMethods()) {
            if (!method.getName().equals(FACTORY_METHOD_NAME)
                    || method.getParameterCount() != FACTORY_PARAM_COUNT
                    || method.getReturnType() != buttonClass) {
                continue;
            }
            final Class<?>[] types = method.getParameterTypes();
            if (types[0] == barClass
                    && types[1] == String.class
                    && types[3] == rectClass
                    && types[4] == boolean.class
                    && types[5] == boolean.class
                    && types[8] == Object.class) {
                factory = method;
                break;
            }
        }
        if (factory == null) {
            throw new IllegalStateException("strip button factory not found");
        }
        HostHandleBinder.open(factory);

        final Class<?> iconSetClass = factory.getParameterTypes()[FACTORY_ICON_SET_PARAM_INDEX];
        final Object iconSet = iconSetFor(
                rasterImage(contribution.stateIcons().getOrDefault(state, iconImage)), hostLoader, iconSetClass);
        final Object button = HostHandleBinder.invokeMethod(
                factory,
                null,
                stripInstance,
                entityNameFor(contribution.contributionId(), state),
                null,
                null,
                false,
                false,
                iconSet,
                FACTORY_DEFAULT_MASK,
                null);

        setOnAction(button, contribution, state);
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
    private static Object iconSetFor(final BufferedImage glyph, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        return iconSetFor(glyph, hostLoader, HostClassCache.load(hostLoader, ICON_SET_CLASS, false));
    }

    private static Object iconSetFor(
            final BufferedImage glyph, final ClassLoader hostLoader, final Class<?> iconSetClass)
            throws ReflectiveOperationException {
        final Class<?> resourceClass = HostClassCache.load(hostLoader, RESOURCE_CLASS, false);
        final var resourceCtor = HostHandleBinder.publicConstructor(resourceClass, BufferedImage.class, boolean.class);
        final Object normal = HostHandleBinder.newInstance(resourceCtor, glyph, true);
        final Object selected = HostHandleBinder.newInstance(resourceCtor, glyph, true);
        final Object rollover = HostHandleBinder.newInstance(resourceCtor, plateImage(glyph, HOVER_PLATE_COLOR), true);
        final Object pressed = HostHandleBinder.newInstance(resourceCtor, plateImage(glyph, PRESSED_PLATE_COLOR), true);
        final Object disabled = HostHandleBinder.newInstance(resourceCtor, glyph, true);
        final Object selRollover =
                HostHandleBinder.newInstance(resourceCtor, plateImage(glyph, HOVER_PLATE_COLOR), true);
        final Object selPressed =
                HostHandleBinder.newInstance(resourceCtor, plateImage(glyph, PRESSED_PLATE_COLOR), true);
        return HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(
                        iconSetClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass),
                normal,
                selected,
                rollover,
                pressed,
                disabled,
                selRollover,
                selPressed);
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
            final Object button, final ViewContextMenuRegistry.StateButtonContribution contribution, final int state)
            throws ReflectiveOperationException {
        final ClassLoader hostLoader = button.getClass().getClassLoader();
        final Class<?> function3 = HostClassCache.load(hostLoader, FUNCTION3_CLASS, false);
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
        final Method setOnAction = HostHandleBinder.publicMethod(button.getClass(), SET_ON_ACTION_METHOD, function3);
        HostHandleBinder.invokeMethod(setOnAction, button, handler);
    }

    /**
     * Applies the initial state visuals while keeping the toggle enabled in every state.
     * The selected flag chooses between Normal (off) and Selected (armed) slots.
     */
    private static void applyInitialState(
            final Object button, final Map<Integer, Object> stateEntities, final int state)
            throws ReflectiveOperationException {
        final Class<?> buttonClass = button.getClass();
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(buttonClass, SET_BUTTON_ENABLED_METHOD, boolean.class), button, true);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(buttonClass, SET_BUTTON_SELECTED_METHOD, boolean.class),
                button,
                state != 0);
        final Object entity = stateEntities.get(state);
        if (entity != null) {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(
                            buttonClass,
                            SET_SELECTED_METHOD,
                            HostClassCache.load(buttonClass.getClassLoader(), GENTITY_CLASS, false)),
                    button,
                    entity);
        }
    }

    static Field groupField(final Class<?> stripClass) throws NoSuchFieldException {
        try {
            final Field fieldE = HostHandleBinder.declaredField(stripClass, GROUP_FIELD_LEGACY);
            if (List.class.isAssignableFrom(fieldE.getType())) {
                HostHandleBinder.open(fieldE);
                return fieldE;
            }
        } catch (NoSuchFieldException ignored) {
            // Cubism 5.3+ stores the left cluster in field H.
        }
        final Field fieldH = HostHandleBinder.declaredField(stripClass, GROUP_FIELD_CURRENT);
        HostHandleBinder.open(fieldH);
        return fieldH;
    }

    static int indexOfInGroup(final Object stripInstance, final Object button) {
        if (stripInstance == null || button == null) return -1;
        try {
            final Field groupField = groupField(stripInstance.getClass());
            final Object group = groupField.get(stripInstance);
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
        final Field groupField = groupField(stripInstance.getClass());
        final Object group = groupField.get(stripInstance);
        if (!(group instanceof List<?> list)) {
            throw new IllegalStateException("strip group " + groupField.getName() + " is not a list");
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
        final Field groupField = groupField(stripInstance.getClass());
        final List<Object> target = groupList(stripInstance);
        if (target.contains(button)) return;
        if (preferIndex >= 0 && preferIndex <= target.size()) {
            target.add(preferIndex, button);
            diagnostic("BUTTON_INSERTED group=" + groupField.getName() + " index=" + preferIndex + " preferIndex="
                    + preferIndex);
        } else {
            target.add(target.size(), button);
            diagnostic("BUTTON_INSERTED group=" + groupField.getName() + " index=" + target.size()
                    + " after=leftClusterEnd(F)");
        }
        reparentToStrip(stripInstance, button);
        ensureRect(button);
    }

    /** Removes the button from the strip's left-cluster group list. */
    static void removeFromGroup(final Object stripInstance, final Object button) throws ReflectiveOperationException {
        if (stripInstance == null || button == null) return;
        final Field groupField = groupField(stripInstance.getClass());
        final Object group = groupField.get(stripInstance);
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
        final ClassLoader hostLoader = stripInstance.getClass().getClassLoader();
        final Class<?> gEntityClass = HostClassCache.load(hostLoader, GENTITY_CLASS, false);
        final Object sceneGraph = sceneGraphOf(stripInstance);
        final Object objects = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(sceneGraph.getClass(), GET_OBJECTS_ON_COMPONENT_METHOD), sceneGraph);
        final Object children = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(objects.getClass(), GET_CHILDREN_METHOD), objects);
        final Object list = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(children.getClass(), GET_LIST_METHOD), children);
        if (list instanceof List<?> entities && entities.contains(button)) {
            diagnostic("BUTTON_REPARENT_SKIP childIndex=" + entities.indexOf(button));
            return;
        }
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(children.getClass(), ADD_METHOD, gEntityClass, int.class),
                children,
                button,
                APPEND_CHILD_INDEX);
        final Object after = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(children.getClass(), GET_LIST_METHOD), children);
        diagnostic(
                "BUTTON_REPARENTED childIndex=" + (after instanceof List<?> entities ? entities.indexOf(button) : -1));
    }

    /**
     * Resolves the strip's scene graph. The accessor is the strip's unique no-arg
     * method returning {@code GSceneGraph}: named {@code d()} on reviewed 5.2.03
     * and {@code e()} on reviewed 5.3.x, so it is matched by return type rather
     * than by a version-specific name.
     */
    static Object sceneGraphOf(final Object stripInstance) throws ReflectiveOperationException {
        final ClassLoader hostLoader = stripInstance.getClass().getClassLoader();
        final Class<?> sceneGraphClass = HostClassCache.load(hostLoader, GSCENE_GRAPH_CLASS, false);
        Method accessor = null;
        for (final Method method : stripInstance.getClass().getMethods()) {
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
        return HostHandleBinder.invokeMethod(accessor, stripInstance);
    }

    /**
     * Guarantees a non-empty rect so {@code a(N)}'s per-pass layout reads a
     * real width from {@code getRectOnComponent()} instead of a null or
     * zero-size rect (the factory is invoked with a null rect argument).
     */
    private static void ensureRect(final Object button) throws ReflectiveOperationException {
        final Object rect = rectOf(button);
        if (rect == null || width(rect) <= 0f || height(rect) <= 0f) {
            setBoundsOnComponent(button, newRect(0f, 0f, DEFAULT_BUTTON_WIDTH, DEFAULT_BUTTON_HEIGHT, button));
            diagnostic("BUTTON_RECT_DEFAULTED 40x24");
        }
    }

    private static Object rectOf(final Object entity) {
        try {
            return HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(entity.getClass(), GET_RECT_ON_COMPONENT_METHOD), entity);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static Object newRect(final float x, final float y, final float w, final float h, final Object sibling)
            throws ReflectiveOperationException {
        final Class<?> rectClass = HostClassCache.load(sibling.getClass().getClassLoader(), GRECT_F_CLASS, false);
        return HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(rectClass, float.class, float.class, float.class, float.class),
                x,
                y,
                w,
                h);
    }

    private static void setBoundsOnComponent(final Object entity, final Object rect)
            throws ReflectiveOperationException {
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        entity.getClass(), SET_BOUNDS_ON_COMPONENT_METHOD, rect.getClass(), float.class),
                entity,
                rect,
                DEFAULT_BOUNDS_SCALE);
    }

    private static float width(final Object rect) throws ReflectiveOperationException {
        return (Float)
                HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(rect.getClass(), GET_WIDTH_METHOD), rect);
    }

    private static float height(final Object rect) throws ReflectiveOperationException {
        return (Float)
                HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(rect.getClass(), GET_HEIGHT_METHOD), rect);
    }

    static void removeButton(final Object stripInstance, final Object button) {
        if (button == null) return;
        try {
            try {
                HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(button.getClass(), SET_BUTTON_ENABLED_METHOD, boolean.class),
                        button,
                        false);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort disable before detaching from the scene graph.
            }
            try {
                HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(button.getClass(), SET_ENABLED_METHOD, boolean.class),
                        button,
                        false);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort disable before detaching from the scene graph.
            }

            Object children = null;
            try {
                final Object parent = HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(button.getClass(), GET_PARENT_ENTITY_METHOD), button);
                if (parent != null) {
                    children = HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(parent.getClass(), GET_CHILDREN_METHOD), parent);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Fall back to the strip scene graph when the entity has no parent pointer.
            }
            if (children == null && stripInstance != null) {
                try {
                    final Object sceneGraph = sceneGraphOf(stripInstance);
                    final Object objects = HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(sceneGraph.getClass(), GET_OBJECTS_ON_COMPONENT_METHOD),
                            sceneGraph);
                    children = HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(objects.getClass(), GET_CHILDREN_METHOD), objects);
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                    // Skip scene-graph detach when the strip is already torn down.
                }
            }
            if (children != null) {
                Method removeMethod = null;
                for (final Method method : children.getClass().getMethods()) {
                    if (method.getName().equals(REMOVE_METHOD)
                            && method.getParameterCount() == 1
                            && method.getParameterTypes()[0].isAssignableFrom(button.getClass())) {
                        removeMethod = method;
                        break;
                    }
                }
                if (removeMethod != null) {
                    HostHandleBinder.invokeMethod(removeMethod, children, button);
                }
            }

            try {
                HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(button.getClass(), DISPOSE_METHOD), button);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort native resource disposal during teardown.
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort button removal never propagates to the host callback.
        }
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
