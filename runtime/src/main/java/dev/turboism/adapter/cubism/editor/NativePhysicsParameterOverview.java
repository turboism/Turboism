package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_GUID;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.ID_STRING;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.PARAMETER_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.PHYSICS_SETTINGS_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.type;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Pins a native-control overview above the Physics Simulator parameter list.
 *
 * <p>The overview reuses the host's native parameter row widgets for the current group's input
 * parameters and every parameter that receives a physics output in any group. Runtime code only
 * adds three tinted native sections and their titles; sliders, value rendering, and edit
 * callbacks remain the host implementations.</p>
 */
public final class NativePhysicsParameterOverview implements AutoCloseable {

    private static final String PARAMETER_PANEL_CLASS =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.parameterPanelClass");
    private static final String SIMULATOR_ATTRIBUTE_OWNER_CLASS =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.simulatorAttributeOwnerClass");
    private static final String BORDER_PANE_CLASS = "com.live2d.ui.container.CBorderPane";
    private static final String MODEL_CLASS = "com.live2d.cubism.doc.model.CModel";
    private static final String C_VBOX_CLASS = "com.live2d.ui.container.CVBox";
    private static final String C_LABEL_CLASS = "com.live2d.ui.control.CLabel";
    private static final String C_COLOR_CLASS = "com.live2d.type.CColor";
    private static final String C_INSETS_CLASS = "com.live2d.type.CInsets";
    private static final String PARAM_ROW_PACKAGE_PREFIX =
            "com.live2d.cubism.view.palette.timeline.insidePanel.attribute.foldable.";

    private static final String SELECTED_PHYSICS_SETTING_GETTER = "getSelectedPhysicsSetting";
    private static final String GROUP_GUID_GETTER = "getGuid";
    private static final String GUID_UUID_GETTER = "getUuidString";
    private static final String OUTPUT_DESTINATION_GETTER = "getDestination";
    private static final String ROW_VALUE_GETTER =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowValueGetter");
    private static final String ROW_DATA_ID_GETTER =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataIdGetter");
    private static final String PARAMETER_ID_GETTER = "getId";
    private static final String ROW_PANES_FIELD =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowPanesField");
    private static final String ROW_DATA_FIELD =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataField");
    private static final String PARAMETER_ROW_POPUP_GETTER = "getOnPopupEvent";
    private static final String PARAMETER_ROW_POPUP_SETTER = "setOnPopupEvent";
    private static final String C_WIDGET_SET_OPAQUE = "setOpaque";
    private static final String C_WIDGET_SET_BACKGROUND = "setBackgroundColor";
    private static final String C_WIDGET_SET_PADDING = "setPadding";
    private static final String C_WIDGET_SET_SPACING = "setSpacing";
    private static final String C_WIDGET_SET_FONT_SIZE = "setFontSize";
    private static final String C_WIDGET_SET_TEXT_COLOR = "setTextColor";
    private static final String C_WIDGET_SET_TOOLTIP = "setToolTipText";
    private static final String C_WIDGET_REPAINT = "repaint";
    private static final String C_WIDGET_REVALIDATE = "revalidate";
    private static final String C_CONTAINER_ADD = "unaryPlus";
    private static final String C_CONTAINER_REMOVE_ALL = "removeAll";
    private static final String C_WIDGET_GET_COMPONENT = "getJComponent";
    private static final String BORDER_PANE_GET_TOP = "getTop";
    private static final String BORDER_PANE_SET_TOP = "setTop";

