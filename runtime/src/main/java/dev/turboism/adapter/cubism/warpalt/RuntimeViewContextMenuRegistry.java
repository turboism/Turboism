package dev.turboism.adapter.cubism.warpalt;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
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
    private static final String ICON_SET_CLASS = "com.live2d.cubism.view.context.guiEntity.q";
    private static final String RESOURCE_CLASS = "com.live2d.graphics.CImageResource";
    private static final String FUNCTION3_CLASS = "kotlin.jvm.functions.Function3";
    private static final String GRECT_F_CLASS = "com.live2d.graphics3d.type.GRectF";
    private static final String GENTITY_CLASS = "com.live2d.graphics3d.entity.GEntity";
    private static final String GSCENE_GRAPH_CLASS = "com.live2d.graphics3d.sceneGraph.GSceneGraph";
    private static final String FACTORY_METHOD_NAME = "a";
    private static final int FACTORY_PARAM_COUNT = 9;
    private static final int FACTORY_ICON_SET_PARAM_INDEX = 6;
    private static final int FACTORY_DEFAULT_MASK = 30;
    private static final String INVOKE_METHOD = "invoke";
    private static final String SET_ON_ACTION_METHOD = "setOnAction";
    private static final String SET_BUTTON_ENABLED_METHOD = "setButtonEnabled";
    private static final String SET_BUTTON_SELECTED_METHOD = "setButtonSelected";
    private static final String SET_SELECTED_METHOD = "setSelected";
    private static final String SET_ENABLED_METHOD = "setEnabled";
    private static final String GET_PARENT_ENTITY_METHOD = "getParentEntity";
    private static final String GET_OBJECTS_ON_COMPONENT_METHOD = "getObjectsOnComponent";
    private static final String GET_CHILDREN_METHOD = "getChildren";
    private static final String GET_LIST_METHOD = "getList";
    private static final String ADD_METHOD = "add";
    private static final String REMOVE_METHOD = "remove";
    private static final String DISPOSE_METHOD = "dispose";
    private static final String GET_RECT_ON_COMPONENT_METHOD = "getRectOnComponent";
    private static final String SET_BOUNDS_ON_COMPONENT_METHOD = "setBoundsOnComponent";
    private static final String GET_WIDTH_METHOD = "getWidth";
    private static final String GET_HEIGHT_METHOD = "getHeight";
    private static final String GROUP_FIELD_LEGACY = "E";
    private static final String GROUP_FIELD_CURRENT = "H";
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
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, Integer> pendingStates = new HashMap<>();
    private final List<Runnable> pendingBuilds = new ArrayList<>();
    private Object strip;
    private boolean mountAttempted;

    private record Entry(
            ViewContextMenuRegistry.StateButtonContribution contribution,
            int order,
            int currentState,
            Object currentButton,
            Map<Integer, Object> stateEntities) {}

    /** Registration metadata is kept outside the SDK's stable four-field record. */
    record OrderedContribution(ViewContextMenuRegistry.StateButtonContribution contribution, int order) {}

    /** Button plus the self-built per-state icon entities mounted inside it. */
    private record BuiltButton(Object button, Map<Integer, Object> stateEntities) {}

    /** @return the process-wide registry the injected bridge calls mount through */
    public static RuntimeViewContextMenuRegistry getInstance() {
        return INSTANCE;
    }

    RuntimeViewContextMenuRegistry() {}

    /**
     * Injected at the head of the strip's mount routine with the strip instance.
     * Rebuilds previously mounted entries when the host creates a new strip or
     * clears the strip's group list, and builds any queued contributions.
     */
    public void mount(final Object stripInstance) {
        final int remounted;
        synchronized (lock) {
            if (stripInstance == null) return;
            final Object previousStrip = strip;
            strip = stripInstance;
            mountAttempted = true;
            remounted = remountMissingEntries(previousStrip, stripInstance);
            final List<Runnable> queued = new ArrayList<>(pendingBuilds);
            pendingBuilds.clear();
            for (final Runnable build : queued) {
                build.run();
            }
        }
        diagnostic("STRIP_MOUNTED instance="
                + Integer.toHexString(System.identityHashCode(this))
                + " strip="
                + Integer.toHexString(System.identityHashCode(stripInstance))
                + (remounted > 0 ? " remounted=" + remounted : ""));
    }

    @Override
    public Registration contributeStateButtons(final ViewContextMenuRegistry.StateButtonContribution contribution) {
        return contributeStateButtons(contribution, 0);
    }

    @Override
    public Registration contributeStateButtons(
            final ViewContextMenuRegistry.StateButtonContribution contribution, final int order) {
        Objects.requireNonNull(contribution, "contribution");
        final Runnable build = () -> {
            final int requestedState =
                    pendingStates.getOrDefault(contribution.contributionId(), contribution.initialState());
            buildAndMount(contribution, order, requestedState);
        };
        synchronized (lock) {
            if (mountAttempted && strip != null) {
                build.run();
            } else {
                pendingBuilds.add(build);
            }
        }
        return () -> {
            synchronized (lock) {
                pendingBuilds.remove(build);
                pendingStates.remove(contribution.contributionId());
                final Entry entry = entries.remove(contribution.contributionId());
                if (entry != null) {
                    if (strip != null) {
                        try {
                            removeFromGroup(strip, entry.currentButton());
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            // Teardown continues even when the host strip was already disposed.
                        }
                    }
                    removeButton(entry.currentButton());
                }
            }
        };
    }

    private int remountMissingEntries(final Object previousStrip, final Object currentStrip) {
        if (entries.isEmpty()) {
            return 0;
        }
        final boolean stripChanged = previousStrip != currentStrip;
        final List<Entry> stale = new ArrayList<>();
        for (final Entry entry : entries.values()) {
            if (stripChanged || indexOfInGroup(currentStrip, entry.currentButton()) < 0) {
                stale.add(entry);
            }
        }
        if (stale.isEmpty()) {
            return 0;
        }
        stale.sort(Comparator.comparing(
                entry -> new OrderedContribution(entry.contribution(), entry.order()), CONTRIBUTION_ORDER));
        for (final Entry entry : stale) {
            entries.remove(entry.contribution().contributionId());
            if (previousStrip != null) {
                try {
                    removeFromGroup(previousStrip, entry.currentButton());
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    // Ignore stale strip removal failures before remounting on the current strip.
                }
            }
            removeButton(previousStrip, entry.currentButton());
        }
        int mounted = 0;
        for (final Entry entry : stale) {
            buildAndMount(entry.contribution(), entry.order(), entry.currentState());
            if (entries.containsKey(entry.contribution().contributionId())) {
                mounted++;
            }
        }
        return mounted;
    }

    private void buildAndMount(
            final ViewContextMenuRegistry.StateButtonContribution contribution,
            final int order,
            final int requestedState) {
        try {
            if (strip == null) {
                diagnostic("BUILD_SKIPPED reason=NO_STRIP");
                return;
            }
            final Entry existing = entries.remove(contribution.contributionId());
            if (existing != null) {
                removeFromGroup(strip, existing.currentButton());
                removeButton(existing.currentButton());
            }
            final int initialState = contribution.stateIcons().containsKey(requestedState)
                    ? requestedState
                    : contribution.stateIcons().containsKey(contribution.initialState())
                            ? contribution.initialState()
                            : contribution.stateIcons().keySet().iterator().next();
            final UiRasterImage initialImage = contribution.stateIcons().get(initialState);
            final int targetIndex = insertionIndexFor(contribution, order);
            final BuiltButton built = createButton(contribution, initialImage, initialState);
            insertIntoGroup(strip, built.button(), targetIndex);
            pendingStates.remove(contribution.contributionId());
            entries.put(
                    contribution.contributionId(),
                    new Entry(contribution, order, initialState, built.button(), built.stateEntities()));
            applyInitialState(built.button(), built.stateEntities(), initialState);
            diagnostic("BUTTON_MOUNTED id=" + contribution.contributionId()
                    + " state=" + initialState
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
            final ViewContextMenuRegistry.StateButtonContribution contribution,
            final UiRasterImage iconImage,
            final int state)
            throws ReflectiveOperationException {
        final Object stripInstance = strip;
        final ClassLoader hostLoader = stripInstance.getClass().getClassLoader();
        final Class<?> barClass = stripInstance.getClass();
        final Class<?> buttonClass = Class.forName(BUTTON_CLASS, false, hostLoader);

        Method factory = null;
        final Class<?> rectClass = Class.forName(GRECT_F_CLASS, false, hostLoader);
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
        ReflectAccess.open(factory);

        final Class<?> iconSetClass = factory.getParameterTypes()[FACTORY_ICON_SET_PARAM_INDEX];
        final Object iconSet = iconSetFor(
                rasterImage(contribution.stateIcons().getOrDefault(state, iconImage)), hostLoader, iconSetClass);
        final Object button = factory.invoke(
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
        return iconSetFor(glyph, hostLoader, Class.forName(ICON_SET_CLASS, false, hostLoader));
    }

    private static Object iconSetFor(
            final BufferedImage glyph, final ClassLoader hostLoader, final Class<?> iconSetClass)
            throws ReflectiveOperationException {
        final Class<?> resourceClass = Class.forName(RESOURCE_CLASS, false, hostLoader);
        final var resourceCtor = resourceClass.getConstructor(BufferedImage.class, boolean.class);
        final Object normal = resourceCtor.newInstance(glyph, true);
        final Object selected = resourceCtor.newInstance(glyph, true);
        final Object rollover = resourceCtor.newInstance(plateImage(glyph, HOVER_PLATE_COLOR), true);
        final Object pressed = resourceCtor.newInstance(plateImage(glyph, PRESSED_PLATE_COLOR), true);
        final Object disabled = resourceCtor.newInstance(glyph, true);
        final Object selRollover = resourceCtor.newInstance(plateImage(glyph, HOVER_PLATE_COLOR), true);
        final Object selPressed = resourceCtor.newInstance(plateImage(glyph, PRESSED_PLATE_COLOR), true);
        return iconSetClass
                .getConstructor(
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass,
                        resourceClass)
                .newInstance(normal, selected, rollover, pressed, disabled, selRollover, selPressed);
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
        final Class<?> function3 = Class.forName(FUNCTION3_CLASS, false, hostLoader);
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
        final Method setOnAction = button.getClass().getMethod(SET_ON_ACTION_METHOD, function3);
        setOnAction.invoke(button, handler);
    }

    /**
     * Applies the initial state visuals while keeping the toggle enabled in every state.
     * The selected flag chooses between Normal (off) and Selected (armed) slots.
     */
    private static void applyInitialState(
            final Object button, final Map<Integer, Object> stateEntities, final int state)
            throws ReflectiveOperationException {
        final Class<?> buttonClass = button.getClass();
        buttonClass.getMethod(SET_BUTTON_ENABLED_METHOD, boolean.class).invoke(button, true);
        buttonClass.getMethod(SET_BUTTON_SELECTED_METHOD, boolean.class).invoke(button, state != 0);
        final Object entity = stateEntities.get(state);
        if (entity != null) {
            buttonClass
                    .getMethod(SET_SELECTED_METHOD, Class.forName(GENTITY_CLASS, false, buttonClass.getClassLoader()))
                    .invoke(button, entity);
        }
    }

    static Field groupField(final Class<?> stripClass) throws NoSuchFieldException {
        try {
            final Field fieldE = stripClass.getDeclaredField(GROUP_FIELD_LEGACY);
            if (List.class.isAssignableFrom(fieldE.getType())) {
                ReflectAccess.open(fieldE);
                return fieldE;
            }
        } catch (NoSuchFieldException ignored) {
            // Cubism 5.3+ stores the left cluster in field H.
        }
        final Field fieldH = stripClass.getDeclaredField(GROUP_FIELD_CURRENT);
        ReflectAccess.open(fieldH);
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
    private int insertionIndexFor(final ViewContextMenuRegistry.StateButtonContribution requested, final int order)
            throws ReflectiveOperationException {
        final List<Object> mounted = new ArrayList<>(entries.size());
        final List<OrderedContribution> existing = new ArrayList<>(entries.size());
        for (final Entry entry : entries.values()) {
            mounted.add(entry.currentButton());
            existing.add(new OrderedContribution(entry.contribution(), entry.order()));
        }
        return insertionIndex(groupList(strip), mounted, existing, new OrderedContribution(requested, order));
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
        final Class<?> gEntityClass = Class.forName(GENTITY_CLASS, false, hostLoader);
        final Object sceneGraph = sceneGraphOf(stripInstance);
        final Object objects =
                sceneGraph.getClass().getMethod(GET_OBJECTS_ON_COMPONENT_METHOD).invoke(sceneGraph);
        final Object children =
                objects.getClass().getMethod(GET_CHILDREN_METHOD).invoke(objects);
        final Object list = children.getClass().getMethod(GET_LIST_METHOD).invoke(children);
        if (list instanceof List<?> entities && entities.contains(button)) {
            diagnostic("BUTTON_REPARENT_SKIP childIndex=" + entities.indexOf(button));
            return;
        }
        children.getClass().getMethod(ADD_METHOD, gEntityClass, int.class).invoke(children, button, APPEND_CHILD_INDEX);
        final Object after = children.getClass().getMethod(GET_LIST_METHOD).invoke(children);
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
        final Class<?> sceneGraphClass = Class.forName(GSCENE_GRAPH_CLASS, false, hostLoader);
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
        return accessor.invoke(stripInstance);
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
            return entity.getClass().getMethod(GET_RECT_ON_COMPONENT_METHOD).invoke(entity);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static Object newRect(final float x, final float y, final float w, final float h, final Object sibling)
            throws ReflectiveOperationException {
        final Class<?> rectClass =
                Class.forName(GRECT_F_CLASS, false, sibling.getClass().getClassLoader());
        return rectClass
                .getConstructor(float.class, float.class, float.class, float.class)
                .newInstance(x, y, w, h);
    }

    private static void setBoundsOnComponent(final Object entity, final Object rect)
            throws ReflectiveOperationException {
        entity.getClass()
                .getMethod(SET_BOUNDS_ON_COMPONENT_METHOD, rect.getClass(), float.class)
                .invoke(entity, rect, DEFAULT_BOUNDS_SCALE);
    }

    private static float width(final Object rect) throws ReflectiveOperationException {
        return (Float) rect.getClass().getMethod(GET_WIDTH_METHOD).invoke(rect);
    }

    private static float height(final Object rect) throws ReflectiveOperationException {
        return (Float) rect.getClass().getMethod(GET_HEIGHT_METHOD).invoke(rect);
    }

    static void removeButton(final Object stripInstance, final Object button) {
        if (button == null) return;
        try {
            try {
                button.getClass()
                        .getMethod(SET_BUTTON_ENABLED_METHOD, boolean.class)
                        .invoke(button, false);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort disable before detaching from the scene graph.
            }
            try {
                button.getClass().getMethod(SET_ENABLED_METHOD, boolean.class).invoke(button, false);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort disable before detaching from the scene graph.
            }

            Object children = null;
            try {
                final Object parent =
                        button.getClass().getMethod(GET_PARENT_ENTITY_METHOD).invoke(button);
                if (parent != null) {
                    children = parent.getClass().getMethod(GET_CHILDREN_METHOD).invoke(parent);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Fall back to the strip scene graph when the entity has no parent pointer.
            }
            if (children == null && stripInstance != null) {
                try {
                    final Object sceneGraph = sceneGraphOf(stripInstance);
                    final Object objects = sceneGraph
                            .getClass()
                            .getMethod(GET_OBJECTS_ON_COMPONENT_METHOD)
                            .invoke(sceneGraph);
                    children = objects.getClass().getMethod(GET_CHILDREN_METHOD).invoke(objects);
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
                    removeMethod.invoke(children, button);
                }
            }

            try {
                button.getClass().getMethod(DISPOSE_METHOD).invoke(button);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort native resource disposal during teardown.
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort button removal never propagates to the host callback.
        }
    }

    private void removeButton(final Object button) {
        removeButton(strip, button);
    }

    /**
     * Updates the button's visual state by REBUILDING it: the icon set's state
     * images carry the glyph baked at construction (native {@code GImageEntity}
     * exposes no image setter), so an in-place {@code setSelected} would leave
     * the host's hover/pressed entities showing the previous state's glyph.
     * Removing the button from group H and the scene graph, then re-creating
     * it with the new state's icon, keeps every native appearance slot —
     * normal/hover/pressed/disabled — on the current glyph.
     */
    public void updateButtonState(final String contributionId, final int axis) {
        synchronized (lock) {
            final Entry entry = entries.get(contributionId);
            if (entry == null || strip == null) {
                pendingStates.put(contributionId, axis);
                return;
            }
            try {
                final int preferIndex = insertionIndexFor(entry.contribution(), entry.order());
                removeFromGroup(strip, entry.currentButton());
                removeButton(entry.currentButton());
                final Map<Integer, UiRasterImage> icons = entry.contribution().stateIcons();
                final BuiltButton built = createButton(
                        entry.contribution(),
                        icons.getOrDefault(axis, icons.values().iterator().next()),
                        axis);
                insertIntoGroup(strip, built.button(), preferIndex);
                entries.put(
                        contributionId,
                        new Entry(entry.contribution(), entry.order(), axis, built.button(), built.stateEntities()));
                applyInitialState(built.button(), built.stateEntities(), axis);
                diagnostic("BUTTON_STATE_REBUILT axis=" + axis);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                diagnostic("UPDATE_STATE_FAILED " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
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
        public final String phase;

        PhaseTagged(final String phase, final Throwable cause) {
            super(phase + ": " + cause, cause);
            this.phase = phase;
        }
    }
}
