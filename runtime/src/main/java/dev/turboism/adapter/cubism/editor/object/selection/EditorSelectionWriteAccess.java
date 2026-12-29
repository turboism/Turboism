package dev.turboism.adapter.cubism.editor.object.selection;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.model.ModelSelectionWritePort;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.JComponent;

/**
 * Host-thread selection write adapter backed exclusively by verified Editor model selectors.
 *
 * <p>All mutations execute synchronously on {@link EditorHostThread} and fail closed with a typed
 * {@link ModelSelectionResult} whenever required selectors are unauthorized or no active modeling
 * document is open.
 */
public final class EditorSelectionWriteAccess implements ModelSelectionWritePort, AutoCloseable {

    /** Adapter slice identifier governing verified editor-model selection selectors. */
    public static final String ADAPTER_SLICE_ID =
            dev.turboism.mapping.verification.selector.EditorSelectionReadSelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifier required for verified model object selection writes. */
    public static final String OBJECT_SELECTION_CAPABILITY = "cubism.editor-model.selection.write";
    /** Capability identifier required for verified parameter row selection writes. */
    public static final String PARAMETER_SELECTION_CAPABILITY = "cubism.editor-model.parameter-selection.write";

    private static final String APP_CONTROLLER_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String APP_CONTROLLER_UPDATE_MANAGER = "cubism.editor-model.app-controller.update-manager";
    private static final String APP_CONTROLLER_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String APP_CONTROLLER_MAIN_FRAME = "cubism.editor-model.app-controller.main-frame";
    private static final String MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String MODELING_DOCUMENT_MODEL_SOURCE = "cubism.editor-model.modeling-document.model-source";
    private static final String MODEL_SOURCE_ALL_OBJECTS = "cubism.editor-model.model-source.all-objects";
    private static final String MODEL_SOURCE_ALL_PARAMETERS = "cubism.editor-model.model-source.all-parameters";
    private static final String CONTROLLABLE_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String CONTROLLABLE_SOURCE_GUID = "cubism.editor-model.parameter-controllable-source.guid";
    private static final String PARAMETER_SOURCE_ID = "cubism.editor-model.parameter-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ROTATION_SOURCE_CLASS = "cubism.editor-model.rotation-source.class";
    private static final String PART_SOURCE_CLASS = "cubism.editor-model.part-source.class";
    private static final String GLUE_SOURCE_CLASS = "cubism.editor-model.glue-source.class";
    private static final String ART_PATH_SOURCE_CLASS = "cubism.editor-model.art-path-source.class";
    private static final String ALIAS_SOURCE_CLASS = "cubism.editor-model.alias-source.class";
    private static final String UPDATE_MANAGER_SET_SELECTION = "cubism.editor-model.update-manager.set-selection";
    private static final String UPDATE_MANAGER_CLEAR_SELECTION = "cubism.editor-model.update-manager.clear-selection";

    private static final String MAIN_FRAME_PARAMETER_PALETTE = "cubism.editor-model.main-frame.parameter-palette";
    private static final String PARAMETER_PALETTE_VIEW = "cubism.editor-model.parameter-palette.view";
    private static final String PARAMETER_PALETTE_VIEW_OPERATION =
            "cubism.editor-model.parameter-palette-view.operation";
    private static final String PARAMETER_OPERATION_ROWS = "cubism.editor-model.parameter-operation.rows";
    private static final String PARAMETER_OPERATION_ROW_LAYOUT = "cubism.editor-model.parameter-operation.row-layout";
    private static final String PARAMETER_ROW_CONTAINER_CHILDREN =
            "cubism.editor-model.parameter-row-container.children";
    private static final String PARAMETER_GROUP_ROW_LAYOUT = "cubism.editor-model.parameter-group-row.layout";
    private static final String PARAMETER_OPERATION_CLEAR_SELECTION =
            "cubism.editor-model.parameter-operation.clear-selection";
    private static final String PARAMETER_OPERATION_SELECT_ROW = "cubism.editor-model.parameter-operation.select-row";
    private static final String PARAMETER_ROW_MAIN_WIDGET = "cubism.editor-model.parameter-row.main-widget";
    private static final String WIDGET_JCOMPONENT = "cubism.editor-model.widget.jcomponent";
    private static final String PARAMETER_ROW_PARAMETERS = "object-context-menu.parameter.row-parameters";

