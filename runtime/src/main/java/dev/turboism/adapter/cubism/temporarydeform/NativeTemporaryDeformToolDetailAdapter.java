package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.reflect.ReflectHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformOption;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.MutableComboBoxModel;
import javax.swing.SwingUtilities;

/**
 * Adapts Cubism's Tool Details panel ({@code CInspector_Object<TemporaryHandlerSetting>} +
 * {@code CComboBox2} + Swing options container) on the EDT.
 */
final class NativeTemporaryDeformToolDetailAdapter {

    static final String OPTIONS_PANEL_MARKER = "turboism.temporaryDeform.toolDetailOptions";

    private static final String INSPECTOR_FIELD = hostSymbol("inspectorField");
    private static final String ROOT_VBOX_FIELD = hostSymbol("rootVboxField");
    private static final String UNBIND_BUTTON_FIELD = hostSymbol("unbindButtonField");
    private static final String WARP_SPLIT_BOX_FIELD = hostSymbol("warpSplitBoxField");

    private static final String TABLE = "temporary-deform";
    private static final String ENUM_COMBO_FIELD = "comboBox";
    private static final String BASELINE_COMBO_BOX_CLASS =
            TargetClassTable.baselineValue(TABLE, "comboBoxInternalName").replace('/', '.');
    private static final String BASELINE_ON_SELECTED_FIELD =
            TargetClassTable.baselineValue(TABLE, "comboBoxOnSelectedField");
    private static final String BASELINE_SET_ON_SELECTED_METHOD =
            TargetClassTable.baselineValue(TABLE, "comboBoxSetOnSelectedMethod");
    private static final String SUPPRESS_SELECTION_FIELD = "suppressFiringSelectionEvent";
    private static final String FUNCTION1_CLASS = "kotlin.jvm.functions.Function1";
    private static final String KOTLIN_UNIT_CLASS = "kotlin.Unit";
    private static final String KOTLIN_UNIT_INSTANCE = "INSTANCE";
    private static final String LOG_COMPONENT = "temporary-deform";

    private static final int GRID_GAP = 4;
    private static final int TOP_INSET = 4;
    private static final int SIDE_INSET = 2;

    private final Map<Object, PanelState> panels = new WeakHashMap<>();
    private volatile TemporaryDeformHostProfile hostProfile;

    void setHostProfile(final TemporaryDeformHostProfile hostProfile) {
        this.hostProfile = hostProfile;
    }

    private String comboBoxClassName() {
        final TemporaryDeformHostProfile profile = hostProfile;
        return profile != null ? profile.comboBoxInternalName().replace('/', '.') : BASELINE_COMBO_BOX_CLASS;
    }

    private String onSelectedFieldName() {
        final TemporaryDeformHostProfile profile = hostProfile;
        return profile != null ? profile.comboBoxOnSelectedField() : BASELINE_ON_SELECTED_FIELD;
    }

    private String setOnSelectedMethodName() {
        final TemporaryDeformHostProfile profile = hostProfile;
        return profile != null ? profile.comboBoxSetOnSelectedMethod() : BASELINE_SET_ON_SELECTED_METHOD;
    }

