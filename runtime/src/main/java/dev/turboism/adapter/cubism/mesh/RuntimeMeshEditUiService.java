package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface.MirrorAxisAngleControl;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;

/**
 * Runtime registry and lifecycle owner for the native-position mirror-angle control.
 *
 * <p>The control tree is built from the exact host UI classes ({@code CLabel},
 * {@code CSlidableFloat}, {@code CButton}, {@code CHBox}, {@code CSpacer}) through
 * the panel's own class loader, mirroring the reviewed legacy injection. Any
 * reflection failure fails closed and leaves the native UI unchanged.
 */
public final class RuntimeMeshEditUiService {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_FINALIZE_FOLDING_BODY_FINALIZE = hostSymbol("finalizeFoldingBody.finalize");
    /** Host wrapper factory the mirror-angle row prefers when the reviewed helper exists. */
    private static final String MIRROR_EDIT_COMP_METHOD = hostSymbol("meshEditToolPanel.createWidgetMirrorEditComp");

    /** Parameter count of {@link #MIRROR_EDIT_COMP_METHOD}: the label and the row. */
    private static final int MIRROR_EDIT_COMP_ARITY = 2;

    private static final String SET_VALUE = "setValue";
    private static final String CHECK_MIRROR_EDITING = "checkMirrorEditing";
    private static final String GET_JABSTRACT_BUTTON = "getJAbstractButton";
    private static final String GET_JCOMPONENT = "getJComponent";

    private final AtomicReference<MirrorAxisAngleControl> contribution = new AtomicReference<>();
    private final List<Attachment> attachments = new ArrayList<>();
    private final AtomicReference<java.util.function.Consumer<Boolean>> contributionObserver = new AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicLong epoch = new java.util.concurrent.atomic.AtomicLong();
    private Object updatingAngleInput;

    /**
     * Mounts the requested control on the native tool area; one contribution may be active.
     *
     * @param requested the control definition the plugin contributes, never {@code null}
     * @return a handle that unmounts the control when it closes
     */
    public Registration contributeMirrorAxisAngleControl(final MirrorAxisAngleControl requested) {
        Objects.requireNonNull(requested, "contribution");
        if (!contribution.compareAndSet(null, requested)) {
            throw new IllegalStateException("mesh mirror-axis angle control is already registered");
        }
        notifyContribution(true);
        return () -> clear(requested);
    }

    /**
     * Watches whether a plugin currently contributes the mirror-angle control.
     *
     * <p>At most one observer may be registered at a time. The observer is invoked immediately with
     * the present state, so a late registrant is not left waiting for the next change.
     *
     * @param observer receives {@code true} while a control is contributed, {@code false} once it is
     *                 withdrawn; non-null
     * @return a registration that removes this observer; closing it after another observer replaced
     *         it is a no-op
     * @throws IllegalStateException if an observer is already registered
     * @throws NullPointerException  if {@code observer} is null
     */
    public Registration observeContribution(final java.util.function.Consumer<Boolean> observer) {
        Objects.requireNonNull(observer, "observer");
        if (!contributionObserver.compareAndSet(null, observer)) {
            throw new IllegalStateException("mesh mirror contribution observer is already registered");
        }
        observer.accept(contribution.get() != null);
        return () -> contributionObserver.compareAndSet(observer, null);
    }

    /**
     * @return the contributed mirror-angle control, or {@code null} when no plugin has contributed
     *         one or its registration has been closed
     */
    public MirrorAxisAngleControl contribution() {
        return contribution.get();
    }

    Attachment nativeAttachment() {
        synchronized (attachments) {
            return attachments.isEmpty() ? null : attachments.get(0);
        }
    }

    /**
     * Detaches every injected control and invalidates the current attachment epoch, so in-flight
     * attach work for the old session is discarded.
     *
     * <p>Called when the host swaps mesh-edit panels. The contributed control itself is kept — only
     * its native mounts are torn down, on the Swing event thread. The registry bookkeeping happens
     * synchronously; the actual removal is scheduled onto the EDT.
     */
    public void resetSession() {
        epoch.incrementAndGet();
        final List<Attachment> stale;
        synchronized (attachments) {
            stale = List.copyOf(attachments);
            attachments.clear();
        }
        runOnEdt(() -> stale.forEach(attachment -> remove(attachment.panel, attachment.mount, attachment.root)));
    }