    /** Verified selector aliases required for model object selection writes. */
    public static final Set<String> OBJECT_SELECTION_ALIASES = Set.of(
            APP_CONTROLLER_INSTANCE,
            APP_CONTROLLER_UPDATE_MANAGER,
            APP_CONTROLLER_CURRENT_DOCUMENT,
            MODELING_DOCUMENT_CLASS,
            MODELING_DOCUMENT_MODEL_SOURCE,
            MODEL_SOURCE_ALL_OBJECTS,
            CONTROLLABLE_SOURCE_ID,
            CONTROLLABLE_SOURCE_GUID,
            ID_VALUE,
            ART_MESH_SOURCE_CLASS,
            WARP_SOURCE_CLASS,
            ROTATION_SOURCE_CLASS,
            PART_SOURCE_CLASS,
            GLUE_SOURCE_CLASS,
            ART_PATH_SOURCE_CLASS,
            UPDATE_MANAGER_SET_SELECTION,
            UPDATE_MANAGER_CLEAR_SELECTION);

    private static final Set<String> ALIAS_SELECTION_ALIASES = Set.of(ALIAS_SOURCE_CLASS);

    /** Verified selector aliases required for parameter row selection and scroll writes. */
    public static final Set<String> PARAMETER_SELECTION_ALIASES = Set.of(
            APP_CONTROLLER_INSTANCE,
            APP_CONTROLLER_CURRENT_DOCUMENT,
            MODELING_DOCUMENT_CLASS,
            MODELING_DOCUMENT_MODEL_SOURCE,
            MODEL_SOURCE_ALL_PARAMETERS,
            PARAMETER_SOURCE_ID,
            ID_VALUE,
            APP_CONTROLLER_MAIN_FRAME,
            MAIN_FRAME_PARAMETER_PALETTE,
            PARAMETER_PALETTE_VIEW,
            PARAMETER_PALETTE_VIEW_OPERATION,
            PARAMETER_OPERATION_ROWS,
            PARAMETER_OPERATION_CLEAR_SELECTION,
            PARAMETER_OPERATION_SELECT_ROW,
            PARAMETER_ROW_MAIN_WIDGET,
            WIDGET_JCOMPONENT,
            PARAMETER_ROW_PARAMETERS);

    private final java.util.function.Supplier<java.util.Optional<VerifiedMemberResolver>> resolverSupplier;
    private VerifiedMemberResolver cachedResolver;
    private GeneratedEditorSelectionWriteCallSites cachedCallSites;

    /**
     * Creates a selection write access backed by {@code resolver}.
     *
     * @param resolver verified member resolver for the editor-model family
     */
    public EditorSelectionWriteAccess(final VerifiedMemberResolver resolver) {
        final VerifiedMemberResolver checked = Objects.requireNonNull(resolver, "resolver");
        this.resolverSupplier = () -> java.util.Optional.of(checked);
    }

    /**
     * Creates a selection write access resolving the active host's verified member resolver lazily.
     *
     * @param resolverSupplier supplier returning the active resolver, or empty when unavailable
     */
    public EditorSelectionWriteAccess(
            final java.util.function.Supplier<java.util.Optional<VerifiedMemberResolver>> resolverSupplier) {
        this.resolverSupplier = Objects.requireNonNull(resolverSupplier, "resolverSupplier");
    }

    private synchronized GeneratedEditorSelectionWriteCallSites callSites(final VerifiedMemberResolver resolver) {
        if (cachedResolver == resolver && cachedCallSites != null && !cachedCallSites.isClosed()) {
            return cachedCallSites;
        }
        final GeneratedEditorSelectionWriteCallSites previous = cachedCallSites;
        cachedResolver = null;
        cachedCallSites = null;
        if (previous != null) {
            previous.close();
        }
        final GeneratedEditorSelectionWriteCallSites opened = GeneratedEditorSelectionWriteCallSites.bind(resolver);
        cachedResolver = resolver;
        cachedCallSites = opened;
        return opened;
    }