    private static final String PANEL_BACKGROUND_KEY = "Panel.background";
    private static final String PARAMETER_LABEL_GETTER = "getJLabel";
    private static final String DIAGNOSTIC_COMPONENT = "physics-editor";
    private static final String LOG_INSTALL_SKIPPED = "Parameter overview installation skipped: ";
    private static final String LOG_REMOVE_FAILED = "Parameter overview removal failed safely";
    private static final String LOG_REFRESH_FAILED = "Parameter overview refresh failed safely";
    private static final String EMPTY_TEXT = "";
    private static final String SIGNATURE_NONE = "none";
    private static final String SIGNATURE_EMPTY = "empty";
    private static final String SIGNATURE_GROUP_SEPARATOR = "|";
    private static final String SIGNATURE_FIELD_SEPARATOR = ":";
    private static final String SIGNATURE_SOURCE_SEPARATOR = ";";
    private static final String SIGNATURE_INPUT_PREFIX = "i";
    private static final String SIGNATURE_OUTPUT_PREFIX = "o";
    private static final String BUNDLE = "dev.turboism.adapter.cubism.physics.messages";
    private static final String KEY_GROUP = "physics.overview.group";
    private static final String KEY_INPUTS = "physics.overview.inputs";
    private static final String KEY_OUTPUTS = "physics.overview.outputs";
    private static final String KEY_NONE = "physics.overview.none";
    private static final String KEY_UNSELECTED = "physics.overview.unselected";
    private static final String KEY_GROUP_TOOLTIP = "physics.overview.group-tooltip";
    private static final String KEY_INPUT_TOOLTIP = "physics.overview.input-tooltip";
    private static final String KEY_OUTPUT_TOOLTIP = "physics.overview.output-tooltip";
    private static final String FALLBACK_GROUP = "Group";
    private static final String FALLBACK_INPUTS = "Inputs";
    private static final String FALLBACK_OUTPUTS = "Outputs";
    private static final String FALLBACK_NONE = "None";
    private static final String FALLBACK_UNSELECTED = "No group selected";
    private static final String FALLBACK_GROUP_TOOLTIP = "Current physics group";
    private static final String FALLBACK_INPUT_TOOLTIP = "Input parameters of the current physics group";
    private static final String FALLBACK_OUTPUT_TOOLTIP = "Output parameters across all physics groups";
    private static final String TITLE_SEPARATOR = ": ";
    private static final ResourceBundle.Control NO_LOCALE_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private static final long INTERACTION_EVENT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.MOUSE_MOTION_EVENT_MASK
            | AWTEvent.MOUSE_WHEEL_EVENT_MASK
            | AWTEvent.KEY_EVENT_MASK;
    private static final long HIERARCHY_WATCH_FLAGS =
            HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.PARENT_CHANGED | HierarchyEvent.SHOWING_CHANGED;
    private static final float INITIAL_ROW_VALUE = 0.0F;
    private static final int OUTER_PADDING = 4;
    private static final int SECTION_PADDING_X = 4;
    private static final int SECTION_PADDING_Y = 3;
    private static final int SECTION_GAP = 3;
    private static final int ROW_GAP = 1;
    private static final int TITLE_FONT_SIZE = 12;
    private static final float DARK_LUMINANCE_THRESHOLD = 0.5F;
    private static final float LUMINANCE_RED_WEIGHT = 0.299F;
    private static final float LUMINANCE_GREEN_WEIGHT = 0.587F;
    private static final float LUMINANCE_BLUE_WEIGHT = 0.114F;
    private static final float MAX_COLOR_VALUE = 255.0F;

    private static final Color LIGHT_GROUP_BG = new Color(0xFFE0B2);
    private static final Color LIGHT_GROUP_TEXT = new Color(0x4A2C00);
    private static final Color LIGHT_INPUT_BG = new Color(0xCCE5FF);
    private static final Color LIGHT_INPUT_TEXT = new Color(0x0D3153);
    private static final Color LIGHT_OUTPUT_BG = new Color(0xD2EFD8);
    private static final Color LIGHT_OUTPUT_TEXT = new Color(0x123D22);
    private static final Color LIGHT_OUTER_BG = new Color(0xF2F2F2);

    private static final Color DARK_GROUP_BG = new Color(0x5A4020);
    private static final Color DARK_GROUP_TEXT = new Color(0xFFE8C2);
    private static final Color DARK_INPUT_BG = new Color(0x1E3D5A);
    private static final Color DARK_INPUT_TEXT = new Color(0xDCEEFF);
    private static final Color DARK_OUTPUT_BG = new Color(0x21452D);
    private static final Color DARK_OUTPUT_TEXT = new Color(0xD9F6E0);
    private static final Color DARK_OUTER_BG = new Color(0x2B2D30);

    private final Object parameterPanel;
    private final Object attributeOwner;
    private final Method modelGetter;
    private final Object borderPane;
    private final Object overviewRoot;
    private final ClassLoader loader;
    private final Palette palette;
    private final Messages messages;
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final List<RowHandle> rows = new ArrayList<>();
    private final List<Container> observedContainers = new ArrayList<>();

    private final HierarchyListener hierarchyListener = this::handleHierarchyChanged;
    private final ContainerListener containerListener = new ContainerAdapter() {
        @Override
        public void componentAdded(final ContainerEvent event) {
            if (!closed && !rendering) {
                requestRefresh();
            }
        }

        @Override
        public void componentRemoved(final ContainerEvent event) {
            if (!closed && !rendering) {
                requestRefresh();
            }
        }
    };
    private final WindowListener windowListener = new WindowAdapter() {
        @Override
        public void windowOpened(final WindowEvent event) {
            requestRefresh();
        }

        @Override
        public void windowActivated(final WindowEvent event) {
            requestRefresh();
        }

        @Override
        public void windowClosed(final WindowEvent event) {
            if (everDisplayable && (observedComponent == null || !observedComponent.isDisplayable())) {
                close();
            }
        }
    };
    private final AWTEventListener awtEventListener = this::handleAwtEvent;