    // The active contribution is a handle: a replaced instance invalidates the deferred attach.
    @SuppressWarnings("ReferenceEquality")
    void attachNative(final Object panel, final Object widget, final RuntimeMeshMirrorAxisService axis) {
        final MirrorAxisAngleControl active = contribution.get();
        if (active == null || panel == null || widget == null) {
            diag("ATTACH_SKIPPED reason=" + (active == null ? "NO_CONTRIBUTION" : "NULL_HOST_ARGUMENT"));
            return;
        }
        final long attachmentEpoch = epoch.get();
        diag("ATTACH_BEGIN");
        runOnEdt(() -> {
            if (epoch.get() != attachmentEpoch) {
                diag("ATTACH_SKIPPED reason=STALE_SESSION");
                return;
            }
            if (contribution.get() != active) {
                diag("ATTACH_SKIPPED reason=CONTRIBUTION_CHANGED");
                return;
            }
            if (find(panel) != null) {
                diag("ATTACH_SKIPPED reason=ALREADY_ATTACHED");
                return;
            }
            try {
                final Object mount = mountTarget(panel, widget);
                if (mount == null) {
                    diag("ATTACH_FAILED reason=NO_MOUNT_TARGET owner="
                            + panel.getClass().getName());
                    return;
                }
                final AngleRow row = build(active, axis, panel);
                final Object root = row.root();
                addAfterPositionRow(mount, root);
                synchronized (attachments) {
                    if (contribution.get() == active) attachments.add(new Attachment(panel, mount, root, row.input()));
                    else {
                        remove(panel, mount, root);
                        diag("ATTACH_SKIPPED reason=CONTRIBUTION_CHANGED");
                        return;
                    }
                }
                refreshHostLayout(panel, mount);
                disableMirrorControlFocus(panel, mount);
                NativeMeshMirrorBridge.markControlAttached();
                diag("ATTACH_OK");
            } catch (ReflectiveOperationException | RuntimeException failure) {
                // Fail closed: the native UI remains unchanged.
                diag("ATTACH_FAILED reason=" + failure.getClass().getName());
            }
        });
    }

    /** Attachment evidence shares the mesh-mirror host diagnostic channel. */
    private static void diag(final String stage) {
        NativeMeshMirrorBridge.diagnostic(stage);
    }