    @Override
    public synchronized void close() {
        final GeneratedEditorSelectionWriteCallSites previous = cachedCallSites;
        cachedResolver = null;
        cachedCallSites = null;
        if (previous != null) {
            previous.close();
        }
    }

    /**
     * Returns a fail-closed selection write access with no active host resolver.
     *
     * @return an unavailable write access
     */
    public static EditorSelectionWriteAccess unavailable() {
        return new EditorSelectionWriteAccess(java.util.Optional::empty);
    }

    /**
     * Returns whether object selection write selectors are authorized on the active host.
     *
     * @return {@code true} when object selection is authorized
     */
    public boolean objectSelectionAuthorized() {
        return activeResolver()
                .map(r -> r.authorizesFeature(ADAPTER_SLICE_ID, OBJECT_SELECTION_CAPABILITY, OBJECT_SELECTION_ALIASES))
                .orElse(false);
    }

    /**
     * Returns whether parameter row selection write selectors are authorized on the active host.
     *
     * @return {@code true} when parameter row selection is authorized
     */
    public boolean parameterSelectionAuthorized() {
        return activeResolver()
                .map(r -> r.authorizesFeature(
                        ADAPTER_SLICE_ID, PARAMETER_SELECTION_CAPABILITY, PARAMETER_SELECTION_ALIASES))
                .orElse(false);
    }

    private java.util.Optional<VerifiedMemberResolver> activeResolver() {
        final java.util.Optional<VerifiedMemberResolver> resolved = resolverSupplier.get();
        return resolved == null ? java.util.Optional.empty() : resolved;
    }

    /**
     * Returns whether at least one selection write route is authorized on the active host.
     *
     * @return {@code true} when object or parameter selection is authorized
     */
    @Override
    public boolean isAvailable() {
        return objectSelectionAuthorized() || parameterSelectionAuthorized();
    }

    /**
     * Selects a single model object on the Editor host thread.
     *
     * @param target the model object reference to select
     * @return the selection outcome
     */
    @Override
    public ModelSelectionResult selectObject(final ModelObjectReference target) {
        Objects.requireNonNull(target, "target");
        return selectObjects(List.of(target));
    }

    /**
     * Selects multiple model objects in a single batch on the Editor host thread.
     *
     * @param targets the model object references to select
     * @return the selection outcome
     */
    @Override
    public ModelSelectionResult selectObjects(final List<ModelObjectReference> targets) {
        Objects.requireNonNull(targets, "targets");
        final List<ModelObjectReference> copy = List.copyOf(targets);
        if (copy.isEmpty()) {
            return clearSelection();
        }
        final VerifiedMemberResolver resolver = activeResolver().orElse(null);
        if (resolver == null
                || !resolver.authorizesFeature(
                        ADAPTER_SLICE_ID, OBJECT_SELECTION_CAPABILITY, OBJECT_SELECTION_ALIASES)) {
            return ModelSelectionResult.unavailable(
                    "Object selection is not authorized on the active Cubism Editor host.");
        }
        for (final ModelObjectReference target : copy) {
            if (target.kind() == ModelObjectKind.ALIAS
                    && !resolver.authorizesFeature(
                            ADAPTER_SLICE_ID, OBJECT_SELECTION_CAPABILITY, ALIAS_SELECTION_ALIASES)) {
                return ModelSelectionResult.unavailable("Selection is not supported for object kind "
                        + ModelObjectKind.ALIAS + " on the active Cubism Editor host.");
            }
        }
        try {
            return EditorHostThread.dispatch(
                    "modelSelection.selectObjects", () -> selectObjectsOnHostThread(resolver, copy));
        } catch (RuntimeException error) {
            return ModelSelectionResult.unavailable(
                    error.getMessage() == null ? "Failed to select model objects." : error.getMessage());
        }
    }

