package dev.turboism.adapter.cubism.edit;

import dev.turboism.mapping.verification.selector.EditorEditParameterKeySelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.sdk.cubism.edit.EditColorBlend;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditParameterKeyCondition;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Shared orchestration engine for the admitted edit session's operation families.
 *
 * <p>Every operation runs on the host UI thread through {@link EditorEditSessionHost#dispatch},
 * opens a binding-scoped {@link EditSessionOpsAccess}, and passes the per-operation capability
 * gate — {@code authorizesFeature} over the operation's declared capability row and member set —
 * before any host member is touched. An unadmitted row or member fails closed with {@link
 * EditUnavailableException}; no operation ever falls back to unverified members.</p>
 *
 * <p>Writes run inside the session's own edit bracket: they register their undo payloads on the
 * session's edit token and finish with the verified refresh envelope (instance update, palette
 * refresh, dirty marking, canvas repaint) instead of opening nested edit modes.</p>
 */
final class EditSessionOps {

    private final RuntimeEditSession session;
    private final Set<Object> extendedInterpolationListenerSources = Collections.newSetFromMap(new IdentityHashMap<>());

    EditSessionOps(final RuntimeEditSession session) {
        this.session = Objects.requireNonNull(session, "session");
    }

    /** Re-validates session admission before any operation argument check or host dispatch. */
    void requireAdmitting() throws EditSessionException {
        session.requireAdmitting();
    }

    /** Work one operation executes on the host thread with its bound member surface. */
    @FunctionalInterface
    interface OpsWork<T> {
        T run(EditSessionOpsAccess access) throws EditSessionException;
    }

    /**
     * Dispatches one operation to the host UI thread and supplies it a fresh binding-scoped
     * member surface — opening the accessor re-validates the session binding's staleness, so a
     * stale session can never reach a member.
     */
    <T> T dispatch(final String label, final OpsWork<T> work) throws EditSessionException {
        return session.dispatchToHost(label, () -> work.run(session.opsAccess()));
    }

    /**
     * The per-operation capability gate: the operation's declared capability row and every
     * member in {@code aliases} must be admitted by the bound verification record. Anything less
     * fails closed — the operation is reported unavailable with the operation label and the
     * exact host version in the diagnostic.
     */
    void require(
            final EditSessionOpsAccess access, final String capabilityId, final Set<String> aliases, final String label)
            throws EditSessionException {
        if (!access.authorizesFeature(capabilityId, aliases)) {
            throw new EditUnavailableException(
                    "cubism.edit.op-unverified", label + " is not verified on this Cubism host (" + capabilityId + ")");
        }
    }

    /** The session edit token writes register their undo payloads on. */
    Object editToken() {
        return session.editToken();
    }

    /** Buffers a typed mutating operation intent for post-commit semantic event emission. */
    void recordMutation(final CubismOperation operation, final String subjectId, final String label) {
        final Optional<String> subject =
                (subjectId == null || subjectId.isBlank()) ? Optional.empty() : Optional.of(subjectId);
        final Optional<String> presentation =
                (label == null || label.isBlank()) ? Optional.empty() : Optional.of(label);
        session.recordOperation(operation, subject, presentation);
    }

    /** Buffers a typed mutating operation intent with an optional subject identifier. */
    void recordMutation(final CubismOperation operation, final Optional<String> subjectId, final String label) {
        final Optional<String> subject = subjectId == null ? Optional.empty() : subjectId.filter(s -> !s.isBlank());
        final Optional<String> presentation =
                (label == null || label.isBlank()) ? Optional.empty() : Optional.of(label);
        session.recordOperation(operation, subject, presentation);
    }

    // ------------------------------------------------------------------
    // navigation
    // ------------------------------------------------------------------

    Object app(final EditSessionOpsAccess access) {
        return access.invokeStatic("cubism.editor-model.app-controller.instance");
    }

    Object updateManager(final EditSessionOpsAccess access) {
        return access.invoke("cubism.editor-model.app-controller.update-manager", app(access));
    }

    Object completePack(final EditSessionOpsAccess access) {
        return access.invoke("cubism.editor-model.app-controller.complete-pack", app(access));
    }

    Object modelHandler(final EditSessionOpsAccess access) {
        return access.invoke("cubism.editor-model.model-source.handler", access.modelSource());
    }

    Object rootGroup(final EditSessionOpsAccess access) {
        final Object root =
                access.invoke("cubism.editor-model.model-source.root-parameter-group", access.modelSource());
        if (!access.isInstance("cubism.editor-model.parameter-group.class", root)) {
            throw unavailable("Editor root parameter group is unavailable.");
        }
        return root;
    }

    // ------------------------------------------------------------------
    // primitive conversions
    // ------------------------------------------------------------------