    /**
     * Builds the legacy host-native angle row: CLabel + CSlidableFloat + CButton in a
     * CHBox, wrapped by the reviewed host {@code createWidgetMirrorEditForMeshEdit$createComp}
     * when available. Runs on the EDT; every step is reflective through the panel loader.
     */
    private AngleRow build(
            final MirrorAxisAngleControl active, final RuntimeMeshMirrorAxisService axis, final Object panel)
            throws ReflectiveOperationException {
        final ClassLoader loader = panel.getClass().getClassLoader();
        final Class<?> function1 = HostClassCache.load(loader, "kotlin.jvm.functions.Function1", false);
        final Object unitInstance = HostHandleBinder.publicField(
                        HostClassCache.load(loader, "kotlin.Unit", false), "INSTANCE")
                .get(null);

        final Object label = instantiate(loader, "com.live2d.ui.control.CLabel", active.label());

        final Object slider = instantiate(loader, "com.live2d.ui.control.CSlidableFloat");
        invoke(slider, "setMin", active.minimumDegrees());
        invoke(slider, "setMax", active.maximumDegrees());
        invoke(slider, "setKeta", 1);
        invoke(slider, SET_VALUE, axis.currentAngleDegrees());
        final java.util.concurrent.atomic.AtomicLong changeSequence = new java.util.concurrent.atomic.AtomicLong();
        final Object changed = proxy(function1, unitInstance, (proxy, method, arguments) -> {
            if ("invoke".equals(method.getName()) && updatingAngleInput != slider) {
                changeSequence.incrementAndGet();
                active.onAngleChanged()
                        .accept(number(invoke(slider, "getValue")).floatValue());
                NativeMeshMirrorBridge.repaintCanvas(panel);
                return unitInstance;
            }
            return unitInstance;
        });
        invoke(slider, "setOnChanged", changed);
        // CSlidableFloat has no addOnAction (that is CAbstractButton's method); the
        // legacy manager called it best-effort, so keep the same tolerance here.
        tryInvoke(slider, "addOnAction", changed);

        final Object reset = instantiate(loader, "com.live2d.ui.control.CButton");
        invoke(reset, "setText", "0");
        invoke(reset, "setPrefWidth", 24);
        invoke(reset, "setPrefHeight", 25);
        if (!active.resetToolTip().isEmpty()) invoke(reset, "setToolTipText", active.resetToolTip());
        disableButtonFocus(reset);
        final Object onReset = proxy(function1, unitInstance, (proxy, method, arguments) -> {
            if ("invoke".equals(method.getName())) {
                final long before = changeSequence.get();
                invoke(slider, SET_VALUE, 0.0f);
                if (changeSequence.get() == before) {
                    active.onAngleChanged().accept(0.0f);
                    NativeMeshMirrorBridge.repaintCanvas(panel);
                }
                return unitInstance;
            }
            return unitInstance;
        });
        invoke(reset, "addOnAction", onReset);

        final Object box = instantiate(loader, "com.live2d.ui.container.CHBox");
        invoke(box, "unaryPlus", slider);
        final Object spacer = instantiate(loader, "com.live2d.ui.container.CSpacer", 2, 0, 2, null);
        invoke(box, "unaryPlus", spacer);
        invoke(box, "unaryPlus", reset);

        final Object wrapped = createMirrorEditComp(panel, label, box);
        return new AngleRow(wrapped == null ? box : wrapped, slider);
    }

    void syncAngleInput(final Object panel, final float degrees) throws ReflectiveOperationException {
        final Attachment attachment = find(panel);
        if (attachment == null) return;
        updatingAngleInput = attachment.input();
        try {
            invoke(attachment.input(), SET_VALUE, degrees);
        } finally {
            updatingAngleInput = null;
        }
    }