    private Component observedComponent;
    private volatile Window boundWindow;
    private boolean awtListenerInstalled;
    private boolean rendering;
    private Object cachedModel;
    private Object settingsSet;
    private Object parameterSet;
    private Map<String, String> parameterIdsByGuid = Map.of();
    private String lastStructureSignature;
    private boolean everDisplayable;
    private boolean failureReported;
    private volatile boolean closed;

    private NativePhysicsParameterOverview(
            final Object parameterPanel,
            final Object attributeOwner,
            final Method modelGetter,
            final Object borderPane,
            final Object overviewRoot,
            final Locale locale) {
        this.parameterPanel = parameterPanel;
        this.attributeOwner = attributeOwner;
        this.modelGetter = modelGetter;
        this.borderPane = borderPane;
        this.overviewRoot = overviewRoot;
        this.loader = parameterPanel.getClass().getClassLoader();
        this.palette = paletteFor(UIManager.getColor(PANEL_BACKGROUND_KEY));
        this.messages = Messages.load(locale);
    }

    /**
     * Attaches the native overview to a constructed Physics Simulator attribute panel.
     *
     * @param parameterPanel the freshly constructed native parameter list panel
     * @return the installed handle, or {@code null} for non-simulator panels or an unavailable slot
     */
    public static NativePhysicsParameterOverview attach(final Object parameterPanel) {
        return attach(parameterPanel, CubismHostLocale.resolve());
    }