    /**
     * Clears the current model object selection on the Editor host thread.
     *
     * @return the selection outcome
     */
    @Override
    public ModelSelectionResult clearSelection() {
        final VerifiedMemberResolver resolver = activeResolver().orElse(null);
        if (resolver == null
                || !resolver.authorizesFeature(
                        ADAPTER_SLICE_ID, OBJECT_SELECTION_CAPABILITY, OBJECT_SELECTION_ALIASES)) {
            return ModelSelectionResult.unavailable(
                    "Object selection is not authorized on the active Cubism Editor host.");
        }
        try {
            return EditorHostThread.dispatch(
                    "modelSelection.clearSelection", () -> clearSelectionOnHostThread(resolver));
        } catch (RuntimeException error) {
            return ModelSelectionResult.unavailable(
                    error.getMessage() == null ? "Failed to clear model selection." : error.getMessage());
        }
    }

    /**
     * Selects a single parameter row in the Editor Parameter Palette and scrolls it into view on
     * the Editor host thread.
     *
     * @param parameterId the parameter identifier to select
     * @return the selection outcome
     */
    @Override
    public ModelSelectionResult selectParameter(final ParameterId parameterId) {
        Objects.requireNonNull(parameterId, "parameterId");
        final VerifiedMemberResolver resolver = activeResolver().orElse(null);
        if (resolver == null
                || !resolver.authorizesFeature(
                        ADAPTER_SLICE_ID, PARAMETER_SELECTION_CAPABILITY, PARAMETER_SELECTION_ALIASES)) {
            return ModelSelectionResult.unavailable(
                    "Parameter row selection is not authorized on the active Cubism Editor host.");
        }
        try {
            return EditorHostThread.dispatch(
                    "modelSelection.selectParameter", () -> selectParameterOnHostThread(resolver, parameterId));
        } catch (RuntimeException error) {
            return ModelSelectionResult.unavailable(
                    error.getMessage() == null ? "Failed to select parameter row." : error.getMessage());
        }
    }

    private ModelSelectionResult selectObjectsOnHostThread(
            final VerifiedMemberResolver resolver, final List<ModelObjectReference> targets) {
        EditorHostThread.requireHostThread("modelSelection.selectObjects");
        final GeneratedEditorSelectionWriteCallSites sites = callSites(resolver);
        final VerifiedMethodCallSite appControllerInstance = sites.appControllerInstance();
        final VerifiedMethodCallSite currentDocument = sites.appControllerCurrentDocument();
        final VerifiedClassCheck modelingDocumentClass = sites.modelingDocumentClass();
        final VerifiedMethodCallSite modelingDocumentModelSource = sites.modelingDocumentModelSource();
        final VerifiedMethodCallSite appControllerUpdateManager = sites.appControllerUpdateManager();
        final VerifiedMethodCallSite modelSourceAllObjects = sites.modelSourceAllObjects();
        final VerifiedMethodCallSite controllableSourceId = sites.controllableSourceId();
        final VerifiedMethodCallSite idValue = sites.idValue();
        final VerifiedMethodCallSite controllableSourceGuid = sites.controllableSourceGuid();
        final VerifiedMethodCallSite setSelection = sites.updateManagerSetSelection();

        final Map<ModelObjectKind, VerifiedClassCheck> classChecks = new EnumMap<>(ModelObjectKind.class);
        for (final ModelObjectReference target : targets) {
            classChecks.computeIfAbsent(target.kind(), kind -> classCheckFor(sites, kind));
        }

        final Object app = appControllerInstance.invokeStatic();
        if (app == null) {
            return ModelSelectionResult.unavailable("Cubism Editor application controller is unavailable.");
        }
        final Object document = currentDocument.invoke(app);
        if (!modelingDocumentClass.isInstance(document)) {
            return ModelSelectionResult.unavailable("No active modeling document.");
        }
        final Object modelSource = modelingDocumentModelSource.invoke(document);
        if (modelSource == null) {
            return ModelSelectionResult.unavailable("Active model source is unavailable.");
        }
        final Object updateManager = appControllerUpdateManager.invoke(app);
        if (updateManager == null) {
            return ModelSelectionResult.unavailable("Editor update manager is unavailable.");
        }
        final Object allObjects = modelSourceAllObjects.invoke(modelSource);
        if (!(allObjects instanceof Iterable<?> iterable)) {
            return ModelSelectionResult.unavailable("Editor model object collection is unavailable.");
        }
        final Set<ModelObjectReference> pending = new HashSet<>(targets);
        final Map<ModelObjectReference, Object> matchedByRef = new HashMap<>(pending.size());
        for (final Object source : iterable) {
            if (source == null) {
                continue;
            }
            ModelObjectKind matchedKind = null;
            for (final Map.Entry<ModelObjectKind, VerifiedClassCheck> entry : classChecks.entrySet()) {
                if (entry.getValue().isInstance(source)) {
                    matchedKind = entry.getKey();
                    break;
                }
            }
            if (matchedKind == null) {
                continue;
            }
            final String id = idText(idValue, controllableSourceId.invoke(source));
            if (id == null) {
                continue;
            }
            final ModelObjectReference key = new ModelObjectReference(matchedKind, id);
            if (pending.contains(key)) {
                matchedByRef.putIfAbsent(key, source);
                if (matchedByRef.size() == pending.size()) {
                    break;
                }
            }
        }
        final Set<Object> orderedGuids = new LinkedHashSet<>(targets.size());
        for (final ModelObjectReference target : targets) {
            final Object matched = matchedByRef.get(target);
            if (matched == null) {
                return ModelSelectionResult.notFound("Model object not found: " + target.kind() + ":" + target.id());
            }
            final Object guid = controllableSourceGuid.invoke(matched);
            if (guid == null) {
                return ModelSelectionResult.unavailable("Model object GUID is unavailable for: " + target.id());
            }
            orderedGuids.add(guid);
        }
        setSelection.invoke(updateManager, document, List.copyOf(orderedGuids), Boolean.FALSE, Boolean.TRUE);
        return ModelSelectionResult.selected();
    }

