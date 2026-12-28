package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.model.ModelSelectionWritePort;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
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
public final class EditorSelectionWriteAccess implements ModelSelectionWritePort {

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
    private static final String UPDATE_MANAGER_SET_SELECTION = "cubism.editor-model.update-manager.set-selection";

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
            UPDATE_MANAGER_SET_SELECTION);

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
        final VerifiedMemberResolver resolver = activeResolver().orElse(null);
        if (resolver == null
                || !resolver.authorizesFeature(
                        ADAPTER_SLICE_ID, OBJECT_SELECTION_CAPABILITY, OBJECT_SELECTION_ALIASES)) {
            return ModelSelectionResult.unavailable(
                    "Object selection is not authorized on the active Cubism Editor host.");
        }
        final String classAlias = classAliasFor(target.kind());
        if (classAlias == null) {
            return ModelSelectionResult.unavailable("Selection is not supported for object kind " + target.kind());
        }
        try {
            return EditorHostThread.dispatch(
                    "modelSelection.selectObject", () -> selectObjectOnHostThread(resolver, target, classAlias));
        } catch (RuntimeException error) {
            return ModelSelectionResult.unavailable(
                    error.getMessage() == null ? "Failed to select model object." : error.getMessage());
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

    private ModelSelectionResult selectObjectOnHostThread(
            final VerifiedMemberResolver resolver, final ModelObjectReference target, final String classAlias) {
        EditorHostThread.requireHostThread("modelSelection.selectObject");
        final Object app = resolver.invokeStatic(APP_CONTROLLER_INSTANCE);
        if (app == null) {
            return ModelSelectionResult.unavailable("Cubism Editor application controller is unavailable.");
        }
        final Object document = resolver.invoke(APP_CONTROLLER_CURRENT_DOCUMENT, app);
        if (!resolver.isInstance(MODELING_DOCUMENT_CLASS, document)) {
            return ModelSelectionResult.unavailable("No active modeling document.");
        }
        final Object modelSource = resolver.invoke(MODELING_DOCUMENT_MODEL_SOURCE, document);
        if (modelSource == null) {
            return ModelSelectionResult.unavailable("Active model source is unavailable.");
        }
        final Object updateManager = resolver.invoke(APP_CONTROLLER_UPDATE_MANAGER, app);
        if (updateManager == null) {
            return ModelSelectionResult.unavailable("Editor update manager is unavailable.");
        }
        final Object allObjects = resolver.invoke(MODEL_SOURCE_ALL_OBJECTS, modelSource);
        if (!(allObjects instanceof Iterable<?> iterable)) {
            return ModelSelectionResult.unavailable("Editor model object collection is unavailable.");
        }
        Object matched = null;
        for (final Object source : iterable) {
            if (source == null || !resolver.isInstance(classAlias, source)) {
                continue;
            }
            if (target.id().equals(controllableId(resolver, source))) {
                matched = source;
                break;
            }
        }
        if (matched == null) {
            return ModelSelectionResult.notFound("Model object not found: " + target.kind() + ":" + target.id());
        }
        final Object guid = resolver.invoke(CONTROLLABLE_SOURCE_GUID, matched);
        if (guid == null) {
            return ModelSelectionResult.unavailable("Model object GUID is unavailable for: " + target.id());
        }
        resolver.invoke(
                UPDATE_MANAGER_SET_SELECTION, updateManager, document, List.of(guid), Boolean.FALSE, Boolean.TRUE);
        return ModelSelectionResult.selected();
    }

    private ModelSelectionResult selectParameterOnHostThread(
            final VerifiedMemberResolver resolver, final ParameterId parameterId) {
        EditorHostThread.requireHostThread("modelSelection.selectParameter");
        final Object app = resolver.invokeStatic(APP_CONTROLLER_INSTANCE);
        if (app == null) {
            return ModelSelectionResult.unavailable("Cubism Editor application controller is unavailable.");
        }
        final Object document = resolver.invoke(APP_CONTROLLER_CURRENT_DOCUMENT, app);
        if (!resolver.isInstance(MODELING_DOCUMENT_CLASS, document)) {
            return ModelSelectionResult.unavailable("No active modeling document.");
        }
        final Object modelSource = resolver.invoke(MODELING_DOCUMENT_MODEL_SOURCE, document);
        if (modelSource == null) {
            return ModelSelectionResult.unavailable("Active model source is unavailable.");
        }
        if (!parameterExists(resolver, modelSource, parameterId.value())) {
            return ModelSelectionResult.notFound("Parameter not found: " + parameterId.value());
        }
        final Object frame = resolver.invoke(APP_CONTROLLER_MAIN_FRAME, app);
        final Object palette = frame == null ? null : resolver.invoke(MAIN_FRAME_PARAMETER_PALETTE, frame);
        final Object view = palette == null ? null : resolver.invoke(PARAMETER_PALETTE_VIEW, palette);
        final Object operation = view == null ? null : resolver.invoke(PARAMETER_PALETTE_VIEW_OPERATION, view);
        if (operation == null) {
            return ModelSelectionResult.unavailable("Parameter Palette operation is unavailable.");
        }
        final List<Object> rows = collectParameterRows(resolver, operation);
        final Object matchedRow = findRowForParameter(resolver, rows, parameterId.value());
        if (matchedRow == null) {
            return ModelSelectionResult.unavailable(
                    "Parameter row is not visible in Parameter Palette: " + parameterId.value());
        }
        resolver.invoke(PARAMETER_OPERATION_CLEAR_SELECTION, operation);
        resolver.invoke(PARAMETER_OPERATION_SELECT_ROW, operation, matchedRow, Boolean.TRUE, Boolean.TRUE);
        scrollRowIntoView(resolver, matchedRow);
        return ModelSelectionResult.selected();
    }

    private boolean parameterExists(
            final VerifiedMemberResolver resolver, final Object modelSource, final String parameterId) {
        final Object allParameters = resolver.invoke(MODEL_SOURCE_ALL_PARAMETERS, modelSource);
        if (!(allParameters instanceof Iterable<?> iterable)) {
            return false;
        }
        for (final Object source : iterable) {
            if (source != null && parameterId.equals(parameterIdOf(resolver, source))) {
                return true;
            }
        }
        return false;
    }

    private List<Object> collectParameterRows(final VerifiedMemberResolver resolver, final Object operation) {
        final List<Object> rows = new ArrayList<>();
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object topLevel = resolver.invoke(PARAMETER_OPERATION_ROWS, operation);
        if (topLevel instanceof Iterable<?> iterable) {
            for (final Object row : iterable) {
                if (row != null && visited.add(row)) {
                    rows.add(row);
                }
            }
        }
        if (resolver.hasAlias(PARAMETER_OPERATION_ROW_LAYOUT)
                && resolver.hasAlias(PARAMETER_ROW_CONTAINER_CHILDREN)
                && resolver.hasAlias(PARAMETER_GROUP_ROW_LAYOUT)) {
            final Object layout = resolver.invoke(PARAMETER_OPERATION_ROW_LAYOUT, operation);
            if (layout != null) {
                collectLayoutRows(resolver, layout, rows, visited);
            }
        }
        return rows;
    }

    private void collectLayoutRows(
            final VerifiedMemberResolver resolver,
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
            final Object children = resolver.invoke(PARAMETER_ROW_CONTAINER_CHILDREN, layout);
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
                    final Object nested = resolver.invoke(PARAMETER_GROUP_ROW_LAYOUT, child);
                    if (nested != null) {
                        layouts.add(nested);
                    }
                }
            }
        }
    }

    private Object findRowForParameter(
            final VerifiedMemberResolver resolver, final List<Object> rows, final String parameterId) {
        for (final Object row : rows) {
            try {
                final Object params = resolver.invoke(PARAMETER_ROW_PARAMETERS, row);
                if (!(params instanceof Iterable<?> iterable)) {
                    continue;
                }
                for (final Object paramSource : iterable) {
                    if (paramSource != null && parameterId.equals(parameterIdOf(resolver, paramSource))) {
                        return row;
                    }
                }
            } catch (RuntimeException ignored) {
                // Non-parameter rows (e.g., folder headers) do not implement the parameter-row contract.
            }
        }
        return null;
    }

    private void scrollRowIntoView(final VerifiedMemberResolver resolver, final Object row) {
        final Object mainWidget = resolver.invoke(PARAMETER_ROW_MAIN_WIDGET, row);
        if (mainWidget == null) {
            return;
        }
        final Object jComponent = resolver.invoke(WIDGET_JCOMPONENT, mainWidget);
        if (jComponent instanceof JComponent component) {
            component.scrollRectToVisible(
                    new Rectangle(0, 0, Math.max(1, component.getWidth()), Math.max(1, component.getHeight())));
        }
    }

    private String controllableId(final VerifiedMemberResolver resolver, final Object source) {
        final Object id = resolver.invoke(CONTROLLABLE_SOURCE_ID, source);
        return idText(resolver, id);
    }

    private String parameterIdOf(final VerifiedMemberResolver resolver, final Object source) {
        final Object id = resolver.invoke(PARAMETER_SOURCE_ID, source);
        return idText(resolver, id);
    }

    private String idText(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) {
            return null;
        }
        final Object value = resolver.invoke(ID_VALUE, idObject);
        return value instanceof String text ? text : null;
    }

    private static String classAliasFor(final ModelObjectKind kind) {
        return switch (kind) {
            case ART_MESH -> ART_MESH_SOURCE_CLASS;
            case WARP_DEFORMER -> WARP_SOURCE_CLASS;
            case ROTATION_DEFORMER -> ROTATION_SOURCE_CLASS;
            case PART -> PART_SOURCE_CLASS;
            case GLUE, ART_PATH, ALIAS -> null;
        };
    }
}