    /**
     * Attaches the native overview using the runtime effective locale for section titles.
     *
     * @param parameterPanel the freshly constructed native parameter list panel
     * @param locale effective runtime locale, never {@code null}
     * @return the installed handle, or {@code null} for non-simulator panels or an unavailable slot
     */
    public static NativePhysicsParameterOverview attach(final Object parameterPanel, final Locale locale) {
        if (parameterPanel == null
                || !PARAMETER_PANEL_CLASS.equals(parameterPanel.getClass().getName())) {
            return null;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            return null;
        }
        NativePhysicsParameterOverview overview = null;
        try {
            final Object owner = findSimulatorOwner(parameterPanel);
            if (owner == null) {
                return null;
            }
            final Method borderPaneGetter = findNoArgMethod(parameterPanel.getClass(), BORDER_PANE_CLASS);
            final Method modelGetter = findNoArgMethod(owner.getClass(), MODEL_CLASS);
            if (borderPaneGetter == null || modelGetter == null) {
                return null;
            }
            final Object borderPane = borderPaneGetter.invoke(parameterPanel);
            if (borderPane == null || invoke(borderPane, BORDER_PANE_GET_TOP) != null) {
                return null;
            }
            final Object root = createOverviewRoot(parameterPanel);
            overview = new NativePhysicsParameterOverview(parameterPanel, owner, modelGetter, borderPane, root, locale);
            invoke(borderPane, BORDER_PANE_SET_TOP, root);
            invoke(borderPane, C_WIDGET_REVALIDATE);
            invoke(borderPane, C_WIDGET_REPAINT);
            overview.installListenersOnEdt();
            overview.refreshSafely();
            return overview;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (overview != null) {
                overview.close();
            } else if (parameterPanel != null) {
                removeOverviewRootQuietly(parameterPanel);
            }
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    DIAGNOSTIC_COMPONENT, LOG_INSTALL_SKIPPED + failure.getMessage());
            return null;
        }
    }

    /** @return whether this overview is currently attached */
    public boolean isOpen() {
        return !closed;
    }

    /** Schedules one coalesced EDT refresh pass if the overview is open. */
    public void requestRefresh() {
        if (closed) {
            return;
        }
        if (refreshPending.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                refreshPending.set(false);
                refreshSafely();
            });
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::close);
            return;
        }
        if (closed) {
            return;
        }
        closed = true;
        refreshPending.set(false);
        detachListenersOnEdt();
        rows.clear();
        try {
            if (invoke(borderPane, BORDER_PANE_GET_TOP) == overviewRoot) {
                invoke(borderPane, BORDER_PANE_SET_TOP, (Object) null);
                invoke(borderPane, C_WIDGET_REVALIDATE);
                invoke(borderPane, C_WIDGET_REPAINT);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REMOVE_FAILED, failure);
        }
    }

    private void installListenersOnEdt() {
        Object candidate = ReflectAccess.tryInvokeZeroArg(borderPane, C_WIDGET_GET_COMPONENT);
        if (!(candidate instanceof Component)) {
            candidate = ReflectAccess.tryInvokeZeroArg(overviewRoot, C_WIDGET_GET_COMPONENT);
        }
        if (candidate instanceof Component swingComponent) {
            observedComponent = swingComponent;
            if (swingComponent.isDisplayable()) {
                everDisplayable = true;
            }
            swingComponent.addHierarchyListener(hierarchyListener);
            if (swingComponent instanceof Container container) {
                attachContainerListener(container);
            }
            rebindWindowOnEdt();
        }
        final Object rawPanelComponent = ReflectAccess.tryInvokeZeroArg(parameterPanel, C_WIDGET_GET_COMPONENT);
        if (rawPanelComponent instanceof Container container) {
            attachContainerListener(container);
        }
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(awtEventListener, INTERACTION_EVENT_MASK);
            awtListenerInstalled = true;
        } catch (SecurityException | HeadlessException ignored) {
            // Restricted or headless environments without toolkit listeners rely on direct Swing callbacks.
        }
    }

    private void attachContainerListener(final Container container) {
        for (final Container existing : observedContainers) {
            if (existing == container) {
                return;
            }
        }
        observedContainers.add(container);
        container.addContainerListener(containerListener);
    }

    private void detachListenersOnEdt() {
        if (observedComponent != null) {
            observedComponent.removeHierarchyListener(hierarchyListener);
            observedComponent = null;
        }
        for (final Container container : observedContainers) {
            container.removeContainerListener(containerListener);
        }
        observedContainers.clear();
        final Window window = boundWindow;
        boundWindow = null;
        if (window != null) {
            window.removeWindowListener(windowListener);
        }
        if (awtListenerInstalled) {
            awtListenerInstalled = false;
            try {
                Toolkit.getDefaultToolkit().removeAWTEventListener(awtEventListener);
            } catch (SecurityException | HeadlessException ignored) {
                // Toolkit listener already unavailable.
            }
        }
    }

    private void handleHierarchyChanged(final HierarchyEvent event) {
        if (closed) {
            return;
        }
        if ((event.getChangeFlags() & HIERARCHY_WATCH_FLAGS) == 0L) {
            return;
        }
        final Component component = observedComponent;
        if (component == null) {
            return;
        }
        if (component.isDisplayable()) {
            everDisplayable = true;
            rebindWindowOnEdt();
            requestRefresh();
        } else if (everDisplayable) {
            close();
        } else {
            rebindWindowOnEdt();
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private void rebindWindowOnEdt() {
        if (closed || observedComponent == null) {
            return;
        }
        final Window current = SwingUtilities.getWindowAncestor(observedComponent);
        final Window previous = boundWindow;
        if (previous == current) {
            return;
        }
        if (previous != null) {
            previous.removeWindowListener(windowListener);
        }
        boundWindow = current;
        if (current != null) {
            current.addWindowListener(windowListener);
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private void handleAwtEvent(final AWTEvent event) {
        if (closed) {
            return;
        }
        final Window window = boundWindow;
        if (window == null) {
            return;
        }
        final Object source = event.getSource();
        if (!(source instanceof Component component)) {
            return;
        }
        final Window eventWindow = source instanceof Window w ? w : SwingUtilities.getWindowAncestor(component);
        if (eventWindow != window) {
            return;
        }
        if (event instanceof MouseEvent mouseEvent && mouseEvent.getID() == MouseEvent.MOUSE_MOVED) {
            return;
        }
        requestRefresh();
    }

    private void refreshSafely() {
        if (closed) {
            return;
        }
        try {
            refresh();
            failureReported = false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (!failureReported) {
                failureReported = true;
                dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REFRESH_FAILED, failure);
            }
        }
    }

    private void refresh() throws Exception {
        if (!SwingUtilities.isEventDispatchThread()) {
            return;
        }
        final Object rootComponent =
                observedComponent != null ? observedComponent : invoke(overviewRoot, C_WIDGET_GET_COMPONENT);
        if (rootComponent instanceof Component swingComponent && swingComponent.isDisplayable()) {
            everDisplayable = true;
        } else if (everDisplayable) {
            close();
            return;
        }
        final Object model = modelGetter.invoke(attributeOwner);
        if (model == null) {
            return;
        }
        if (model != cachedModel) {
            cachedModel = model;
            final Object source = invoke(model, GET_SOURCE);
            settingsSet = source == null ? null : invoke(source, PHYSICS_SETTINGS_SET_GETTER);
            parameterSet = invoke(model, PARAMETER_SET_GETTER);
            parameterIdsByGuid = readParameterIds(parameterSet);
            lastStructureSignature = null;
        }
        if (settingsSet == null) {
            updateStructure(EMPTY_TEXT, messages.text(KEY_UNSELECTED, FALLBACK_UNSELECTED), List.of(), List.of());
            repaintChangedRows();
            return;
        }
        final Object selected = invoke(settingsSet, SELECTED_PHYSICS_SETTING_GETTER);
        final String selectedGuid = guidText(selected);
        final List<Object> sources = new ArrayList<>();
        for (final Object source : asList(invoke(settingsSet, GET_SOURCES))) {
            if (source != null) {
                sources.add(source);
            }
        }
        String selectedGroupName = EMPTY_TEXT;
        final Set<String> inputGuids = new LinkedHashSet<>();
        final Set<String> outputGuids = new LinkedHashSet<>();
        final StringBuilder signature = new StringBuilder();
        signature.append(selectedGuid).append(SIGNATURE_GROUP_SEPARATOR).append(sourceGenerationSignature());
        for (final Object group : sources) {
            final String groupGuid = guidText(invoke(group, GROUP_GUID_GETTER));
            final String groupName = NativePhysicsSimulatorBridge.groupNameOf(group);
            final String groupId = NativePhysicsSimulatorBridge.groupIdOf(group);
            signature
                    .append(groupGuid)
                    .append(':')
                    .append(groupName)
                    .append(':')
                    .append(groupId)
                    .append(';');
            if (selectedGuid.equals(groupGuid)) {
                selectedGroupName = groupName.isBlank() ? groupId : groupName;
                for (final Object input : asList(invoke(group, GET_INPUTS))) {
                    if (input == null) {
                        continue;
                    }
                    final String guid = guidValue(invoke(input, GET_SOURCE));
                    if (parameterIdsByGuid.containsKey(guid)) {
                        inputGuids.add(guid);
                    }
                    signature.append(SIGNATURE_INPUT_PREFIX).append(guid);
                }
            }
            for (final Object output : asList(invoke(group, GET_OUTPUTS))) {
                if (output == null) {
                    continue;
                }
                final String guid = guidValue(invoke(output, OUTPUT_DESTINATION_GETTER));
                if (parameterIdsByGuid.containsKey(guid)) {
                    outputGuids.add(guid);
                }
                signature.append(SIGNATURE_OUTPUT_PREFIX).append(guid);
            }
            signature.append(SIGNATURE_GROUP_SEPARATOR);
        }
        final String groupName =
                selectedGroupName.isBlank() ? messages.text(KEY_UNSELECTED, FALLBACK_UNSELECTED) : selectedGroupName;
        updateStructure(signature.toString(), groupName, List.copyOf(inputGuids), List.copyOf(outputGuids));
        repaintChangedRows();
    }

    private void updateStructure(
            final String signature,
            final String groupName,
            final List<String> inputGuids,
            final List<String> outputGuids)
            throws Exception {
        if (signature.equals(lastStructureSignature)) {
            return;
        }
        final RowIndex rowIndex = RowIndex.read(parameterPanel);
        if (rowIndex == null) {
            return;
        }
        lastStructureSignature = signature;
        rendering = true;
        try {
            invoke(overviewRoot, C_CONTAINER_REMOVE_ALL);
            rows.clear();
            addSection(
                    palette.groupBackground(),
                    palette.groupText(),
                    messages.text(KEY_GROUP, FALLBACK_GROUP) + TITLE_SEPARATOR + groupName,
                    messages.text(KEY_GROUP_TOOLTIP, FALLBACK_GROUP_TOOLTIP),
                    List.of());
            addSection(
                    palette.inputBackground(),
                    palette.inputText(),
                    messages.text(KEY_INPUTS, FALLBACK_INPUTS),
                    messages.text(KEY_INPUT_TOOLTIP, FALLBACK_INPUT_TOOLTIP),
                    outputRows(rowIndex, inputGuids, messages.text(KEY_NONE, FALLBACK_NONE), palette.inputText()));
            addSection(
                    palette.outputBackground(),
                    palette.outputText(),
                    messages.text(KEY_OUTPUTS, FALLBACK_OUTPUTS),
                    messages.text(KEY_OUTPUT_TOOLTIP, FALLBACK_OUTPUT_TOOLTIP),
                    outputRows(rowIndex, outputGuids, messages.text(KEY_NONE, FALLBACK_NONE), palette.outputText()));
            invoke(overviewRoot, C_WIDGET_REVALIDATE);
            invoke(overviewRoot, C_WIDGET_REPAINT);
            invoke(borderPane, C_WIDGET_REVALIDATE);
            invoke(borderPane, C_WIDGET_REPAINT);
        } finally {
            rendering = false;
        }
    }

    private List<NativeRow> outputRows(
            final RowIndex rowIndex,
            final List<String> parameterGuids,
            final String emptyText,
            final Color emptyTextColor)
            throws Exception {
        final List<NativeRow> result = new ArrayList<>();
        for (final String guid : parameterGuids) {
            final String parameterIdText = parameterIdsByGuid.get(guid);
            if (parameterIdText == null) {
                continue;
            }
            final RowSource source = rowIndex.byParameterId().get(parameterIdText);
            if (source == null) {
                continue;
            }
            final Object duplicate = source.duplicate();
            if (duplicate != null) {
                result.add(new NativeRow(source.data(), duplicate));
            }
        }
        if (result.isEmpty()) {
            final Object emptyLabel = createLabel(emptyText, emptyTextColor, null);
            result.add(new NativeRow(null, emptyLabel));
        }
        return result;
    }

    private void addSection(
            final Color background,
            final Color textColor,
            final String title,
            final String tooltip,
            final List<NativeRow> nativeRows)
            throws Exception {
        final Object section = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(section, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(section, C_WIDGET_SET_BACKGROUND, toCColor(background));
        invoke(
                section,
                C_WIDGET_SET_PADDING,
                newInsets(SECTION_PADDING_Y, SECTION_PADDING_X, SECTION_PADDING_Y, SECTION_PADDING_X));
        invoke(section, C_WIDGET_SET_SPACING, Integer.valueOf(ROW_GAP));
        final Object titleLabel = createLabel(title, textColor, tooltip);
        invoke(section, C_CONTAINER_ADD, titleLabel);
        for (final NativeRow row : nativeRows) {
            if (row.sourceData() != null) {
                final float value = readFloat(invoke(row.sourceData, ROW_VALUE_GETTER), INITIAL_ROW_VALUE);
                rows.add(new RowHandle(row.sourceData(), row.widget(), value));
            }
            invoke(section, C_CONTAINER_ADD, row.widget());
        }
        invoke(overviewRoot, C_CONTAINER_ADD, section);
    }

    private Object createLabel(final String text, final Color color, final String tooltip) throws Exception {
        final Object label = newInstance(type(loader, C_LABEL_CLASS), new Class<?>[] {String.class}, text);
        invoke(label, C_WIDGET_SET_TEXT_COLOR, toCColor(color));
        if (tooltip != null) {
            invoke(label, C_WIDGET_SET_TOOLTIP, tooltip);
        }
        invoke(label, C_WIDGET_SET_FONT_SIZE, Integer.valueOf(TITLE_FONT_SIZE));
        final Object swingLabel = ReflectAccess.tryInvokeZeroArg(label, PARAMETER_LABEL_GETTER);
        if (swingLabel instanceof javax.swing.JLabel jLabel && jLabel.getFont() != null) {
            jLabel.setFont(jLabel.getFont().deriveFont(Font.BOLD, (float) TITLE_FONT_SIZE));
        }
        return label;
    }

    private void repaintChangedRows() throws Exception {
        boolean changed = false;
        for (final RowHandle row : rows) {
            final float value = readFloat(invoke(row.sourceData, ROW_VALUE_GETTER), row.lastValue());
            if (Float.compare(value, row.lastValue()) != 0) {
                row.lastValue(value);
                changed = true;
            }
        }
        if (changed) {
            for (final RowHandle row : rows) {
                invoke(row.widget, C_WIDGET_REPAINT);
            }
        }
    }

    private String sourceGenerationSignature() {
        final Object value = ReflectAccess.readField(parameterPanel, ROW_PANES_FIELD);
        if (!(value instanceof List<?> panes)) {
            return SIGNATURE_NONE;
        }
        if (panes.isEmpty()) {
            return SIGNATURE_EMPTY;
        }
        return panes.size()
                + SIGNATURE_FIELD_SEPARATOR
                + System.identityHashCode(panes.get(0))
                + SIGNATURE_FIELD_SEPARATOR
                + System.identityHashCode(panes.get(panes.size() - 1));
    }

    private Map<String, String> readParameterIds(final Object parameterSet) {
        if (parameterSet == null) {
            return Map.of();
        }
        final Map<String, String> byGuid = new LinkedHashMap<>();
        for (final Object parameter : asList(invoke(parameterSet, GET_PARAMETERS))) {
            if (parameter == null) {
                continue;
            }
            final String guid = guidValue(invoke(parameter, GET_GUID));
            if (guid.isEmpty()) {
                continue;
            }
            final String id = parameterIdString(parameter);
            if (!id.isBlank()) {
                byGuid.putIfAbsent(guid, id);
            }
        }
        return byGuid;
    }

    private static String parameterIdString(final Object parameter) {
        final Object id = invoke(parameter, PARAMETER_ID_GETTER);
        if (id == null) {
            return EMPTY_TEXT;
        }
        final String text = invokeString(id, ID_STRING);
        return text.isBlank() ? id.toString() : text;
    }

    private static String invokeString(final Object target, final String getter) {
        if (target == null) {
            return EMPTY_TEXT;
        }
        try {
            final Object value = invoke(target, getter);
            return value instanceof String text ? text : EMPTY_TEXT;
        } catch (RuntimeException | LinkageError ignored) {
            return EMPTY_TEXT;
        }
    }

    private Object toCColor(final Color color) {
        return newInstance(type(loader, C_COLOR_CLASS), new Class<?>[] {Color.class}, color);
    }

    private Object newInsets(final int top, final int left, final int bottom, final int right) {
        return newInstance(
                type(loader, C_INSETS_CLASS),
                new Class<?>[] {int.class, int.class, int.class, int.class},
                Integer.valueOf(top),
                Integer.valueOf(left),
                Integer.valueOf(bottom),
                Integer.valueOf(right));
    }

    private static Object createOverviewRoot(final Object parameterPanel) {
        final ClassLoader loader = parameterPanel.getClass().getClassLoader();
        final Color background = UIManager.getColor(PANEL_BACKGROUND_KEY);
        final Palette palette = paletteFor(background);
        final Object root = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(root, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(
                root,
                C_WIDGET_SET_BACKGROUND,
                newInstance(type(loader, C_COLOR_CLASS), new Class<?>[] {Color.class}, palette.outerBackground()));
        invoke(
                root,
                C_WIDGET_SET_PADDING,
                newInstance(
                        type(loader, C_INSETS_CLASS),
                        new Class<?>[] {int.class, int.class, int.class, int.class},
                        Integer.valueOf(OUTER_PADDING),
                        Integer.valueOf(OUTER_PADDING),
                        Integer.valueOf(OUTER_PADDING),
                        Integer.valueOf(OUTER_PADDING)));
        invoke(root, C_WIDGET_SET_SPACING, Integer.valueOf(SECTION_GAP));
        return root;
    }

    private static void removeOverviewRootQuietly(final Object parameterPanel) {
        try {
            final Method getter = findNoArgMethod(parameterPanel.getClass(), BORDER_PANE_CLASS);
            if (getter == null) {
                return;
            }
            final Object borderPane = getter.invoke(parameterPanel);
            if (borderPane != null) {
                invoke(borderPane, BORDER_PANE_SET_TOP, (Object) null);
                invoke(borderPane, C_WIDGET_REVALIDATE);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static List<Object> readFieldList(final Object target, final String name) throws Exception {
        final Field field = ReflectAccess.findField(target.getClass(), name);
        if (field == null) {
            return null;
        }
        final Object value = field.get(target);
        return value instanceof List<?> list ? new ArrayList<>(list) : null;
    }

    private static Object findSimulatorOwner(final Object parameterPanel) {
        for (final Field field : parameterPanel.getClass().getDeclaredFields()) {
            try {
                ReflectAccess.open(field);
                final Object value = field.get(parameterPanel);
                if (value != null
                        && SIMULATOR_ATTRIBUTE_OWNER_CLASS.equals(
                                value.getClass().getName())) {
                    return value;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // A field that cannot be opened is not the simulator owner candidate.
            }
        }
        return null;
    }

    private static Method findNoArgMethod(final Class<?> type, final String returnTypeName) {
        for (final Method method : type.getMethods()) {
            if (method.getParameterCount() == 0
                    && returnTypeName.equals(method.getReturnType().getName())) {
                return ReflectAccess.open(method);
            }
        }
        return null;
    }

    private static String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return EMPTY_TEXT;
        }
        final Object value = ReflectAccess.tryInvokeZeroArg(rawGuid, GUID_UUID_GETTER);
        if (value instanceof String text) {
            return text;
        }
        return rawGuid.toString();
    }

    private static Palette paletteFor(final Color panelBackground) {
        final Color base = panelBackground == null ? LIGHT_OUTER_BG : panelBackground;
        final boolean dark = luminance(base) < DARK_LUMINANCE_THRESHOLD;
        if (dark) {
            return new Palette(
                    DARK_OUTER_BG,
                    DARK_GROUP_BG,
                    DARK_GROUP_TEXT,
                    DARK_INPUT_BG,
                    DARK_INPUT_TEXT,
                    DARK_OUTPUT_BG,
                    DARK_OUTPUT_TEXT);
        }
        return new Palette(
                LIGHT_OUTER_BG,
                LIGHT_GROUP_BG,
                LIGHT_GROUP_TEXT,
                LIGHT_INPUT_BG,
                LIGHT_INPUT_TEXT,
                LIGHT_OUTPUT_BG,
                LIGHT_OUTPUT_TEXT);
    }

    private static float luminance(final Color color) {
        return (LUMINANCE_RED_WEIGHT * color.getRed()
                        + LUMINANCE_GREEN_WEIGHT * color.getGreen()
                        + LUMINANCE_BLUE_WEIGHT * color.getBlue())
                / MAX_COLOR_VALUE;
    }

    private record Palette(
            Color outerBackground,
            Color groupBackground,
            Color groupText,
            Color inputBackground,
            Color inputText,
            Color outputBackground,
            Color outputText) {}

    private record NativeRow(Object sourceData, Object widget) {}

    private static final class RowHandle {
        private final Object sourceData;
        private final Object widget;
        private float lastValue;

        private RowHandle(final Object sourceData, final Object widget, final float lastValue) {
            this.sourceData = sourceData;
            this.widget = widget;
            this.lastValue = lastValue;
        }

        private float lastValue() {
            return lastValue;
        }

        private void lastValue(final float value) {
            this.lastValue = value;
        }
    }

    private record RowSource(Object data, Object originalPane) {
        private Object duplicate() throws Exception {
            final Class<?> paneClass = originalPane.getClass();
            Constructor<?> constructor = null;
            for (final Constructor<?> candidate : paneClass.getDeclaredConstructors()) {
                if (candidate.getParameterCount() == 1
                        && candidate.getParameterTypes()[0].getName().startsWith(PARAM_ROW_PACKAGE_PREFIX)) {
                    constructor = candidate;
                    break;
                }
            }
            if (constructor == null) {
                return null;
            }
            final Class<?> modelType = constructor.getParameterTypes()[0];
            Field modelField = null;
            for (final Field field : paneClass.getDeclaredFields()) {
                if (modelType.equals(field.getType())) {
                    modelField = field;
                    break;
                }
            }
            if (modelField == null) {
                return null;
            }
            ReflectAccess.open(modelField);
            final Object model = modelField.get(originalPane);
            ReflectAccess.open(constructor);
            final Object duplicate = constructor.newInstance(model);
            invoke(duplicate, C_WIDGET_SET_OPAQUE, Boolean.FALSE);
            final Object popup = ReflectAccess.tryInvokeZeroArg(originalPane, PARAMETER_ROW_POPUP_GETTER);
            if (popup != null) {
                invoke(duplicate, PARAMETER_ROW_POPUP_SETTER, popup);
            }
            return duplicate;
        }
    }

    private record RowIndex(Map<String, RowSource> byParameterId) {
        private static RowIndex read(final Object parameterPanel) throws Exception {
            final List<Object> dataRows = readFieldList(parameterPanel, ROW_DATA_FIELD);
            final List<Object> rowPanes = readFieldList(parameterPanel, ROW_PANES_FIELD);
            if (dataRows == null || rowPanes == null || dataRows.size() != rowPanes.size()) {
                return null;
            }
            final Map<String, RowSource> byId = new LinkedHashMap<>();
            for (int index = 0; index < dataRows.size(); index++) {
                final Object data = dataRows.get(index);
                final Object pane = rowPanes.get(index);
                if (data == null || pane == null) {
                    continue;
                }
                final String idText = invokeString(invoke(data, ROW_DATA_ID_GETTER), ID_STRING);
                if (!idText.isBlank()) {
                    byId.putIfAbsent(idText, new RowSource(data, pane));
                }
            }
            return new RowIndex(byId);
        }
    }

    private static final class Messages {
        private final ResourceBundle bundle;

        private Messages(final ResourceBundle bundle) {
            this.bundle = bundle;
        }

        private static Messages load(final Locale locale) {
            try {
                return new Messages(ResourceBundle.getBundle(
                        BUNDLE, Objects.requireNonNullElse(locale, Locale.ENGLISH), NO_LOCALE_FALLBACK));
            } catch (MissingResourceException unavailable) {
                return new Messages(null);
            }
        }

        private String text(final String key, final String fallback) {
            if (bundle == null) {
                return fallback;
            }
            try {
                return Objects.requireNonNullElse(bundle.getString(key), fallback);
            } catch (MissingResourceException absent) {
                return fallback;
            }
        }
    }
}