    private ModelSelectionResult clearSelectionOnHostThread(final VerifiedMemberResolver resolver) {
        EditorHostThread.requireHostThread("modelSelection.clearSelection");
        final GeneratedEditorSelectionWriteCallSites sites = callSites(resolver);
        final VerifiedMethodCallSite appControllerInstance = sites.appControllerInstance();
        final VerifiedMethodCallSite currentDocument = sites.appControllerCurrentDocument();
        final VerifiedClassCheck modelingDocumentClass = sites.modelingDocumentClass();
        final VerifiedMethodCallSite appControllerUpdateManager = sites.appControllerUpdateManager();
        final VerifiedMethodCallSite clearSelection = sites.updateManagerClearSelection();

        final Object app = appControllerInstance.invokeStatic();
        if (app == null) {
            return ModelSelectionResult.unavailable("Cubism Editor application controller is unavailable.");
        }
        final Object document = currentDocument.invoke(app);
        if (!modelingDocumentClass.isInstance(document)) {
            return ModelSelectionResult.unavailable("No active modeling document.");
        }
        final Object updateManager = appControllerUpdateManager.invoke(app);
        if (updateManager == null) {
            return ModelSelectionResult.unavailable("Editor update manager is unavailable.");
        }
        clearSelection.invoke(updateManager, document, Boolean.FALSE, Boolean.TRUE);
        return ModelSelectionResult.selected();
    }

