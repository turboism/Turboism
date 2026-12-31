package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_GET_TOP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_SET_TOP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_CONTAINER_ADD;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_CONTAINER_REMOVE_ALL;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_VBOX_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_GET_COMPONENT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_REPAINT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_REVALIDATE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_BACKGROUND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_OPAQUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_PADDING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_SPACING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.DIAGNOSTIC_COMPONENT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.EMPTY_TEXT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.GROUP_GUID_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.INITIAL_ROW_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.MODEL_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.OUTER_PADDING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.OUTPUT_DESTINATION_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PARAMETER_PANEL_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.ROW_GAP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.ROW_VALUE_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_GAP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_PADDING_X;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_PADDING_Y;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SELECTED_PHYSICS_SETTING_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.createLabel;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.findNoArgMethod;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.findSimulatorOwner;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.guidText;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.luminance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.newInsets;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.readParameterIds;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.repaintChangedRows;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.sourceGenerationSignature;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.toCColor;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.PARAMETER_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.PHYSICS_SETTINGS_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PanelEventBridge;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.RowHandle;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.RowIndex;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.RowSource;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Color;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.Set;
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

    private static final String PANEL_BACKGROUND_KEY = "Panel.background";
    private static final String LOG_INSTALL_SKIPPED = "Parameter overview installation skipped: ";
    private static final String LOG_REMOVE_FAILED = "Parameter overview removal failed safely";
    private static final String LOG_REFRESH_FAILED = "Parameter overview refresh failed safely";
    private static final String SIGNATURE_GROUP_SEPARATOR = "|";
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

    private static final float DARK_LUMINANCE_THRESHOLD = 0.5F;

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
    private final List<RowHandle> rows = new ArrayList<>();
    private final PanelEventBridge eventBridge;

    private boolean rendering;
    private Object cachedModel;
    private Object settingsSet;
    private Object parameterSet;
    private Map<String, String> parameterIdsByGuid = Map.of();
    private String lastStructureSignature;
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
        this.eventBridge = new PanelEventBridge(
                () -> closed,
                () -> rendering,
                () -> true,
                this::refreshSafely,
                this::syncRowsOnDragSafely,
                this::close);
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
            final Object borderPane = HostHandleBinder.invokeMethod(borderPaneGetter, parameterPanel);
            if (borderPane == null || invoke(borderPane, BORDER_PANE_GET_TOP) != null) {
                return null;
            }
            final Object root = createOverviewRoot(parameterPanel);
            overview = new NativePhysicsParameterOverview(parameterPanel, owner, modelGetter, borderPane, root, locale);
            invoke(borderPane, BORDER_PANE_SET_TOP, root);
            invoke(borderPane, C_WIDGET_REVALIDATE);
            invoke(borderPane, C_WIDGET_REPAINT);
            overview.eventBridge.installOnEdt(borderPane, root, parameterPanel);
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
        eventBridge.requestRefresh();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        EdtDispatch.post("physics parameter overview close", this::closeOnEdt);
    }

    private void closeOnEdt() {
        if (closed) {
            return;
        }
        closed = true;
        eventBridge.detachOnEdt();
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

    private void syncRowsOnDragSafely() {
        if (closed || rendering || rows.isEmpty() || !SwingUtilities.isEventDispatchThread()) {
            return;
        }
        try {
            repaintChangedRows(rows);
            failureReported = false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (!failureReported) {
                failureReported = true;
                dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REFRESH_FAILED, failure);
            }
        }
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
        final Object rootComponent = eventBridge.observedComponent() != null
                ? eventBridge.observedComponent()
                : invoke(overviewRoot, C_WIDGET_GET_COMPONENT);
        if (!eventBridge.checkDisplayable(rootComponent)) {
            return;
        }
        final Object model = HostHandleBinder.invokeMethod(modelGetter, attributeOwner);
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
            repaintChangedRows(rows);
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
        signature
                .append(selectedGuid)
                .append(SIGNATURE_GROUP_SEPARATOR)
                .append(sourceGenerationSignature(parameterPanel));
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
        repaintChangedRows(rows);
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
            final Object emptyLabel = createLabel(loader, emptyText, emptyTextColor, null);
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
        invoke(section, C_WIDGET_SET_BACKGROUND, toCColor(loader, background));
        invoke(
                section,
                C_WIDGET_SET_PADDING,
                newInsets(loader, SECTION_PADDING_Y, SECTION_PADDING_X, SECTION_PADDING_Y, SECTION_PADDING_X));
        invoke(section, C_WIDGET_SET_SPACING, Integer.valueOf(ROW_GAP));
        final Object titleLabel = createLabel(loader, title, textColor, tooltip);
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

    private static Object createOverviewRoot(final Object parameterPanel) {
        final ClassLoader loader = parameterPanel.getClass().getClassLoader();
        final Color background = UIManager.getColor(PANEL_BACKGROUND_KEY);
        final Palette palette = paletteFor(background);
        final Object root = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(root, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(root, C_WIDGET_SET_BACKGROUND, toCColor(loader, palette.outerBackground()));
        invoke(
                root,
                C_WIDGET_SET_PADDING,
                newInsets(loader, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING));
        invoke(root, C_WIDGET_SET_SPACING, Integer.valueOf(SECTION_GAP));
        return root;
    }

    private static void removeOverviewRootQuietly(final Object parameterPanel) {
        try {
            final Method getter = findNoArgMethod(parameterPanel.getClass(), BORDER_PANE_CLASS);
            if (getter == null) {
                return;
            }
            final Object borderPane = HostHandleBinder.invokeMethod(getter, parameterPanel);
            if (borderPane != null) {
                invoke(borderPane, BORDER_PANE_SET_TOP, (Object) null);
                invoke(borderPane, C_WIDGET_REVALIDATE);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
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

    private record Palette(
            Color outerBackground,
            Color groupBackground,
            Color groupText,
            Color inputBackground,
            Color inputText,
            Color outputBackground,
            Color outputText) {}

    private record NativeRow(Object sourceData, Object widget) {}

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