    /** Preferred host wrapper (CVBox); null when the reviewed static helper is absent. */
    private static Object createMirrorEditComp(final Object panel, final Object label, final Object row) {
        try {
            for (Method method : MethodHandleCache.declaredOverloads(
                    panel.getClass(), MIRROR_EDIT_COMP_METHOD, MIRROR_EDIT_COMP_ARITY)) {
                if (Modifier.isStatic(method.getModifiers())) {
                    HostHandleBinder.open(method);
                    return HostHandleBinder.invokeMethod(method, null, label, row);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // The exact host may not expose the reviewed wrapper; use the plain row.
        }
        return null;
    }

    /**
     * Mount target for the angle row. The host widget (the CVBox returned by
     * {@code createWidgetMirrorEditForMeshEdit}) is available at hook time, while the
     * panel's {@code mirrorEditFoldingPane} field is assigned only after that method
     * returns; prefer the widget, and fall back to the folding-pane child when the
     * widget cannot be used as a container.
     */
    private static Object mountTarget(final Object panel, final Object widget) throws ReflectiveOperationException {
        if (widget != null) return widget;
        Object foldingPane = tryInvoke(panel, "getMirrorEditFoldingPane");
        Object content = foldingPane == null ? null : tryInvoke(foldingPane, "getChild");
        if (content == null) {
            foldingPane = field(panel, "mirrorEditFoldingPane");
            content = foldingPane == null ? null : tryInvoke(foldingPane, "getChild");
        }
        return content;
    }

    /**
     * Inserts the root after the host's position row (index 1): index = min(2, size);
     * a container with fewer than two children appends at the end.
     */
    private static void addAfterPositionRow(final Object container, final Object child)
            throws ReflectiveOperationException {
        final int index = Math.max(0, Math.min(2, childrenSize(container)));
        try {
            invoke(container, "add", child, index);
            return;
        } catch (ReflectiveOperationException ignored) {
            // The exact host container may only expose the children list.
        }
        final Object children = property(container, "children");
        if (children instanceof List) {
            @SuppressWarnings("unchecked") // Host container children list is reflectively typed
            final List<Object> raw = (List<Object>) children;
            raw.remove(child);
            raw.add(index, child);
        } else {
            invoke(container, "unaryPlus", child);
        }
    }

    private static int childrenSize(final Object container) {
        try {
            final Object children = property(container, "children");
            if (children instanceof List) return ((List<?>) children).size();
        } catch (ReflectiveOperationException ignored) {
            // Fall back to add(child, 0) / unaryPlus when the children list is unavailable.
        }
        return 0;
    }

    private void clear(final MirrorAxisAngleControl expected) {
        if (!contribution.compareAndSet(expected, null)) return;
        notifyContribution(false);
        epoch.incrementAndGet();
        final List<Attachment> stale;
        synchronized (attachments) {
            stale = List.copyOf(attachments);
            attachments.clear();
        }
        runOnEdt(() -> stale.forEach(attachment -> remove(attachment.panel, attachment.mount, attachment.root)));
    }

    private Attachment find(final Object panel) {
        synchronized (attachments) {
            return attachments.stream()
                    .filter(value -> value.panel == panel)
                    .findFirst()
                    .orElse(null);
        }
    }

    private void notifyContribution(final boolean available) {
        final java.util.function.Consumer<Boolean> observer = contributionObserver.get();
        if (observer != null) observer.accept(available);
    }

    /**
     * Reapplies the host's own folding-body finalizer after a late child mutation. Besides
     * rebinding the child, that exact helper makes its nested Swing panes transparent and paints
     * the root with {@code CFoldingPane}'s inner color. It runs only on attach/removal.
     */
    private static void refreshHostLayout(final Object panel, final Object mount) {
        try {
            final Object foldingPane = mirrorEditFoldingPane(panel);
            if (foldingPane != null && !finalizeFoldingBody(foldingPane, mount)) {
                tryInvoke(foldingPane, "setChild", mount);
            }
            tryInvoke(mount, "revalidate");
            tryInvoke(mount, "repaint");
            if (foldingPane != null) {
                tryInvoke(foldingPane, "revalidate");
                tryInvoke(foldingPane, "repaint");
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // The row itself remains usable when the surrounding host pane cannot be refreshed.
        }
    }

    private static boolean finalizeFoldingBody(final Object foldingPane, final Object mount)
            throws ReflectiveOperationException {
        final Class<?> foldingType = foldingPane.getClass();
        final Class<?> widgetType = HostClassCache.load(foldingType.getClassLoader(), "com.live2d.ui.CWidget", false);
        if (!widgetType.isInstance(mount)) return false;
        final Object companion =
                HostHandleBinder.publicField(foldingType, "Companion").get(null);
        final Method finalize = HostHandleBinder.declaredMethodMember(
                companion.getClass(), HOST_FINALIZE_FOLDING_BODY_FINALIZE, foldingType, widgetType);
        if (!Modifier.isStatic(finalize.getModifiers()) || finalize.getReturnType() != void.class) {
            return false;
        }
        HostHandleBinder.open(finalize);
        HostHandleBinder.invokeMethod(finalize, null, foldingPane, mount);
        return true;
    }

    private static Object mirrorEditFoldingPane(final Object panel) throws ReflectiveOperationException {
        Object foldingPane = tryInvoke(panel, "getMirrorEditFoldingPane");
        if (foldingPane == null) foldingPane = field(panel, "mirrorEditFoldingPane");
        return foldingPane;
    }

    /**
     * Prevents mirror-panel button controls from taking keyboard focus so Spacebar canvas
     * panning never toggles mirror editing back.
     */
    private static void disableMirrorControlFocus(final Object panel, final Object mount) {
        try {
            disableButtonFocus(field(panel, CHECK_MIRROR_EDITING));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Host panels without the mirror checkbox field keep their native focus behavior.
        }
        try {
            final Object foldingPane = mirrorEditFoldingPane(panel);
            if (foldingPane != null) disableDescendantButtonFocus(swingComponent(foldingPane));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Host panels without the folding pane field keep their native focus behavior.
        }
        disableDescendantButtonFocus(swingComponent(mount));
    }

    private static void disableButtonFocus(final Object widget) {
        final Component component = swingComponent(widget);
        if (component != null) component.setFocusable(false);
    }

    private static void disableDescendantButtonFocus(final Component root) {
        if (root instanceof AbstractButton button) {
            button.setFocusable(false);
        }
        if (root instanceof Container container) {
            for (final Component child : container.getComponents()) {
                disableDescendantButtonFocus(child);
            }
        }
    }

    private static Component swingComponent(final Object widget) {
        if (widget == null) return null;
        if (widget instanceof Component component) return component;
        final Object abstractButton = tryInvoke(widget, GET_JABSTRACT_BUTTON);
        if (abstractButton instanceof Component component) return component;
        final Object jComponent = tryInvoke(widget, GET_JCOMPONENT);
        return jComponent instanceof Component component ? component : null;
    }

    private static void remove(final Object panel, final Object mount, final Object root) {
        try {
            invoke(mount, "remove", root);
            refreshHostLayout(panel, mount);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Best-effort cleanup; the host rebuilds its UI on the next session.
        }
    }

    /** getXxx() → getXxx$cubism() → field; a null target throws (fail-closed). */
    private static Object property(final Object target, final String name) throws ReflectiveOperationException {
        if (target == null) throw new NoSuchFieldException(name);
        final String getter = "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
        Object value = tryInvoke(target, getter);
        if (value == null) value = tryInvoke(target, getter + "$cubism");
        if (value == null) value = field(target, name);
        return value;
    }

    /** Fail-closed field read: an absent or unopenable field stays a reflective failure. */
    private static Object field(final Object target, final String name) throws ReflectiveOperationException {
        final Field field = HostHandleBinder.findField(target == null ? null : target.getClass(), name);
        if (field == null) throw new NoSuchFieldException(name);
        return field.get(target);
    }

    private static Object instantiate(final ClassLoader loader, final String className, final Object... arguments)
            throws ReflectiveOperationException {
        final Class<?> type = HostClassCache.load(loader, className, false);
        for (Constructor<?> constructor : type.getConstructors()) {
            if (constructor.getParameterCount() != arguments.length) continue;
            try {
                return HostHandleBinder.newInstance(constructor, arguments);
            } catch (IllegalArgumentException | InvocationTargetException ignored) {
                // Try the next public constructor (boxed/null arguments).
            }
        }
        throw new NoSuchMethodException(className + " constructor with " + arguments.length + " arguments");
    }

    private static Object proxy(final Class<?> function1, final Object unitInstance, final InvocationHandler body) {
        return Proxy.newProxyInstance(
                function1.getClassLoader(), new Class<?>[] {function1}, (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "toString":
                            return "TurboismMirrorAngleCallback";
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == (arguments == null || arguments.length == 0 ? null : arguments[0]);
                        default:
                            return body.invoke(proxy, method, arguments);
                    }
                });
    }

    private static Object tryInvoke(final Object target, final String name, final Object... arguments) {
        try {
            return invoke(target, name, arguments);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static Object invoke(final Object target, final String name, final Object... arguments)
            throws ReflectiveOperationException {
        if (target == null) throw new NoSuchMethodException(name);
        for (Method method : MethodHandleCache.overloads(target.getClass(), name, arguments.length)) {
            try {
                return HostHandleBinder.invokeMethod(method, target, arguments);
            } catch (IllegalArgumentException ignored) {
                // Try the next overload.
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    private static Number number(final Object value) {
        if (value instanceof Number number) return number;
        throw new IllegalArgumentException("expected number");
    }

    private static void runOnEdt(final Runnable action) {
        EdtDispatch.post("mesh edit UI update", action);
    }

    private record AngleRow(Object root, Object input) {}

    record Attachment(Object panel, Object mount, Object root, Object input) {}
}