    private ModelSelectionResult selectParameterOnHostThread(
            final VerifiedMemberResolver resolver, final ParameterId parameterId) {
        EditorHostThread.requireHostThread("modelSelection.selectParameter");
        final GeneratedEditorSelectionWriteCallSites sites = callSites(resolver);
        final VerifiedMethodCallSite appControllerInstance = sites.appControllerInstance();
        final VerifiedMethodCallSite currentDocument = sites.appControllerCurrentDocument();
        final VerifiedClassCheck modelingDocumentClass = sites.modelingDocumentClass();
        final VerifiedMethodCallSite modelingDocumentModelSource = sites.modelingDocumentModelSource();
        final VerifiedMethodCallSite modelSourceAllParameters = sites.modelSourceAllParameters();
        final VerifiedMethodCallSite parameterSourceId = sites.parameterSourceId();
        final VerifiedMethodCallSite idValue = sites.idValue();
        final VerifiedMethodCallSite appControllerMainFrame = sites.appControllerMainFrame();
        final VerifiedMethodCallSite mainFrameParameterPalette = sites.mainFrameParameterPalette();
        final VerifiedMethodCallSite parameterPaletteView = sites.parameterPaletteView();
        final VerifiedMethodCallSite parameterPaletteViewOperation = sites.parameterPaletteViewOperation();
        final VerifiedMethodCallSite parameterOperationRows = sites.parameterOperationRows();
        final VerifiedMethodCallSite parameterRowParameters = sites.parameterRowParameters();
        final VerifiedMethodCallSite clearSelection = sites.parameterOperationClearSelection();
        final VerifiedMethodCallSite selectRow = sites.parameterOperationSelectRow();
        final VerifiedMethodCallSite parameterRowMainWidget = sites.parameterRowMainWidget();
        final VerifiedMethodCallSite widgetJComponent = sites.widgetJComponent();

        final Object app = appControllerInstance.invokeStatic();
        if (app == null) {
            return ModelSelectionResult.unavailable("Cubism Editor application controller is unavailable.");
        }
        final Object document = currentDocument.invoke(app);
        if (!modelingDocumentClass.isInstance(document)) {
            return ModelSelectionResult.unavailable("No active modeling document.");
        }
        final Object modelSource = modelingDocumentModelSource.invoke(document);
        if (modelSource == null) {
            return ModelSelectionResult.unavailable("Active model source is unavailable.");
        }
        if (!parameterExists(modelSourceAllParameters, parameterSourceId, idValue, modelSource, parameterId.value())) {
            return ModelSelectionResult.notFound("Parameter not found: " + parameterId.value());
        }
        final Object frame = appControllerMainFrame.invoke(app);
        final Object palette = frame == null ? null : mainFrameParameterPalette.invoke(frame);
        final Object view = palette == null ? null : parameterPaletteView.invoke(palette);
        final Object operation = view == null ? null : parameterPaletteViewOperation.invoke(view);
        if (operation == null) {
            return ModelSelectionResult.unavailable("Parameter Palette operation is unavailable.");
        }
        final List<Object> rows = collectParameterRows(resolver, sites, parameterOperationRows, operation);
        final Object matchedRow =
                findRowForParameter(parameterRowParameters, parameterSourceId, idValue, rows, parameterId.value());
        if (matchedRow == null) {
            return ModelSelectionResult.unavailable(
                    "Parameter row is not visible in Parameter Palette: " + parameterId.value());
        }
        clearSelection.invoke(operation);
        selectRow.invoke(operation, matchedRow, Boolean.TRUE, Boolean.TRUE);
        scrollRowIntoView(parameterRowMainWidget, widgetJComponent, matchedRow);
        return ModelSelectionResult.selected();
    }

    private boolean parameterExists(
            final VerifiedMethodCallSite modelSourceAllParameters,
            final VerifiedMethodCallSite parameterSourceId,
            final VerifiedMethodCallSite idValue,
            final Object modelSource,
            final String parameterId) {
        final Object allParameters = modelSourceAllParameters.invoke(modelSource);
        if (!(allParameters instanceof Iterable<?> iterable)) {
            return false;
        }
        for (final Object source : iterable) {
            if (source != null && parameterId.equals(idText(idValue, parameterSourceId.invoke(source)))) {
                return true;
            }
        }
        return false;
    }