    String text(final Object value, final String what) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable(what + " is invalid.");
        }
        return text;
    }

    String optionalText(final Object value, final String what) {
        if (value == null) {
            return "";
        }
        if (!(value instanceof String text)) {
            throw unavailable(what + " is invalid.");
        }
        return text;
    }

    double number(final Object value, final String what) {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw unavailable(what + " is invalid.");
        }
        return number.doubleValue();
    }

    int integer(final Object value, final String what) {
        if (!(value instanceof Number number)) {
            throw unavailable(what + " is invalid.");
        }
        return number.intValue();
    }

    boolean flag(final Object value, final String what) {
        if (!(value instanceof Boolean flag)) {
            throw unavailable(what + " is invalid.");
        }
        return flag;
    }

    List<Object> list(final Object value, final String what) {
        if (!(value instanceof List<?> raw)) {
            throw unavailable(what + " is unavailable.");
        }
        final ArrayList<Object> copy = new ArrayList<>(raw.size());
        for (final Object element : raw) {
            copy.add(element);
        }
        return copy;
    }

    float[] floatArray(final Object value, final String what) {
        if (value instanceof float[] array) {
            return array;
        }
        if (value instanceof List<?> raw) {
            final float[] copy = new float[raw.size()];
            for (int i = 0; i < raw.size(); i++) {
                copy[i] = (float) number(raw.get(i), what);
            }
            return copy;
        }
        throw unavailable(what + " is unavailable.");
    }

    int[] intArray(final Object value, final String what) {
        if (value instanceof int[] array) {
            return array;
        }
        if (value instanceof List<?> raw) {
            final int[] copy = new int[raw.size()];
            for (int i = 0; i < raw.size(); i++) {
                copy[i] = integer(raw.get(i), what);
            }
            return copy;
        }
        throw unavailable(what + " is unavailable.");
    }

    // ------------------------------------------------------------------
    // identity
    // ------------------------------------------------------------------

    String idValue(final EditSessionOpsAccess access, final Object hostId) {
        return text(access.invoke("cubism.editor-model.id.value", hostId), "Editor object id");
    }

    String partIdValue(final EditSessionOpsAccess access, final Object hostId) {
        return text(access.invoke("cubism.editor-model.part-id.value", hostId), "Editor part id");
    }

    String guidValue(final EditSessionOpsAccess access, final Object hostGuid) {
        return text(access.invoke("cubism.editor-model.guid.value", hostGuid), "Editor object guid");
    }

    String formGuidValue(final EditSessionOpsAccess access, final Object hostFormGuid) {
        return text(access.invoke("cubism.editor-model.form-guid.value", hostFormGuid), "Editor form guid");
    }

    /** The string id of any controllable object source (art mesh, deformer, glue, part). */
    String objectId(final EditSessionOpsAccess access, final Object source) {
        return idValue(access, access.invoke("cubism.editor-model.parameter-controllable-source.id", source));
    }

    /** The guid string of any controllable object source. */
    String sourceGuid(final EditSessionOpsAccess access, final Object source) {
        return guidValue(access, access.invoke("cubism.editor-model.parameter-controllable-source.guid", source));
    }

    String localName(final EditSessionOpsAccess access, final Object source) {
        return optionalText(
                access.invoke("cubism.editor-model.parameter-controllable-source.local-name", source),
                "Editor object name");
    }

    // ------------------------------------------------------------------
    // object lookup
    // ------------------------------------------------------------------

    List<Object> allObjectSources(final EditSessionOpsAccess access) {
        return list(
                access.invoke("cubism.editor-model.model-source.all-objects", access.modelSource()),
                "Editor object enumeration");
    }

    List<Object> allDeformerSources(final EditSessionOpsAccess access) {
        return list(
                access.invoke("cubism.editor-model.model-source.all-deformers", access.modelSource()),
                "Editor deformer enumeration");
    }

    List<Object> allArtMeshSources(final EditSessionOpsAccess access) {
        return list(
                access.invoke("cubism.editor-model.model-source.all-art-meshes", access.modelSource()),
                "Editor art mesh enumeration");
    }

    List<Object> allGlueSources(final EditSessionOpsAccess access) {
        return list(
                access.invoke("cubism.editor-model.model-source.all-glues", access.modelSource()),
                "Editor glue enumeration");
    }

    List<Object> partSources(final EditSessionOpsAccess access) {
        return list(
                access.invoke("cubism.editor-model.model-source.parts", access.modelSource()),
                "Editor part enumeration");
    }

    List<Object> parameters(final EditSessionOpsAccess access) {
        final Object parameterSet = access.invoke("cubism.editor-model.model.parameter-set", access.model());
        return list(
                access.invoke("cubism.editor-model.parameter-set.parameters", parameterSet),
                "Editor parameter enumeration");
    }

    /** The palette type of one object source; fails closed on unknown host source types. */
    EditObjectKind kindOf(final EditSessionOpsAccess access, final Object source) {
        if (access.isInstance("cubism.editor-model.part-source.class", source)) {
            return EditObjectKind.PART;
        }
        if (access.isInstance("cubism.editor-model.art-mesh-source.class", source)) {
            return EditObjectKind.ART_MESH;
        }
        if (access.isInstance("cubism.editor-model.warp-source.class", source)) {
            return EditObjectKind.WARP_DEFORMER;
        }
        if (access.isInstance("cubism.editor-model.rotation-source.class", source)) {
            return EditObjectKind.ROTATION_DEFORMER;
        }
        if (access.isInstance("cubism.editor-model.glue-source.class", source)) {
            return EditObjectKind.GLUE;
        }
        if (access.isInstance("cubism.editor-model.art-path-source.class", source)) {
            return EditObjectKind.ART_PATH;
        }
        throw unavailable("Editor object source type is unsupported.");
    }

    /**
     * Resolves a {@link ModelObjectReference} to its object source inside the bound model,
     * verifying the palette kind matches the reference kind. Art paths and glue objects are not
     * addressable through {@link ModelObjectKind}; callers targeting them resolve by their
     * typed ids instead.
     */
    Object requireObjectSource(final EditSessionOpsAccess access, final ModelObjectReference reference) {
        final Object found = findObjectSource(access, reference.id());
        if (found == null) {
            throw new NoSuchElementException("Cubism object is absent: " + reference.id());
        }
        final EditObjectKind kind = kindOf(access, found);
        if (kind != expectedKind(reference.kind())) {
            throw new IllegalArgumentException(
                    "Cubism object " + reference.id() + " is a " + kind + ", not a " + expectedKind(reference.kind()));
        }
        return found;
    }

    /**
     * Resolves a {@code GetObject} target. Parts, art meshes, and deformers resolve through the
     * object enumeration and must match the declared {@link ModelObjectKind}; a glue object —
     * which {@link ModelObjectKind} cannot name — resolves through the glue enumeration by id
     * alone, so the declared kind is not consulted on that route.
     */
    Object requireGetObjectSource(final EditSessionOpsAccess access, final ModelObjectReference reference) {
        Object found = findObjectSource(access, reference.id());
        if (found == null) {
            found = findGlueSource(access, reference.id());
        }
        if (found == null) {
            throw new NoSuchElementException("Cubism object is absent: " + reference.id());
        }
        final EditObjectKind kind = kindOf(access, found);
        if (kind == EditObjectKind.GLUE) {
            return found;
        }
        if (kind != expectedKind(reference.kind())) {
            throw new IllegalArgumentException(
                    "Cubism object " + reference.id() + " is a " + kind + ", not a " + expectedKind(reference.kind()));
        }
        return found;
    }

    private EditObjectKind expectedKind(final ModelObjectKind kind) {
        return switch (kind) {
            case PART -> EditObjectKind.PART;
            case ART_MESH -> EditObjectKind.ART_MESH;
            case WARP_DEFORMER -> EditObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> EditObjectKind.ROTATION_DEFORMER;
            case GLUE -> EditObjectKind.GLUE;
            case ART_PATH -> EditObjectKind.ART_PATH;
            case ALIAS ->
                throw new UnsupportedOperationException("Alias objects are managed through CubismModel.aliases().");
        };
    }

    Object requireObjectSourceById(final EditSessionOpsAccess access, final ModelObjectId id) {
        final Object found = findObjectSource(access, id.value());
        if (found == null) {
            throw new NoSuchElementException("Cubism object is absent: " + id.value());
        }
        return found;
    }

    private Object findObjectSource(final EditSessionOpsAccess access, final String id) {
        for (final Object source : allObjectSources(access)) {
            if (objectId(access, source).equals(id)) {
                return source;
            }
        }
        return null;
    }

    Object requirePartSource(final EditSessionOpsAccess access, final PartId id) {
        for (final Object source : partSources(access)) {
            final String value = partIdValue(access, access.invoke("cubism.editor-model.part-source.id", source));
            if (value.equals(id.value())) {
                return source;
            }
        }
        throw new NoSuchElementException("Cubism part is absent: " + id.value());
    }

    Object requireDeformerSource(final EditSessionOpsAccess access, final DeformerId id) {
        for (final Object source : allDeformerSources(access)) {
            if (objectId(access, source).equals(id.value())) {
                return source;
            }
        }
        throw new NoSuchElementException("Cubism deformer is absent: " + id.value());
    }

    Object requireArtMeshSource(final EditSessionOpsAccess access, final ArtMeshId id) {
        for (final Object source : allArtMeshSources(access)) {
            if (objectId(access, source).equals(id.value())) {
                return source;
            }
        }
        throw new NoSuchElementException("Cubism art mesh is absent: " + id.value());
    }

    Object requireGlueSource(final EditSessionOpsAccess access, final GlueId id) {
        final Object found = findGlueSource(access, id.value());
        if (found == null) {
            throw new NoSuchElementException("Cubism glue object is absent: " + id.value());
        }
        return found;
    }

    private Object findGlueSource(final EditSessionOpsAccess access, final String id) {
        for (final Object source : allGlueSources(access)) {
            if (objectId(access, source).equals(id)) {
                return source;
            }
        }
        return null;
    }

    /** Resolves a parameter id to its {@code CParameterSource} via the model parameter set. */
    Object requireParameterSource(final EditSessionOpsAccess access, final ParameterId id) {
        for (final Object parameter : parameters(access)) {
            final Object source = access.invoke("cubism.editor-model.parameter.source", parameter);
            if (source != null
                    && idValue(access, access.invoke("cubism.editor-model.parameter-source.id", source))
                            .equals(id.value())) {
                return source;
            }
        }
        throw new NoSuchElementException("Cubism parameter is absent: " + id.value());
    }

    Object requireParameterGroup(final EditSessionOpsAccess access, final ParameterGroupId id) {
        final Object found = findGroup(access, rootGroup(access), id);
        if (found == null) {
            throw new NoSuchElementException("Cubism parameter group is absent: " + id.value());
        }
        return found;
    }

    private Object findGroup(final EditSessionOpsAccess access, final Object group, final ParameterGroupId id) {
        if (groupId(access, group).equals(id)) {
            return group;
        }
        for (final Object child : groupChildren(access, group)) {
            if (access.isInstance("cubism.editor-model.parameter-group.class", child)) {
                final Object found = findGroup(access, child, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    List<Object> groupChildren(final EditSessionOpsAccess access, final Object group) {
        return list(
                access.invoke("cubism.editor-model.parameter-group.children", group),
                "Editor parameter group children");
    }

    ParameterGroupId groupId(final EditSessionOpsAccess access, final Object group) {
        return new ParameterGroupId(idValue(access, access.invoke("cubism.editor-model.parameter-group.id", group)));
    }

    String parameterSourceId(final EditSessionOpsAccess access, final Object parameterSource) {
        return idValue(access, access.invoke("cubism.editor-model.parameter-source.id", parameterSource));
    }

    String parameterSourceGuid(final EditSessionOpsAccess access, final Object parameterSource) {
        return guidValue(access, access.invoke("cubism.editor-model.parameter-source.guid", parameterSource));
    }

    // ------------------------------------------------------------------
    // keyform binding
    // ------------------------------------------------------------------

    Object keyformGrid(final EditSessionOpsAccess access, final Object objectSource) {
        final Object grid = access.invoke("cubism.editor-model.parameter-controllable.keyform-grid", objectSource);
        if (grid == null) {
            throw unavailable("Editor keyform grid is unavailable.");
        }
        return grid;
    }

    /** The verified controllable handler of one object source (undo/reparent entry point). */
    Object controllableHandler(final EditSessionOpsAccess access, final Object source) {
        final Object handler = access.invoke("cubism.editor-model.parameter-controllable-source.handler", source);
        if (!access.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
            throw unavailable("Editor object handler is unavailable.");
        }
        return handler;
    }

    /** Finds the keyform binding of one parameter guid on a grid; {@code null} when unbound. */
    Object findBinding(final EditSessionOpsAccess access, final Object grid, final Object parameterGuid) {
        return access.invoke("cubism.editor-model.keyform-grid.find-binding", grid, parameterGuid);
    }

    Object parameterGuid(final EditSessionOpsAccess access, final Object parameterSource) {
        return access.invoke("cubism.editor-model.parameter-source.guid", parameterSource);
    }

    boolean isMorphTargetParameter(final EditSessionOpsAccess access, final Object parameterSource) {
        return Boolean.TRUE.equals(access.invoke("cubism.editor-model.parameter-source.morph-target", parameterSource));
    }

    @SuppressWarnings("unchecked")
    List<Object> liveSourceKeyforms(final EditSessionOpsAccess access, final Object source) {
        final String alias =
                switch (kindOf(access, source)) {
                    case ART_MESH -> "cubism.editor-model.art-mesh-source.keyforms";
                    case WARP_DEFORMER -> "cubism.editor-model.warp-source.keyforms";
                    case ROTATION_DEFORMER -> "cubism.editor-model.rotation-source.keyforms";
                    case GLUE -> "cubism.editor-model.glue-source.keyforms";
                    case PART -> "cubism.editor-model.part-source.keyforms";
                    case ART_PATH -> "cubism.editor-model.art-path-source.keyforms";
                };
        final Object raw = access.invoke(alias, source);
        if (!(raw instanceof List<?> list)) {
            throw unavailable("Editor object keyforms list is unavailable.");
        }
        return (List<Object>) list;
    }

    void recordExtendedInterpolationUndo(
            final EditSessionOpsAccess access, final String capabilityId, final Object source, final String label) {
        if (!access.authorizesFeature(
                capabilityId, EditorEditParameterKeySelectorContract.EXTENDED_INTERPOLATION_SYNC_ALIASES)) {
            return;
        }
        access.recordExtendedInterpolationUndo(source, session.editToken(), label);
        if (extendedInterpolationListenerSources.add(source)) {
            access.registerExtendedInterpolationUndoListener(session.editToken(), source);
        }
    }

    void rebuildExtendedInterpolation(
            final EditSessionOpsAccess access, final String capabilityId, final Object source) {
        if (!access.authorizesFeature(
                capabilityId, EditorEditParameterKeySelectorContract.EXTENDED_INTERPOLATION_SYNC_ALIASES)) {
            return;
        }
        access.rebuildExtendedInterpolation(source);
    }

    List<Float> bindingKeys(final EditSessionOpsAccess access, final Object binding) {
        final ArrayList<Float> keys = new ArrayList<>();
        for (final Object raw : list(
                access.invoke("cubism.editor-model.keyform-binding.keys", binding), "Editor keyform binding keys")) {
            keys.add((float) number(raw, "Editor keyform key"));
        }
        return keys;
    }

    // ------------------------------------------------------------------
    // label color
    // ------------------------------------------------------------------

    EditLabelColor readLabelColor(final EditSessionOpsAccess access, final Object labelColor) {
        if (labelColor == null || !access.isInstance("cubism.editor-model.label-color.class", labelColor)) {
            return new EditLabelColor(EditLabelColorType.UNDEFINED, java.util.Optional.empty());
        }
        final Object type = access.invoke("cubism.editor-model.label-color.label-type", labelColor);
        for (final EditLabelColorType candidate : EditLabelColorType.values()) {
            if (candidate == EditLabelColorType.CUSTOM) {
                continue;
            }
            if (type == access.readStaticField(labelTypeAlias(candidate))) {
                return new EditLabelColor(candidate, java.util.Optional.empty());
            }
        }
        if (type == access.readStaticField("cubism.editor-model.label-color-type.custom")) {
            final Object custom = access.invoke("cubism.editor-model.label-color.customized-color", labelColor);
            final Object color = access.invoke("cubism.editor-model.label-color.color", custom);
            return EditLabelColor.custom(hexColor(access, color));
        }
        throw unavailable("Editor label-color type is unsupported.");
    }

    void writeLabelColor(final EditSessionOpsAccess access, final Object labelColor, final EditLabelColor requested) {
        if (requested.type() == EditLabelColorType.CUSTOM) {
            final float[] rgba = parseHexColor(requested.customColor().orElseThrow());
            final Object hostColor =
                    access.construct("cubism.editor-model.color.create", rgba[0], rgba[1], rgba[2], rgba[3]);
            access.invoke(
                    "cubism.editor-model.label-color.set-color",
                    labelColor,
                    access.readStaticField("cubism.editor-model.label-color-type.custom"),
                    hostColor);
            return;
        }
        access.invoke(
                "cubism.editor-model.label-color.set-label-type",
                labelColor,
                access.readStaticField(labelTypeAlias(requested.type())));
    }

    private String labelTypeAlias(final EditLabelColorType type) {
        return switch (type) {
            case UNDEFINED -> "cubism.editor-model.label-color-type.undefined";
            case RED -> "cubism.editor-model.label-color-type.red";
            case ORANGE -> "cubism.editor-model.label-color-type.orange";
            case YELLOW -> "cubism.editor-model.label-color-type.yellow";
            case GREEN -> "cubism.editor-model.label-color-type.green";
            case BLUE -> "cubism.editor-model.label-color-type.blue";
            case PURPLE -> "cubism.editor-model.label-color-type.purple";
            case GRAY -> "cubism.editor-model.label-color-type.gray";
            case CUSTOM -> "cubism.editor-model.label-color-type.custom";
        };
    }

    private String hexColor(final EditSessionOpsAccess access, final Object color) {
        final int red = colorComponent(access, color, "cubism.editor-model.color.red");
        final int green = colorComponent(access, color, "cubism.editor-model.color.green");
        final int blue = colorComponent(access, color, "cubism.editor-model.color.blue");
        final int alpha = colorComponent(access, color, "cubism.editor-model.color.alpha");
        return alpha == 255
                ? String.format("#%02X%02X%02X", red, green, blue)
                : String.format("#%02X%02X%02X%02X", red, green, blue, alpha);
    }

    private int colorComponent(final EditSessionOpsAccess access, final Object color, final String alias) {
        final double value = number(access.invoke(alias, color), "Editor color component");
        return Math.max(0, Math.min(255, (int) Math.round(value * 255.0)));
    }

    private float[] parseHexColor(final String hex) {
        final String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!digits.matches("[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")) {
            throw new IllegalArgumentException("customColor must be #RRGGBB or #RRGGBBAA");
        }
        return new float[] {
            Integer.parseInt(digits.substring(0, 2), 16) / 255.0f,
            Integer.parseInt(digits.substring(2, 4), 16) / 255.0f,
            Integer.parseInt(digits.substring(4, 6), 16) / 255.0f,
            digits.length() == 8 ? Integer.parseInt(digits.substring(6, 8), 16) / 255.0f : 1.0f
        };
    }

    // ------------------------------------------------------------------
    // write envelope — inside the session's own edit bracket
    // ------------------------------------------------------------------

    /**
     * Captures the controllable object's pre-mutation state onto the session edit token, the way
     * the official per-operation undo capture works inside an open session edit.
     */
    void captureUndoForAllEdit(final EditSessionOpsAccess access, final Object objectSource, final String label) {
        final Object handler = access.invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
        final Object undo = access.invoke(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit", handler, label);
        final Object accepted = access.invoke("cubism.editor-model.undo.add", session.editToken(), undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + label + " Undo entry.");
        }
    }

    /**
     * Registers an undo payload produced by a create/delete mutation on the session edit token.
     */
    void addUndo(final EditSessionOpsAccess access, final Object undo, final String label) {
        final Object accepted = access.invoke("cubism.editor-model.undo.add", session.editToken(), undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + label + " Undo entry.");
        }
    }

    /**
     * The verified post-write refresh: the synchronous model-instance update plus dirty
     * marking only. Palette and canvas refreshes deliberately do NOT run mid-session — the
     * host posts them as deferred UI-thread callbacks whose listeners can open a native edit
     * that displaces the session's current undo group (native {@code beginEdit} replaces the
     * current group instead of nesting). The full refresh runs once after the session bracket
     * closes through {@link EditorEditSessionHost#refreshAfterSession} — matching the official
     * route, which refreshes at session end rather than per operation.
     */
    void finishWrite(final EditSessionOpsAccess access) {
        access.invoke("cubism.editor-model.model-source.update-instances", access.modelSource());
        access.invoke("cubism.editor-model.modeling-document.mark-dirty", access.document());
    }

    // ------------------------------------------------------------------
    // selection guid <-> object id translation
    // ------------------------------------------------------------------

    /**
     * Reads the host selection guid list and translates each guid to its object id inside the
     * bound model. Guids that no longer resolve are skipped — the host can retain guids of
     * deleted objects in its selection list.
     */
    List<ModelObjectId> selectedObjectIds(final EditSessionOpsAccess access) {
        final Object raw =
                access.invoke("cubism.editor-model.update-manager.selection-guid-list", updateManager(access));
        final ArrayList<ModelObjectId> ids = new ArrayList<>();
        for (final Object guid : list(raw, "Editor selection guid list")) {
            final String value = guidValue(access, guid);
            for (final Object source : allObjectSources(access)) {
                if (sourceGuid(access, source).equals(value)) {
                    ids.add(new ModelObjectId(objectId(access, source)));
                    break;
                }
            }
        }
        return List.copyOf(ids);
    }

    /**
     * Resolves object ids to their host guids and writes the selection through {@code
     * setSelection}.
     *
     * <p>OPEN (host verification pending): the meaning of {@code setSelection}'s two boolean flags is
     * not host-validated. The call uses {@code (false, true)}, the flag pair the existing
     * delete-orchestration path passes; direct host validation is deferred to a verified host record.
     */
    void writeSelection(final EditSessionOpsAccess access, final List<Object> targetSources) {
        final ArrayList<Object> guids = new ArrayList<>(targetSources.size());
        for (final Object source : targetSources) {
            guids.add(access.invoke("cubism.editor-model.parameter-controllable-source.guid", source));
        }
        access.invoke(
                "cubism.editor-model.update-manager.set-selection",
                updateManager(access),
                access.document(),
                List.copyOf(guids),
                Boolean.FALSE,
                Boolean.TRUE);
    }

    // ------------------------------------------------------------------
    // part reparenting & keyform condition dispatch
    // ------------------------------------------------------------------

    private static final float KEY_MATCH_TOLERANCE = 1.0e-4f;

    @FunctionalInterface
    interface ConditionedAction<T> {
        T run() throws EditSessionException;
    }

    /**
     * Reparents {@code source} under {@code targetPart} via the verified
     * {@code part-handler.add-part-child} path and registers the returned undo payload on the
     * active session edit token. Rejects cycles when moving a part under itself or a descendant.
     */
    void reparentUnderPart(
            final EditSessionOpsAccess access,
            final Object source,
            final PartId targetPartId,
            final Integer requestedIndex,
            final String undoLabel) {
        final Object targetPart = requirePartSource(access, targetPartId);
        reparentUnderPartSource(access, source, targetPart, requestedIndex, undoLabel);
    }

    void reparentUnderPartSource(
            final EditSessionOpsAccess access,
            final Object source,
            final Object targetPart,
            final Integer requestedIndex,
            final String undoLabel) {
        if (access.isInstance("cubism.editor-model.part-source.class", source)) {
            Object cursor = targetPart;
            while (cursor != null) {
                if (cursor == source) {
                    throw new IllegalArgumentException("Cannot move a part under itself or one of its descendants.");
                }
                cursor = access.invoke("cubism.editor-model.part-source.parent", cursor);
            }
        }
        final Object partHandler = access.invoke("cubism.editor-model.part-source.handler", targetPart);
        if (!access.isInstance("cubism.editor-model.part-handler.class", partHandler)) {
            throw unavailable("Editor part handler is unavailable.");
        }
        final int childCount = list(
                        access.invoke("cubism.editor-model.part-source.children", targetPart), "Editor part children")
                .size();
        final int index =
                requestedIndex == null ? childCount : Math.max(0, Math.min(requestedIndex.intValue(), childCount));
        final Object undo = access.invoke(
                "cubism.editor-model.part-handler.add-part-child", partHandler, source, Integer.valueOf(index));
        addUndo(access, undo, undoLabel);
    }

    /**
     * Executes {@code action} at the keyform state described by {@code conditions}. When
     * {@code conditions} is empty, runs {@code action} directly without requiring
     * {@code KEYFORM_CONDITION_ALIASES}. Otherwise gates on {@code KEYFORM_CONDITION_ALIASES},
     * optionally validates {@code exactMatch} keys against {@code source}'s keyform grid,
     * snapshots and updates the conditioned parameters via {@code parameter-operation.set-value}
     * + {@code model-source.update-instances}, and restores every modified parameter value in a
     * {@code finally} block without marking the document dirty.
     */
    <T> T withKeyformConditions(
            final EditSessionOpsAccess access,
            final String capabilityId,
            final Object source,
            final List<EditParameterKeyCondition> conditions,
            final boolean exactMatch,
            final String label,
            final ConditionedAction<T> action)
            throws EditSessionException {
        if (conditions == null || conditions.isEmpty()) {
            return action.run();
        }
        require(
                access,
                capabilityId,
                EditorEditPartObjectSelectorContract.KEYFORM_CONDITION_ALIASES,
                label + "(parameters)");

        record ParameterSnapshot(Object paramSource, float priorValue, float targetValue) {}

        final List<ParameterSnapshot> snapshots = new ArrayList<>();
        final Object grid = exactMatch ? keyformGrid(access, source) : null;
        for (final EditParameterKeyCondition condition : conditions) {
            if (condition.parameter().isEmpty()) {
                continue;
            }
            final ParameterId paramId = condition.parameter().get();
            final Object parameter = requireLiveParameter(access, paramId);
            final Object paramSource = access.invoke("cubism.editor-model.parameter.source", parameter);
            if (condition.value().isEmpty()) {
                continue;
            }
            final float targetValue = condition.value().get().floatValue();
            if (exactMatch) {
                final Object paramGuid = access.invoke("cubism.editor-model.parameter-source.guid", paramSource);
                final Object binding = access.invoke("cubism.editor-model.keyform-grid.find-binding", grid, paramGuid);
                if (binding == null) {
                    throw new IllegalArgumentException(
                            "Object is not bound to parameter " + paramId.value() + " for exactMatch keyform edit.");
                }
                final List<Float> keys = bindingKeys(access, binding);
                boolean matched = false;
                for (final Float key : keys) {
                    if (Math.abs(key.floatValue() - targetValue) <= KEY_MATCH_TOLERANCE) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    throw new IllegalArgumentException(
                            "Parameter " + paramId.value() + " has no exact key at " + targetValue + ".");
                }
            }
            final float priorValue = (float)
                    number(access.invoke("cubism.editor-model.parameter.value", parameter), "Editor parameter value");
            snapshots.add(new ParameterSnapshot(paramSource, priorValue, targetValue));
        }

        if (snapshots.isEmpty()) {
            return action.run();
        }
        final Object paramOp = parameterOperation(access);
        final List<ParameterSnapshot> applied = new ArrayList<>(snapshots.size());
        Throwable primaryFailure = null;
        try {
            for (final ParameterSnapshot snapshot : snapshots) {
                access.invoke(
                        "cubism.editor-model.parameter-operation.set-value",
                        paramOp,
                        snapshot.paramSource(),
                        Float.valueOf(snapshot.targetValue()));
                applied.add(snapshot);
            }
            access.invoke("cubism.editor-model.model-source.update-instances", access.modelSource());
            return action.run();
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            RuntimeException restoreFailure = null;
            for (int i = applied.size() - 1; i >= 0; i--) {
                final ParameterSnapshot snapshot = applied.get(i);
                try {
                    access.invoke(
                            "cubism.editor-model.parameter-operation.set-value",
                            paramOp,
                            snapshot.paramSource(),
                            Float.valueOf(snapshot.priorValue()));
                } catch (RuntimeException failure) {
                    if (restoreFailure == null) {
                        restoreFailure = failure;
                    } else {
                        restoreFailure.addSuppressed(failure);
                    }
                }
            }
            if (!applied.isEmpty()) {
                try {
                    access.invoke("cubism.editor-model.model-source.update-instances", access.modelSource());
                } catch (RuntimeException failure) {
                    if (restoreFailure == null) {
                        restoreFailure = failure;
                    } else {
                        restoreFailure.addSuppressed(failure);
                    }
                }
            }
            if (restoreFailure != null) {
                if (primaryFailure != null) {
                    primaryFailure.addSuppressed(restoreFailure);
                } else {
                    throw restoreFailure;
                }
            }
        }
    }

    private Object requireLiveParameter(final EditSessionOpsAccess access, final ParameterId id) {
        for (final Object parameter : parameters(access)) {
            final Object source = access.invoke("cubism.editor-model.parameter.source", parameter);
            if (source != null
                    && idValue(access, access.invoke("cubism.editor-model.parameter-source.id", source))
                            .equals(id.value())) {
                return parameter;
            }
        }
        throw new NoSuchElementException("Cubism parameter not found: " + id.value());
    }

    private Object parameterOperation(final EditSessionOpsAccess access) {
        final Object app = access.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object mainFrame = access.invoke("cubism.editor-model.app-controller.main-frame", app);
        final Object palette = access.invoke("cubism.editor-model.main-frame.parameter-palette", mainFrame);
        final Object view = access.invoke("cubism.editor-model.parameter-palette.view", palette);
        return access.invoke("cubism.editor-model.parameter-palette-view.operation", view);
    }

    // ------------------------------------------------------------------

    IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    static String hostColorCompositionName(final EditColorBlend blend, final boolean hasModern53) {
        return switch (blend) {
            case NORMAL -> "NORMAL";
            case ADD -> hasModern53 ? "ADD_R2_TSL" : "ADD";
            case ADD_GLOW -> "ADD_R2";
            case DARKEN -> "DARKEN";
            case MULTIPLY -> hasModern53 ? "MULTIPLY_R2" : "MULTIPLY";
            case COLOR_BURN -> "COLORBURN_TSL";
            case LINEAR_BURN -> "LINEARBURN_TSL";
            case LIGHTEN -> "LIGHTEN";
            case SCREEN -> "SCREEN";
            case COLOR_DODGE -> "COLORDODGE_TSL";
            case OVERLAY -> "OVERLAY";
            case SOFT_LIGHT -> "SOFTLIGHT";
            case HARD_LIGHT -> "HARDLIGHT";
            case LINEAR_LIGHT -> "LINEARLIGHT_TSL";
            case HUE -> "HSL_HUE";
            case COLOR -> "HSL_COLOR";
            case ADD_5_2 -> "ADD";
            case MULTIPLY_5_2 -> "MULTIPLY";
        };
    }

    static EditColorBlend mapHostColorCompositionName(final String name, final boolean hasModern53) {
        return switch (name) {
            case "NORMAL" -> EditColorBlend.NORMAL;
            case "ADD_R2_TSL" -> EditColorBlend.ADD;
            case "ADD_R2" -> EditColorBlend.ADD_GLOW;
            case "DARKEN" -> EditColorBlend.DARKEN;
            case "MULTIPLY_R2" -> EditColorBlend.MULTIPLY;
            case "COLORBURN_TSL" -> EditColorBlend.COLOR_BURN;
            case "LINEARBURN_TSL" -> EditColorBlend.LINEAR_BURN;
            case "LIGHTEN" -> EditColorBlend.LIGHTEN;
            case "SCREEN" -> EditColorBlend.SCREEN;
            case "COLORDODGE_TSL" -> EditColorBlend.COLOR_DODGE;
            case "OVERLAY" -> EditColorBlend.OVERLAY;
            case "SOFTLIGHT" -> EditColorBlend.SOFT_LIGHT;
            case "HARDLIGHT" -> EditColorBlend.HARD_LIGHT;
            case "LINEARLIGHT_TSL" -> EditColorBlend.LINEAR_LIGHT;
            case "HSL_HUE" -> EditColorBlend.HUE;
            case "HSL_COLOR" -> EditColorBlend.COLOR;
            case "ADD" -> hasModern53 ? EditColorBlend.ADD_5_2 : EditColorBlend.ADD;
            case "MULTIPLY" -> hasModern53 ? EditColorBlend.MULTIPLY_5_2 : EditColorBlend.MULTIPLY;
            default -> null;
        };
    }
}