    /**
     * Wraps {@code CComboBox2}'s selection listener on the Tool Details panel so custom items
     * bypass {@code CInspector_Enum.comboSelected} cleanly.
     */
    void ensurePanelHooked(
            final Object panel, final Consumer<String> onCustomToolSelected, final Runnable onBeforeNativeSelected) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("tool details hook requires EDT");
        }
        if (panel == null) {
            return;
        }
        final PanelState state = panels.computeIfAbsent(panel, ignored -> new PanelState());
        state.onCustomToolSelected = onCustomToolSelected;
        state.onBeforeNativeSelected = onBeforeNativeSelected;
        try {
            final Object inspectorObj = readField(panel, INSPECTOR_FIELD);
            final Object comboBox = findDeformMethodComboBox(inspectorObj);
            if (comboBox == null) {
                return;
            }
            final Object previousCombo = state.comboBox();
            if (previousCombo != null && previousCombo != comboBox) {
                restoreComboCallback(previousCombo, state.wrapperProxy, state.originalOnSelectedFunc, state.classes);
                state.comboBoxRef = null;
                state.wrapperProxy = null;
                state.originalOnSelectedFunc = null;
            }
            final Object currentFunc = ReflectHandles.invoke1(
                    ReflectHandles.declaredFieldGetterUp(comboBox.getClass(), onSelectedFieldName()), comboBox);
            if (previousCombo == comboBox && state.wrapperProxy != null && currentFunc == state.wrapperProxy) {
                return;
            }
            if (currentFunc == null && state.originalOnSelectedFunc == null) {
                return;
            }
            final ClassLoader loader = comboBox.getClass().getClassLoader();
            final HostClassCache classes =
                    state.classes != null && previousCombo == comboBox ? state.classes : new HostClassCache(loader);
            final Class<?> fn1Class = classes.load(FUNCTION1_CLASS);
            final Object unitInstance = readStaticField(KOTLIN_UNIT_CLASS, KOTLIN_UNIT_INSTANCE, classes);
            final MethodHandle invokeMethod = ReflectHandles.method(fn1Class, "invoke", Object.class);
            final MethodHandle setOnSelected =
                    ReflectHandles.method(comboBox.getClass(), setOnSelectedMethodName(), fn1Class);

            final Object effectiveOriginal = currentFunc != null && currentFunc != state.wrapperProxy
                    ? currentFunc
                    : state.originalOnSelectedFunc;
            final WeakReference<Object> comboBoxRef = new WeakReference<>(comboBox);
            final Object wrapper = previousCombo == comboBox && state.wrapperProxy != null
                    ? state.wrapperProxy
                    : Proxy.newProxyInstance(loader, new Class<?>[] {fn1Class}, (proxy, method, args) -> {
                        if ("invoke".equals(method.getName()) && args != null && args.length == 1) {
                            if (state.reconciling) {
                                return unitInstance;
                            }
                            final Object selected = args[0];
                            if (selected instanceof CustomToolComboItem customItem) {
                                final Consumer<String> customHandler = state.onCustomToolSelected;
                                if (customHandler != null) {
                                    customHandler.accept(customItem.qualifiedId());
                                }
                                return unitInstance;
                            }
                            final Runnable beforeNative = state.onBeforeNativeSelected;
                            if (beforeNative != null) {
                                beforeNative.run();
                            }
                            final Object currentCombo = comboBoxRef.get();
                            final TemporaryDeformComboBoxCallbackBridge.OriginalCallbackState captured =
                                    TemporaryDeformComboBoxCallbackBridge.currentOriginalState(currentCombo, proxy);
                            final Object delegate =
                                    captured.hasCapturedOriginal() ? captured.callback() : state.originalOnSelectedFunc;
                            if (delegate == null || delegate == proxy) {
                                return unitInstance;
                            }
                            return ReflectHandles.invoke2(invokeMethod, delegate, selected);
                        }
                        return handleObjectMethod(proxy, method, args);
                    });
            TemporaryDeformComboBoxCallbackBridge.registerWrapper(comboBox, wrapper, effectiveOriginal);
            ReflectHandles.invoke2(setOnSelected, comboBox, wrapper);
            state.comboBoxRef = comboBoxRef;
            state.classes = classes;
            state.wrapperProxy = wrapper;
            state.originalOnSelectedFunc = effectiveOriginal;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Unable to bind Tool Details dropdown hook: "
                            + failure.getClass().getSimpleName());
        }
    }

    /** Reconciles custom dropdown items, active selection, warp-split visibility, and options UI on all known panels. */
    void reconcileAll(
            final List<ToolDetailEntry> tools,
            final String activeQualifiedId,
            final List<TemporaryDeformOption> activeOptions,
            final BiConsumer<String, String> onOptionChanged,
            final Consumer<String> onCustomToolSelected,
            final Runnable onBeforeNativeSelected) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("tool details reconcile requires EDT");
        }
        for (final Object panel : List.copyOf(panels.keySet())) {
            reconcilePanel(
                    panel,
                    tools,
                    activeQualifiedId,
                    activeOptions,
                    onOptionChanged,
                    onCustomToolSelected,
                    onBeforeNativeSelected);
        }
    }

    /** Reconciles one Tool Details panel instance against the current custom temporary deform state. */
    void reconcilePanel(
            final Object panel,
            final List<ToolDetailEntry> tools,
            final String activeQualifiedId,
            final List<TemporaryDeformOption> activeOptions,
            final BiConsumer<String, String> onOptionChanged,
            final Consumer<String> onCustomToolSelected,
            final Runnable onBeforeNativeSelected) {
        if (panel == null) {
            return;
        }
        ensurePanelHooked(panel, onCustomToolSelected, onBeforeNativeSelected);
        final PanelState state = panels.get(panel);
        if (state == null) {
            return;
        }
        reconcileDropdown(state, tools, activeQualifiedId);
        reconcileWarpSplitVisibility(panel, activeQualifiedId != null);
        reconcileOptionsContainer(panel, state, activeQualifiedId, activeOptions, onOptionChanged);
    }

    /** Restores original listeners and removes all custom UI from tracked Tool Details panels. */
    void clearAll() {
        if (!SwingUtilities.isEventDispatchThread()) {
            return;
        }
        for (final Map.Entry<Object, PanelState> entry : List.copyOf(panels.entrySet())) {
            final Object panel = entry.getKey();
            final PanelState state = entry.getValue();
            try {
                final Object comboBox = state.comboBox();
                if (comboBox != null) {
                    reconcileDropdown(state, List.of(), null);
                    restoreComboCallback(comboBox, state.wrapperProxy, state.originalOnSelectedFunc, state.classes);
                }
                removeOptionsPanel(panel, state);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.warn(
                        LOG_COMPONENT,
                        "Cleanup of Tool Details panel failed: "
                                + failure.getClass().getSimpleName());
            }
        }
        panels.clear();
    }

    private void restoreComboCallback(
            final Object comboBox,
            final Object wrapperProxy,
            final Object fallbackOriginal,
            final HostClassCache classes) {
        if (comboBox == null) {
            return;
        }
        final TemporaryDeformComboBoxCallbackBridge.OriginalCallbackState captured = wrapperProxy != null
                ? TemporaryDeformComboBoxCallbackBridge.unregisterWrapperState(comboBox, wrapperProxy)
                : new TemporaryDeformComboBoxCallbackBridge.OriginalCallbackState(false, false, null);
        final boolean shouldRestore = captured.hasCapturedOriginal() || fallbackOriginal != null;
        if (!shouldRestore || classes == null) {
            return;
        }
        final Object toRestore = captured.hasCapturedOriginal() ? captured.callback() : fallbackOriginal;
        try {
            final Class<?> fn1Class = classes.load(FUNCTION1_CLASS);
            final MethodHandle setOnSelected =
                    ReflectHandles.method(comboBox.getClass(), setOnSelectedMethodName(), fn1Class);
            TemporaryDeformComboBoxCallbackBridge.runRestoring(comboBox, () -> {
                try {
                    ReflectHandles.invoke2(setOnSelected, comboBox, toRestore);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    RuntimeDiagnostics.warn(
                            LOG_COMPONENT,
                            "Restore of Tool Details dropdown listener failed: "
                                    + failure.getClass().getSimpleName());
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Restore of Tool Details dropdown listener failed: "
                            + failure.getClass().getSimpleName());
        }
    }

    // Host JComboBox uses erased item type in Swing model mutation.
    @SuppressWarnings("unchecked")
    private static void reconcileDropdown(
            final PanelState state, final List<ToolDetailEntry> tools, final String activeQualifiedId) {
        final Object comboBox = state.comboBox();
        if (comboBox == null) {
            return;
        }
        final boolean prevReconciling = state.reconciling;
        state.reconciling = true;
        final Optional<MethodHandle> suppressGetter =
                ReflectHandles.optionalDeclaredFieldGetterUp(comboBox.getClass(), SUPPRESS_SELECTION_FIELD);
        final Optional<MethodHandle> suppressSetter =
                ReflectHandles.optionalDeclaredFieldSetterUp(comboBox.getClass(), SUPPRESS_SELECTION_FIELD);
        boolean prevSuppress = false;
        boolean suppressApplied = false;
        try {
            // Mute CComboBox2 action firing while model elements are updated or removed.
            if (suppressGetter.isPresent() && suppressSetter.isPresent()) {
                prevSuppress = Boolean.TRUE.equals(ReflectHandles.invoke1(suppressGetter.get(), comboBox));
                ReflectHandles.invokeObjBool(suppressSetter.get(), comboBox, true);
                suppressApplied = true;
            }
            final Object rawModel =
                    ReflectHandles.invoke1(ReflectHandles.method(comboBox.getClass(), "getModel"), comboBox);
            if (!(rawModel instanceof MutableComboBoxModel<?> model)) {
                return;
            }
            final MutableComboBoxModel<Object> mutableModel = (MutableComboBoxModel<Object>) model;
            final List<ToolDetailEntry> sorted = tools.stream()
                    .sorted(Comparator.comparingInt(ToolDetailEntry::order).thenComparing(ToolDetailEntry::qualifiedId))
                    .toList();
            CustomToolComboItem selectedItem = null;
            if (customItemsMatch(mutableModel, sorted)) {
                selectedItem = findCustomItem(mutableModel, activeQualifiedId);
            } else {
                for (int i = mutableModel.getSize() - 1; i >= 0; i--) {
                    if (mutableModel.getElementAt(i) instanceof CustomToolComboItem) {
                        mutableModel.removeElementAt(i);
                    }
                }
                for (final ToolDetailEntry tool : sorted) {
                    final CustomToolComboItem item = new CustomToolComboItem(tool.qualifiedId(), tool.label());
                    mutableModel.addElement(item);
                    if (tool.qualifiedId().equals(activeQualifiedId)) {
                        selectedItem = item;
                    }
                }
            }
            if (selectedItem != null) {
                // Passing false keeps suppressFiringSelectionEvent true inside CComboBox2.setSelectedItem.
                ReflectHandles.invokeObjObjBool(
                        ReflectHandles.method(comboBox.getClass(), "setSelectedItem", Object.class, boolean.class),
                        comboBox,
                        selectedItem,
                        false);
            }
            ReflectHandles.invoke1(ReflectHandles.method(comboBox.getClass(), "updatePopupWidth"), comboBox);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Dropdown reconciliation failed safely: "
                            + failure.getClass().getSimpleName());
        } finally {
            if (suppressApplied) {
                try {
                    ReflectHandles.invokeObjBool(suppressSetter.get(), comboBox, prevSuppress);
                } catch (ReflectiveOperationException ignored) {
                }
            }
            state.reconciling = prevReconciling;
        }
    }

    private static boolean customItemsMatch(
            final MutableComboBoxModel<Object> model, final List<ToolDetailEntry> expected) {
        final List<CustomToolComboItem> existing = new java.util.ArrayList<>();
        for (int i = 0; i < model.getSize(); i++) {
            if (model.getElementAt(i) instanceof CustomToolComboItem item) {
                existing.add(item);
            }
        }
        if (existing.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < existing.size(); i++) {
            final CustomToolComboItem item = existing.get(i);
            final ToolDetailEntry entry = expected.get(i);
            if (!item.qualifiedId().equals(entry.qualifiedId()) || !item.label().equals(entry.label())) {
                return false;
            }
        }
        return true;
    }

    private static CustomToolComboItem findCustomItem(
            final MutableComboBoxModel<Object> model, final String activeQualifiedId) {
        if (activeQualifiedId == null) {
            return null;
        }
        for (int i = 0; i < model.getSize(); i++) {
            if (model.getElementAt(i) instanceof CustomToolComboItem item
                    && item.qualifiedId().equals(activeQualifiedId)) {
                return item;
            }
        }
        return null;
    }

    private static void reconcileWarpSplitVisibility(final Object panel, final boolean customActive) {
        if (!customActive) {
            return;
        }
        try {
            final Object warpSplitBox = readField(panel, WARP_SPLIT_BOX_FIELD);
            if (warpSplitBox != null) {
                ReflectHandles.invokeObjBool(
                        ReflectHandles.method(warpSplitBox.getClass(), "setVisible", boolean.class),
                        warpSplitBox,
                        false);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void reconcileOptionsContainer(
            final Object panel,
            final PanelState state,
            final String activeQualifiedId,
            final List<TemporaryDeformOption> activeOptions,
            final BiConsumer<String, String> onOptionChanged) {
        final Container rootContainer = resolveRootContainer(panel);
        if (rootContainer == null) {
            return;
        }
        final boolean shouldShow = activeQualifiedId != null && activeOptions != null && !activeOptions.isEmpty();
        if (!shouldShow) {
            removeOptionsPanel(panel, state);
            return;
        }
        JPanel optionsPanel = state.optionsPanel;
        if (optionsPanel == null) {
            optionsPanel = new JPanel(new BorderLayout());
            optionsPanel.setOpaque(false);
            optionsPanel.putClientProperty(OPTIONS_PANEL_MARKER, Boolean.TRUE);
            state.optionsPanel = optionsPanel;
        }
        populateOptionsPanel(optionsPanel, activeOptions, onOptionChanged);
        if (optionsPanel.getParent() != rootContainer) {
            final int insertIndex = findInsertIndexBeforeUnbind(rootContainer, panel);
            if (insertIndex >= 0) {
                rootContainer.add(optionsPanel, insertIndex);
            } else {
                rootContainer.add(optionsPanel);
            }
        }
        optionsPanel.setVisible(true);
        rootContainer.revalidate();
        rootContainer.repaint();
    }

    private static void removeOptionsPanel(final Object panel, final PanelState state) {
        if (state.optionsPanel == null) {
            return;
        }
        final Container parent = state.optionsPanel.getParent();
        if (parent != null) {
            parent.remove(state.optionsPanel);
            parent.revalidate();
            parent.repaint();
        }
        state.optionsPanel.removeAll();
        state.optionsPanel = null;
    }

    private static void populateOptionsPanel(
            final JPanel container,
            final List<TemporaryDeformOption> options,
            final BiConsumer<String, String> onOptionChanged) {
        container.removeAll();
        final JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        final boolean[] building = {true};
        int row = 0;
        for (final TemporaryDeformOption option : options) {
            if (option instanceof TemporaryDeformOption.Choice choice) {
                final GridBagConstraints labelGbc = new GridBagConstraints();
                labelGbc.gridx = 0;
                labelGbc.gridy = row;
                labelGbc.anchor = GridBagConstraints.WEST;
                labelGbc.insets = new Insets(TOP_INSET, SIDE_INSET, 0, GRID_GAP);
                form.add(new JLabel(choice.label()), labelGbc);

                final ChoiceOptionItem[] items = choice.items().stream()
                        .map(item -> new ChoiceOptionItem(item.value(), item.label()))
                        .toArray(ChoiceOptionItem[]::new);
                final JComboBox<ChoiceOptionItem> combo = new JComboBox<>(items);
                for (final ChoiceOptionItem item : items) {
                    if (item.value().equals(choice.selectedValue())) {
                        combo.setSelectedItem(item);
                        break;
                    }
                }
                combo.addActionListener(ignored -> {
                    if (building[0]) {
                        return;
                    }
                    if (combo.getSelectedItem() instanceof ChoiceOptionItem selected) {
                        onOptionChanged.accept(choice.id(), selected.value());
                    }
                });

                final GridBagConstraints fieldGbc = new GridBagConstraints();
                fieldGbc.gridx = 1;
                fieldGbc.gridy = row;
                fieldGbc.weightx = 1.0;
                fieldGbc.fill = GridBagConstraints.HORIZONTAL;
                fieldGbc.insets = new Insets(TOP_INSET, 0, 0, SIDE_INSET);
                form.add(combo, fieldGbc);
                row++;
            } else if (option instanceof TemporaryDeformOption.Toggle toggle) {
                final JCheckBox checkBox = new JCheckBox(toggle.label(), toggle.selected());
                checkBox.setOpaque(false);
                checkBox.addActionListener(ignored -> {
                    if (building[0]) {
                        return;
                    }
                    onOptionChanged.accept(toggle.id(), Boolean.toString(checkBox.isSelected()));
                });
                final GridBagConstraints gbc = new GridBagConstraints();
                gbc.gridx = 0;
                gbc.gridy = row;
                gbc.gridwidth = 2;
                gbc.anchor = GridBagConstraints.WEST;
                gbc.insets = new Insets(TOP_INSET, SIDE_INSET, 0, SIDE_INSET);
                form.add(checkBox, gbc);
                row++;
            }
        }
        building[0] = false;
        container.add(form, BorderLayout.CENTER);
    }

    private static Container resolveRootContainer(final Object panel) {
        try {
            final Object vbox = readField(panel, ROOT_VBOX_FIELD);
            if (vbox == null) {
                return null;
            }
            final Object jc = ReflectHandles.invoke1(ReflectHandles.method(vbox.getClass(), "getJComponent"), vbox);
            return jc instanceof Container container ? container : null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static int findInsertIndexBeforeUnbind(final Container rootContainer, final Object panel) {
        try {
            final Object unbindBtn = readField(panel, UNBIND_BUTTON_FIELD);
            if (unbindBtn == null) {
                return -1;
            }
            final Object unbindSwing =
                    ReflectHandles.invoke1(ReflectHandles.method(unbindBtn.getClass(), "getJButton"), unbindBtn);
            if (!(unbindSwing instanceof Component unbindComp)) {
                return -1;
            }
            final Component[] children = rootContainer.getComponents();
            for (int i = 0; i < children.length; i++) {
                if (children[i] == unbindComp
                        || (children[i] instanceof Container sub && isDescendant(sub, unbindComp))) {
                    return i;
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return -1;
    }

    private static boolean isDescendant(final Container parent, final Component target) {
        for (final Component child : parent.getComponents()) {
            if (child == target) {
                return true;
            }
            if (child instanceof Container nested && isDescendant(nested, target)) {
                return true;
            }
        }
        return false;
    }

    private Object findDeformMethodComboBox(final Object inspectorObject) throws ReflectiveOperationException {
        if (inspectorObject == null) {
            return null;
        }
        final String expectedComboClass = comboBoxClassName();
        final Object childrenObj = ReflectHandles.invoke1(
                ReflectHandles.method(inspectorObject.getClass(), "getChildPropertyAndInspectors"), inspectorObject);
        if (!(childrenObj instanceof Iterable<?> iterable)) {
            return null;
        }
        for (final Object pair : iterable) {
            for (final Field field : ReflectAccess.declaredFieldsUp(pair.getClass())) {
                if (field.getDeclaringClass() != pair.getClass()) {
                    continue;
                }
                ReflectAccess.open(field);
                final Object candidate = field.get(pair);
                if (candidate == null) {
                    continue;
                }
                if (expectedComboClass.equals(candidate.getClass().getName())) {
                    return candidate;
                }
                final Optional<MethodHandle> enumCombo =
                        ReflectHandles.optionalDeclaredFieldGetterUp(candidate.getClass(), ENUM_COMBO_FIELD);
                if (enumCombo.isPresent()) {
                    final Object combo = ReflectHandles.invoke1(enumCombo.get(), candidate);
                    if (combo != null
                            && expectedComboClass.equals(combo.getClass().getName())) {
                        return combo;
                    }
                }
            }
        }
        return null;
    }

    private static Object readField(final Object target, final String name) throws ReflectiveOperationException {
        return ReflectHandles.invoke1(ReflectHandles.declaredFieldGetterUp(target.getClass(), name), target);
    }

    private static Object readStaticField(final String className, final String fieldName, final HostClassCache classes)
            throws ReflectiveOperationException {
        final Class<?> type = classes.load(className, true);
        return ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(type, fieldName));
    }

    private static Object handleObjectMethod(final Object proxy, final Method method, final Object[] args) {
        return switch (method.getName()) {
            case "equals" -> args != null && args.length == 1 && proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "TurboismTemporaryDeformOnSelectedWrapper";
            default -> null;
        };
    }

    private static final class PanelState {
        private boolean reconciling;
        private WeakReference<Object> comboBoxRef;
        private HostClassCache classes;
        private Object wrapperProxy;
        private Object originalOnSelectedFunc;
        private Consumer<String> onCustomToolSelected;
        private Runnable onBeforeNativeSelected;
        private JPanel optionsPanel;

        private Object comboBox() {
            return comboBoxRef != null ? comboBoxRef.get() : null;
        }
    }

    /** Custom dropdown entry rendered inside Cubism's native Deform Method combo box. */
    static final class CustomToolComboItem {
        private final String qualifiedId;
        private final String label;

        CustomToolComboItem(final String qualifiedId, final String label) {
            this.qualifiedId = Objects.requireNonNull(qualifiedId, "qualifiedId");
            this.label = Objects.requireNonNull(label, "label");
        }

        String qualifiedId() {
            return qualifiedId;
        }

        String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private record ChoiceOptionItem(String value, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** Dropdown entry metadata for custom temporary deform tools. */
    record ToolDetailEntry(String qualifiedId, String label, int order) {}
}