    private List<Object> collectParameterRows(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorSelectionWriteCallSites sites,
            final VerifiedMethodCallSite parameterOperationRows,
            final Object operation) {
        final List<Object> rows = new ArrayList<>();
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object topLevel = parameterOperationRows.invoke(operation);
        if (topLevel instanceof Iterable<?> iterable) {
            for (final Object row : iterable) {
                if (row != null && visited.add(row)) {
                    rows.add(row);
                }
            }
        }
        final VerifiedMethodCallSite rowLayout = sites.parameterOperationRowLayout();
        final VerifiedMethodCallSite containerChildren = sites.parameterRowContainerChildren();
        final VerifiedMethodCallSite groupRowLayout = sites.parameterGroupRowLayout();
        if (rowLayout != null && containerChildren != null && groupRowLayout != null) {
            final Object layout = rowLayout.invoke(operation);
            if (layout != null) {
                collectLayoutRows(resolver, containerChildren, groupRowLayout, layout, rows, visited);
            }
        }
        return rows;
    }

    private void collectLayoutRows(
            final VerifiedMemberResolver resolver,
            final VerifiedMethodCallSite containerChildren,
            final VerifiedMethodCallSite groupRowLayout,
            final Object root,
            final List<Object> rows,
            final Set<Object> visited) {
        final ArrayDeque<Object> layouts = new ArrayDeque<>();
        final Set<Object> visitedLayouts = Collections.newSetFromMap(new IdentityHashMap<>());
        final String groupOwner = resolver.verifiedSelector(PARAMETER_GROUP_ROW_LAYOUT)
                .ownerInternalName()
                .replace('/', '.');
        layouts.add(root);
        while (!layouts.isEmpty()) {
            final Object layout = layouts.removeFirst();
            if (!visitedLayouts.add(layout)) {
                continue;
            }
            final Object children = containerChildren.invoke(layout);
            if (!(children instanceof Iterable<?> iterable)) {
                continue;
            }
            for (final Object child : iterable) {
                if (child == null) {
                    continue;
                }
                if (visited.add(child)) {
                    rows.add(child);
                }
                if (child.getClass().getName().equals(groupOwner)) {
                    final Object nested = groupRowLayout.invoke(child);
                    if (nested != null) {
                        layouts.add(nested);
                    }
                }
            }
        }
    }

    private Object findRowForParameter(
            final VerifiedMethodCallSite parameterRowParameters,
            final VerifiedMethodCallSite parameterSourceId,
            final VerifiedMethodCallSite idValue,
            final List<Object> rows,
            final String parameterId) {
        for (final Object row : rows) {
            try {
                final Object params = parameterRowParameters.invoke(row);
                if (!(params instanceof Iterable<?> iterable)) {
                    continue;
                }
                for (final Object paramSource : iterable) {
                    if (paramSource != null
                            && parameterId.equals(idText(idValue, parameterSourceId.invoke(paramSource)))) {
                        return row;
                    }
                }
            } catch (RuntimeException ignored) {
                // Non-parameter rows (e.g., folder headers) do not implement the parameter-row contract.
            }
        }
        return null;
    }

    private void scrollRowIntoView(
            final VerifiedMethodCallSite parameterRowMainWidget,
            final VerifiedMethodCallSite widgetJComponent,
            final Object row) {
        final Object mainWidget = parameterRowMainWidget.invoke(row);
        if (mainWidget == null) {
            return;
        }
        final Object jComponent = widgetJComponent.invoke(mainWidget);
        if (jComponent instanceof JComponent component) {
            component.scrollRectToVisible(
                    new Rectangle(0, 0, Math.max(1, component.getWidth()), Math.max(1, component.getHeight())));
        }
    }

    private String idText(final VerifiedMethodCallSite idValue, final Object idObject) {
        if (idObject == null) {
            return null;
        }
        final Object value = idValue.invoke(idObject);
        return value instanceof String text ? text : null;
    }

    private static VerifiedClassCheck classCheckFor(
            final GeneratedEditorSelectionWriteCallSites sites, final ModelObjectKind kind) {
        return switch (kind) {
            case ART_MESH -> sites.artMeshSourceClass();
            case WARP_DEFORMER -> sites.warpSourceClass();
            case ROTATION_DEFORMER -> sites.rotationSourceClass();
            case PART -> sites.partSourceClass();
            case GLUE -> sites.glueSourceClass();
            case ART_PATH -> sites.artPathSourceClass();
            case ALIAS -> sites.aliasSourceClass();
        };
    }
}
