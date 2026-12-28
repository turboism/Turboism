package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAliasSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.AliasKeyform;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;

/**
 * Exact, generation-bound Cubism 5.3+ Model Alias ({@code CAliasSource}/{@code CAliasForm}/
 * {@code CAlias}/{@code CAliasSourceSet}/{@code CAliasHandler}) read/write adapter.
 */
public final class EditorAliasAccess extends EditorAliasProjectionSupport implements AutoCloseable {

    static final String OPERATION_ID = "cubism.alias.write";

    private EditorAliasAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = null;
        this.bindingReads = null;
        this.authoringWriter = null;
    }

    /**
     * Binds the session lifecycle event publisher for direct model-object structural writes.
     *
     * @param events model-object lifecycle event publisher
     */
    public void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = events;
    }

    /**
     * Creates a new editor alias access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param bindingReads binding reads
     * @param authoringWriter authoring writer
     */
    public EditorAliasAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorObjectBindingReadAccess bindingReads,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, bindingReads, authoringWriter, null);
    }

    /**
     * Creates a new editor alias access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param bindingReads binding reads
     * @param authoringWriter authoring writer
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorAliasAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorObjectBindingReadAccess bindingReads,
            final EditorAuthoringWriter authoringWriter,
            final EditorObjectCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.bindingReads = Objects.requireNonNull(bindingReads, "bindingReads");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        if (sharedCallSites != null) {
            this.callSites = sharedCallSites;
            this.ownsCallSites = false;
        }
    }

    /**
     * Performs read snapshot on the active editor adapter.
     *
     * @param resolver resolver
     * @param id id
     * @param aliasSource alias source
     * @return read snapshot result
     */
    public static AliasAuthoringSnapshot readSnapshot(
            final VerifiedMemberResolver resolver, final AliasId id, final Object aliasSource) {
        try (EditorAliasAccess access = new EditorAliasAccess(resolver)) {
            return access.readSnapshot(id, aliasSource);
        }
    }

    /**
     * Performs aliases on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return aliases result
     */
    public Aliases aliases(final String identity, final Object source, final Object model) {
        requireReadAuthorized();
        modelGuard.requireCurrent(identity, model);
        return new EditorAliases(identity, source, model);
    }

    /**
     * Performs read authorized on the active editor adapter.
     *
     * @return read authorized result
     */
    public boolean readAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorAliasSelectorContract.ADAPTER_SLICE_ID,
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorAliasSelectorContract.READ_ALIASES);
    }

    @Override
    public boolean writeAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorAliasSelectorContract.ADAPTER_SLICE_ID,
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorAliasSelectorContract.REQUIRED_ALIASES);
    }

    @Override
    void requireReadAuthorized() {
        if (!readAuthorized()) {
            throw new UnsupportedOperationException(
                    "Cubism Model Alias access requires Cubism 5.3.00 or later with verified host evidence.");
        }
    }

    @Override
    void requireWriteAuthorized() {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorAliasSelectorContract.ADAPTER_SLICE_ID,
                EditorAliasSelectorContract.CAPABILITY_ID,
                EditorAliasSelectorContract.REQUIRED_ALIASES,
                "Cubism Model Alias writing requires Cubism 5.3.00 or later with verified host evidence.");
    }

    @Override
    EditorObjectReadCore.ReadSnapshotState activeReadSnapshot(
            final String identity, final Object source, final Object model) {
        return bindingReads == null ? null : bindingReads.activeReadSnapshot(identity, source, model);
    }

    @Override
    List<AliasBinding> bindings(final String identity, final Object source, final Object model) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return scope.aliasBindings(() -> bindings(source, model));
        }
        return bindings(source, model);
    }

    AliasBinding bindingById(final String identity, final Object source, final Object model, final AliasId id) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            final AliasBinding found =
                    scope.aliasBindingById(() -> bindings(source, model)).get(id);
            if (found == null) {
                throw new NoSuchElementException("Cubism Alias is absent: " + id.value());
            }
            return found;
        }
        return bindings(source, model).stream()
                .filter(b -> b.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism Alias is absent: " + id.value()));
    }

    @Override
    public List<AliasBinding> bindings(final Object source, final Object model) {
        final List<?> rawSources =
                list(handles().invoke("cubism.editor-model.model-source.all-aliases", source), "Alias sources");
        final ArrayList<AliasBinding> result = new ArrayList<>(rawSources.size());
        for (int index = 0; index < rawSources.size(); index++) {
            final Object aliasSource = rawSources.get(index);
            if (!handles().isInstance("cubism.editor-model.alias-source.class", aliasSource)) {
                throw new IllegalStateException("Editor Alias source collection contains an invalid value.");
            }
            final Object hostId = handles().invoke("cubism.editor-model.parameter-controllable-source.id", aliasSource);
            final AliasId id = new AliasId(text(handles().invoke("cubism.editor-model.id.value", hostId), "Alias ID"));
            final Object instance = handles().invoke("cubism.editor-model.model.get-object", model, hostId);
            result.add(new AliasBinding(id, index, aliasSource, instance));
        }
        return List.copyOf(result);
    }

    @Override
    public AliasAuthoringSnapshot readSnapshot(final AliasId id, final Object aliasSource) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("stored authoring reads require the Editor thread");
        }
        requireReadAuthorized();
        final String sourceGuid = guid(invoke("cubism.editor-model.art-mesh-source.guid", aliasSource));
        final Optional<String> refGuid =
                optionalGuid(handles().invoke("cubism.editor-model.alias-source.reference-object-guid", aliasSource));
        final boolean useOffscreen =
                Boolean.TRUE.equals(handles().invoke("cubism.editor-model.alias-source.use-offscreen", aliasSource));

        final Object grid = invoke("cubism.editor-model.parameter-controllable.keyform-grid", aliasSource);
        final var axes = new ArrayList<Axis>();
        final var axisByBinding = new IdentityHashMap<Object, Axis>();
        for (final Object binding : list(invoke("cubism.editor-model.keyform-grid.bindings", grid), "bindings")) {
            final Object parameter = invoke("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final var keys = new ArrayList<Float>();
            for (final Object key : list(invoke("cubism.editor-model.keyform-binding.keys", binding), "keys")) {
                keys.add(number(key));
            }
            final Axis axis = new Axis(
                    guid(invoke("cubism.editor-model.keyform-binding.parameter-guid", binding)),
                    new ParameterId(text(
                            invoke(
                                    "cubism.editor-model.id.value",
                                    invoke("cubism.editor-model.keyform-binding.parameter-id", binding)),
                            "parameter ID")),
                    number(invoke("cubism.editor-model.parameter-source.minimum", parameter)),
                    number(invoke("cubism.editor-model.parameter-source.default", parameter)),
                    number(invoke("cubism.editor-model.parameter-source.maximum", parameter)),
                    keys);
            axes.add(axis);
            if (axisByBinding.put(binding, axis) != null) {
                throw new IllegalStateException("duplicate native grid binding");
            }
        }

        final var forms = new ArrayList<Form>();
        final var cells = new ArrayList<Cell>();
        for (final Object form : list(invoke("cubism.editor-model.alias-source.keyforms", aliasSource), "keyforms")) {
            final Object nativeGuid = invoke("cubism.editor-history.semantic.form.guid", form);
            final String formGuid = formGuid(nativeGuid);
            final float opacity = number(invoke("cubism.editor-model.alias-form.opacity", form));
            final Object orderObj = handles().invoke("cubism.editor-model.alias-form.draw-order", form);
            final Optional<Integer> drawOrder =
                    orderObj instanceof Integer value ? Optional.of(value) : Optional.empty();
            final Optional<Color> multiplyColor =
                    optionalColor(handles().invoke("cubism.editor-model.alias-form.multiply-color", form));
            final Optional<Color> screenColor =
                    optionalColor(handles().invoke("cubism.editor-model.alias-form.screen-color", form));
            forms.add(new Form(formGuid, opacity, drawOrder, multiplyColor, screenColor));

            for (final Object row : list(
                    invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid),
                    "grid rows")) {
                final Object accessKey = invoke("cubism.editor-history.semantic.keyform-on-grid.access-key", row);
                final var coordinates = new ArrayList<Coordinate>();
                for (final Object coordinate : list(
                        invoke("cubism.editor-history.semantic.keyform-access-key.coordinates", accessKey),
                        "coordinates")) {
                    final Object binding =
                            invoke("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
                    final Axis axis = axisByBinding.get(binding);
                    if (axis == null) {
                        throw new IllegalStateException("cell refers to a foreign grid binding");
                    }
                    coordinates.add(new Coordinate(
                            axis.parameterGuid(),
                            number(invoke("cubism.editor-history.semantic.key-on-parameter.value", coordinate))));
                }
                cells.add(new Cell(formGuid, coordinates));
            }
        }

        final var morphKeys = new ArrayList<MorphKey>();
        final Object set = invoke("cubism.editor-model.parameter-controllable.morph-target-set", aliasSource);
        for (final Object target :
                list(invoke("cubism.editor-model.morph-target-set.morph-targets", set), "morph targets")) {
            final Object key = handles().invoke("cubism.editor-model.morph-target.key-value", target);
            morphKeys.add(new MorphKey(
                    guid(invoke("cubism.editor-model.morph-target.parameter-guid", target)),
                    formGuid(invoke("cubism.editor-model.morph-target.keyform-guid", target)),
                    key == null ? Optional.empty() : Optional.of(number(key))));
        }

        return new AliasAuthoringSnapshot(id, sourceGuid, refGuid, useOffscreen, axes, cells, forms, morphKeys);
    }

    void refreshPaletteAndCanvas(final Object app) {
        final Object completePack = handles().invoke("cubism.editor-model.app-controller.complete-pack", app);
        handles().invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        handles().invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    @Override
    void verifyModel(final Object modelSource) {
        handles()
                .invokeStatic(
                        "cubism.editor-model.model-source.verify",
                        modelSource,
                        Boolean.TRUE,
                        null,
                        Integer.valueOf(2),
                        null);
    }

    Object resolveParentPartSource(final Object modelSource, final Optional<PartId> parentPartId) {
        if (parentPartId.isEmpty()) {
            return null;
        }
        final String targetId = parentPartId.orElseThrow().value();
        for (final Object partSource :
                list(handles().invoke("cubism.editor-model.model-source.parts", modelSource), "parts")) {
            final Object idObj = handles().invoke("cubism.editor-model.part-source.id", partSource);
            if (targetId.equals(handles().invoke("cubism.editor-model.part-id.value", idObj))) {
                return partSource;
            }
        }
        throw new NoSuchElementException("Parent Part is absent: " + targetId);
    }

    @Override
    Object findParentPartSource(final Object modelSource, final Object aliasSource) {
        for (final Object partSource :
                list(handles().invoke("cubism.editor-model.model-source.parts", modelSource), "parts")) {
            final Object aliasList = handles().invoke("cubism.editor-model.part-source.alias-list", partSource);
            if (aliasList instanceof List<?> aliases) {
                for (final Object candidate : aliases) {
                    if (candidate == aliasSource) {
                        return partSource;
                    }
                }
            }
        }
        return null;
    }

    @Override
    Object resolveReferenceTargetGuid(final Object modelSource, final ModelObjectReference ref) {
        final String collectionAlias =
                switch (ref.kind()) {
                    case PART -> "cubism.editor-model.model-source.parts";
                    case ART_MESH -> "cubism.editor-model.model-source.all-art-meshes";
                    case WARP_DEFORMER, ROTATION_DEFORMER -> "cubism.editor-model.model-source.all-deformers";
                    case ALIAS -> "cubism.editor-model.model-source.all-aliases";
                    case GLUE, ART_PATH ->
                        throw new IllegalArgumentException("Unsupported Alias reference target kind: " + ref.kind());
                };
        for (final Object candidate : list(handles().invoke(collectionAlias, modelSource), "reference candidates")) {
            final Object idObj = handles().invoke("cubism.editor-model.parameter-controllable-source.id", candidate);
            final String idText = text(handles().invoke("cubism.editor-model.id.value", idObj), "object ID");
            if (idText.equals(ref.id())) {
                return invoke("cubism.editor-model.art-mesh-source.guid", candidate);
            }
        }
        throw new IllegalArgumentException("Alias reference target is absent from the active model: " + ref);
    }

    @Override
    Optional<ModelObjectReference> resolveModelObjectByGuid(final Object modelSource, final String targetGuid) {
        for (final var entry : List.of(
                Map.entry("cubism.editor-model.model-source.parts", ModelObjectKind.PART),
                Map.entry("cubism.editor-model.model-source.all-art-meshes", ModelObjectKind.ART_MESH),
                Map.entry("cubism.editor-model.model-source.all-aliases", ModelObjectKind.ALIAS))) {
            for (final Object candidate : list(handles().invoke(entry.getKey(), modelSource), "objects")) {
                final String g = guid(invoke("cubism.editor-model.art-mesh-source.guid", candidate));
                if (targetGuid.equals(g)) {
                    final Object idObj =
                            handles().invoke("cubism.editor-model.parameter-controllable-source.id", candidate);
                    return Optional.of(new ModelObjectReference(
                            entry.getValue(),
                            text(handles().invoke("cubism.editor-model.id.value", idObj), "object ID")));
                }
            }
        }
        for (final Object deformer :
                list(handles().invoke("cubism.editor-model.model-source.all-deformers", modelSource), "deformers")) {
            final String g = guid(invoke("cubism.editor-model.art-mesh-source.guid", deformer));
            if (targetGuid.equals(g)) {
                final Object idObj = handles().invoke("cubism.editor-model.parameter-controllable-source.id", deformer);
                final ModelObjectKind kind = handles().isInstance("cubism.editor-model.warp-source.class", deformer)
                        ? ModelObjectKind.WARP_DEFORMER
                        : ModelObjectKind.ROTATION_DEFORMER;
                return Optional.of(new ModelObjectReference(
                        kind, text(handles().invoke("cubism.editor-model.id.value", idObj), "deformer ID")));
            }
        }
        return Optional.empty();
    }

    @Override
    boolean wouldFormCycle(final Object modelSource, final String selfGuid, final String candidateTargetGuid) {
        if (selfGuid.equals(candidateTargetGuid)) {
            return true;
        }
        final Map<String, String> aliasTargets = new HashMap<>();
        for (final Object aliasSource :
                list(handles().invoke("cubism.editor-model.model-source.all-aliases", modelSource), "aliases")) {
            final String g = guid(invoke("cubism.editor-model.art-mesh-source.guid", aliasSource));
            optionalGuid(handles().invoke("cubism.editor-model.alias-source.reference-object-guid", aliasSource))
                    .ifPresent(target -> aliasTargets.put(g, target));
        }
        final Set<String> visited = new HashSet<>();
        visited.add(selfGuid);
        String cursor = candidateTargetGuid;
        while (cursor != null) {
            if (!visited.add(cursor)) {
                return true;
            }
            cursor = aliasTargets.get(cursor);
        }
        return false;
    }

    String nextAliasId(final Object modelSource) {
        final Set<String> existing = new HashSet<>();
        for (final Object aliasSource :
                list(handles().invoke("cubism.editor-model.model-source.all-aliases", modelSource), "aliases")) {
            final Object hostId = handles().invoke("cubism.editor-model.parameter-controllable-source.id", aliasSource);
            existing.add(text(handles().invoke("cubism.editor-model.id.value", hostId), "Alias ID"));
        }
        int index = 1;
        while (existing.contains("Alias" + index)) {
            index++;
        }
        return "Alias" + index;
    }

    @Override
    IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object modelSource, final Object model) {
        if (bindingReads != null) {
            return bindingReads.artMeshIdsByGuidObject(
                    identity, modelSource, model, () -> buildArtMeshIdsByGuid(modelSource));
        }
        return buildArtMeshIdsByGuid(modelSource);
    }

    IdentityHashMap<Object, ArtMeshId> buildArtMeshIdsByGuid(final Object modelSource) {
        final List<?> artMeshSources =
                list(handles().invoke("cubism.editor-model.model-source.all-art-meshes", modelSource), "ArtMeshes");
        final IdentityHashMap<Object, ArtMeshId> idsByGuid = new IdentityHashMap<>(Math.max(16, artMeshSources.size()));
        for (final Object artMeshSource : artMeshSources) {
            final Object g = handles().invoke("cubism.editor-model.art-mesh-source.guid", artMeshSource);
            final Object idObj =
                    handles().invoke("cubism.editor-model.parameter-controllable-source.id", artMeshSource);
            idsByGuid.put(
                    g, new ArtMeshId(text(handles().invoke("cubism.editor-model.id.value", idObj), "ArtMesh ID")));
        }
        return idsByGuid;
    }

    @Override
    List<Object> resolveArtMeshGuids(final Object modelSource, final List<ArtMeshId> requested) {
        final List<?> artMeshes =
                list(handles().invoke("cubism.editor-model.model-source.all-art-meshes", modelSource), "ArtMeshes");
        final ArrayList<Object> guids = new ArrayList<>(requested.size());
        for (final ArtMeshId maskId : requested) {
            Object found = null;
            for (final Object artMesh : artMeshes) {
                final Object idObj = handles().invoke("cubism.editor-model.parameter-controllable-source.id", artMesh);
                if (maskId.value()
                        .equals(text(handles().invoke("cubism.editor-model.id.value", idObj), "ArtMesh ID"))) {
                    found = handles().invoke("cubism.editor-model.art-mesh-source.guid", artMesh);
                    break;
                }
            }
            if (found == null) {
                throw new IllegalArgumentException("ArtMesh is absent from the active model: " + maskId.value());
            }
            guids.add(found);
        }
        return List.copyOf(guids);
    }

    @Override
    Object resolveHostEnum(final String valuesAlias, final String enumName, final String label) {
        final Object raw = handles().invokeStatic(valuesAlias);
        if (raw instanceof Object[] constants) {
            for (final Object constant : constants) {
                if (constant instanceof Enum<?> e && e.name().equals(enumName)) {
                    return constant;
                }
            }
        }
        throw new IllegalArgumentException("Unsupported " + label + " on this Cubism host: " + enumName);
    }

    /**
     * Performs blend mode of on the active editor adapter.
     *
     * @param hostColorComposition host color composition
     * @return blend mode of result
     */
    public static BlendMode blendModeOf(final Object hostColorComposition) {
        if (hostColorComposition == null) {
            return BlendMode.UNKNOWN;
        }
        final String name = hostColorComposition instanceof Enum<?> e ? e.name() : String.valueOf(hostColorComposition);
        return switch (name) {
            case "NORMAL" -> BlendMode.NORMAL;
            case "ADD" -> BlendMode.ADDITIVE;
            case "MULTIPLY" -> BlendMode.MULTIPLICATIVE;
            default -> BlendMode.ADVANCED;
        };
    }

    static AlphaComposition alphaCompositionOf(final Object hostAlpha) {
        if (hostAlpha == null) {
            return AlphaComposition.UNKNOWN;
        }
        final String name = hostAlpha instanceof Enum<?> e ? e.name() : String.valueOf(hostAlpha);
        return switch (name) {
            case "OVER" -> AlphaComposition.OVER;
            case "ATOP" -> AlphaComposition.ATOP;
            case "OUT" -> AlphaComposition.OUT;
            case "CONJOINT" -> AlphaComposition.CONJOINT;
            case "DISJOINT" -> AlphaComposition.DISJOINT;
            default -> AlphaComposition.UNKNOWN;
        };
    }

    @Override
    Color readFormColor(final Object form, final String getterAlias) {
        final Object floatColor = invoke(getterAlias, form);
        return new Color(
                number(invoke("cubism.editor-model.float-color.red", floatColor)),
                number(invoke("cubism.editor-model.float-color.green", floatColor)),
                number(invoke("cubism.editor-model.float-color.blue", floatColor)),
                number(invoke("cubism.editor-model.float-color.alpha", floatColor)));
    }

    Optional<Color> optionalColor(final Object floatColor) {
        if (floatColor == null) {
            return Optional.empty();
        }
        return Optional.of(new Color(
                number(invoke("cubism.editor-model.float-color.red", floatColor)),
                number(invoke("cubism.editor-model.float-color.green", floatColor)),
                number(invoke("cubism.editor-model.float-color.blue", floatColor)),
                number(invoke("cubism.editor-model.float-color.alpha", floatColor))));
    }

    @Override
    void applyColor(final String colorAlias, final Object form, final Color color) {
        EditorKeyformSelectionSupport.setNativeColor(resolver, colorAlias, form, color, ALIAS_NULL_COLOR_MESSAGE);
    }

    @Override
    Object formByGuid(final Object aliasSource, final String formGuid) {
        return EditorKeyformSelectionSupport.nativeForm(
                resolver,
                aliasSource,
                ALIAS_KEYFORMS_ALIAS,
                formGuid,
                () -> new IllegalStateException("Alias keyform is stale: " + formGuid));
    }

    static Form findForm(final AliasAuthoringSnapshot snapshot, final String formGuid) {
        return snapshot.forms().stream()
                .filter(f -> f.formGuid().equals(formGuid))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Alias keyform is stale: " + formGuid));
    }

    static List<AxisView> toAxisViews(final List<Axis> axes) {
        return axes.stream()
                .map(a -> new AxisView(a.parameterGuid(), a.defaultValue(), a.keys()))
                .toList();
    }

    static List<CellView> toCellViews(final List<Cell> cells) {
        return cells.stream()
                .map(c -> new CellView(c.formGuid(), toCoordinateViews(c.coordinates())))
                .toList();
    }

    static List<CoordinateView> toCoordinateViews(final List<Coordinate> coordinates) {
        return coordinates.stream()
                .map(c -> new CoordinateView(c.parameterGuid(), c.value()))
                .toList();
    }

    static List<Coordinate> toCoordinates(final List<CoordinateView> coordinates) {
        return coordinates.stream()
                .map(c -> new Coordinate(c.parameterGuid(), c.value()))
                .toList();
    }

    @Override
    Object invoke(final String alias, final Object target, final Object... arguments) {
        return handles().invoke(alias, Objects.requireNonNull(target, alias), arguments);
    }

    @Override
    void writeAlias(
            final Object modelSource,
            final AliasBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied,
            final Runnable compensate,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread(actionName);
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, actionName)
                .subject("alias:" + current.id().value() + ":" + actionName)
                .refusalLabel(actionName)
                .admit((edit, label) -> {
                    final Object handler = invoke("cubism.editor-model.alias-source.handler", current.source());
                    final Object aliasUndo = handles()
                            .invoke("cubism.editor-model.alias-handler.create-undo-for-all-edit", handler, actionName);
                    EditorAuthoringWrite.requireUndoAccepted(
                            handles().invoke("cubism.editor-model.undo.add", edit, aliasUndo, Boolean.TRUE),
                            actionName);
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                refreshPaletteAndCanvas(app);
                                return null;
                            });
                    handles().invoke("cubism.editor-model.undo.add-listener", aliasUndo, listener);
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .compensate(compensate)
                .restored(restored)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private final class EditorAliases implements Aliases {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorAliases(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Alias> all() {
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            return bindings(identity, source, model).stream()
                    .map(b -> (Alias) new EditorAlias(identity, source, model, b.id(), b.source()))
                    .toList();
        }

        @Override
        public Alias find(final AliasId id) {
            Objects.requireNonNull(id, "id");
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            final AliasBinding found = bindingById(identity, source, model, id);
            return new EditorAlias(identity, source, model, found.id(), found.source());
        }

        @Override
        public Alias create(
                final String name, final Optional<PartId> parentPartId, final ModelObjectReference referenceObject) {
            final String checkedName = Objects.requireNonNull(name, "name");
            if (checkedName.isBlank()) {
                throw new IllegalArgumentException("Alias name must not be blank");
            }
            final Optional<PartId> checkedParent = Objects.requireNonNull(parentPartId, "parentPartId");
            final ModelObjectReference checkedRef = Objects.requireNonNull(referenceObject, "referenceObject");
            final Optional<ModelObjectReference> parentRef =
                    checkedParent.map(partId -> new ModelObjectReference(ModelObjectKind.PART, partId.value()));
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    parentRef,
                    EditorModelObjectLifecycleSupport.nonBlankName(checkedName),
                    () -> EditorHostThread.dispatch("Cubism Alias create", () -> {
                        requireWriteAuthorized();
                        modelGuard.requireCurrent(identity, model);
                        final Object targetGuid = resolveReferenceTargetGuid(source, checkedRef);
                        final Object parentPartSource = resolveParentPartSource(source, checkedParent);
                        final String newIdText = nextAliasId(source);
                        final Object[] createdHolder = new Object[1];
                        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, "Turboism: Create Alias")
                                .subject(identity + ":alias:create:" + newIdText)
                                .refusalLabel("Aliases.create")
                                .admit((edit, label) -> {
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    final Object created =
                                            handles().construct("cubism.editor-model.alias-source.create");
                                    createdHolder[0] = created;
                                    final Object handler = invoke("cubism.editor-model.alias-source.handler", created);
                                    final Object aliasUndo = handles()
                                            .invoke(
                                                    "cubism.editor-model.alias-handler.create-undo-for-all-edit",
                                                    handler,
                                                    label);
                                    EditorAuthoringWrite.requireUndoAccepted(
                                            handles()
                                                    .invoke(
                                                            "cubism.editor-model.undo.add",
                                                            edit,
                                                            aliasUndo,
                                                            Boolean.TRUE),
                                            "Alias create");
                                    final Object listener = resolver.createFunctionalProxy(
                                            "cubism.editor-model.undo-listener.class", ignored -> {
                                                handles()
                                                        .invoke(
                                                                "cubism.editor-model.model-source.update-instances",
                                                                source);
                                                refreshPaletteAndCanvas(app);
                                                return null;
                                            });
                                    handles().invoke("cubism.editor-model.undo.add-listener", aliasUndo, listener);
                                })
                                .mutate(() -> {
                                    final Object created = createdHolder[0];
                                    final Object hostId =
                                            handles().construct("cubism.editor-model.alias-id.create", newIdText);
                                    handles().invoke("cubism.editor-model.alias-source.set-id", created, hostId);
                                    handles()
                                            .invoke(
                                                    "cubism.editor-model.parameter-controllable-source.set-local-name",
                                                    created,
                                                    checkedName);
                                    handles()
                                            .invoke(
                                                    "cubism.editor-model.alias-source.set-reference-object-guid",
                                                    created,
                                                    targetGuid);
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    handles().invoke("cubism.editor-model.alias-source-set.add", aliasSet, created);
                                    handles().invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    if (parentPartSource != null) {
                                        handles()
                                                .invoke(
                                                        "cubism.editor-model.part-source.add-child",
                                                        parentPartSource,
                                                        created,
                                                        Integer.valueOf(-1));
                                    }
                                    if (Boolean.TRUE.equals(
                                            handles().invoke("cubism.editor-model.alias-source.circulated", created))) {
                                        throw new IllegalArgumentException(
                                                "Alias reference creates a circular dependency: " + checkedRef);
                                    }
                                    verifyModel(source);
                                })
                                .verifyApplied(() ->
                                        bindings(source, model).stream().anyMatch(b -> b.source() == createdHolder[0]))
                                .compensate(() -> {
                                    final Object created = createdHolder[0];
                                    if (created == null) {
                                        return;
                                    }
                                    if (parentPartSource != null) {
                                        handles()
                                                .invoke(
                                                        "cubism.editor-model.part-source.remove-child",
                                                        parentPartSource,
                                                        created);
                                    }
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    handles().invoke("cubism.editor-model.alias-source-set.remove", aliasSet, created);
                                    handles().invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    handles().invoke("cubism.editor-model.model-source.update-instances", source);
                                })
                                .restored(() ->
                                        bindings(source, model).stream().noneMatch(b -> b.source() == createdHolder[0]))
                                .refresh(EnumSet.of(
                                        EditorRefreshRequirement.MODEL_INSTANCES,
                                        EditorRefreshRequirement.PART_PALETTE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY))
                                .build());
                        return new EditorAlias(identity, source, model, new AliasId(newIdText), createdHolder[0]);
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.ALIAS, created.id().value()),
                    ignored -> checkedName);
        }

        @Override
        public void remove(final Alias alias) {
            Objects.requireNonNull(alias, "alias");
            remove(alias.id());
        }

        @Override
        public void remove(final AliasId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    new ModelObjectReference(ModelObjectKind.ALIAS, id.value()),
                    () -> EditorHostThread.dispatch("Cubism Alias remove", () -> {
                        requireWriteAuthorized();
                        modelGuard.requireCurrent(identity, model);
                        final AliasBinding target = bindings(source, model).stream()
                                .filter(b -> b.id().equals(id))
                                .findFirst()
                                .orElseThrow(() -> new NoSuchElementException("Cubism Alias is absent: " + id.value()));
                        final Object parentPart = findParentPartSource(source, target.source());
                        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, "Turboism: Delete Alias")
                                .subject(identity + ":alias:remove:" + id.value())
                                .refusalLabel("Aliases.remove")
                                .admit((edit, label) -> {
                                    final Object handler =
                                            invoke("cubism.editor-model.alias-source.handler", target.source());
                                    final Object aliasUndo = handles()
                                            .invoke(
                                                    "cubism.editor-model.alias-handler.create-undo-for-all-edit",
                                                    handler,
                                                    label);
                                    EditorAuthoringWrite.requireUndoAccepted(
                                            handles()
                                                    .invoke(
                                                            "cubism.editor-model.undo.add",
                                                            edit,
                                                            aliasUndo,
                                                            Boolean.TRUE),
                                            "Alias remove");
                                    final Object listener = resolver.createFunctionalProxy(
                                            "cubism.editor-model.undo-listener.class", ignored -> {
                                                handles()
                                                        .invoke(
                                                                "cubism.editor-model.model-source.update-instances",
                                                                source);
                                                refreshPaletteAndCanvas(app);
                                                return null;
                                            });
                                    handles().invoke("cubism.editor-model.undo.add-listener", aliasUndo, listener);
                                })
                                .mutate(() -> {
                                    if (parentPart != null) {
                                        handles()
                                                .invoke(
                                                        "cubism.editor-model.part-source.remove-child",
                                                        parentPart,
                                                        target.source());
                                    }
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    handles()
                                            .invoke(
                                                    "cubism.editor-model.alias-source-set.remove",
                                                    aliasSet,
                                                    target.source());
                                    handles().invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    verifyModel(source);
                                })
                                .verifyApplied(() ->
                                        bindings(source, model).stream().noneMatch(b -> b.source() == target.source()))
                                .compensate(() -> {
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    handles()
                                            .invoke(
                                                    "cubism.editor-model.alias-source-set.add",
                                                    aliasSet,
                                                    target.source());
                                    handles().invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    if (parentPart != null) {
                                        handles()
                                                .invoke(
                                                        "cubism.editor-model.part-source.add-child",
                                                        parentPart,
                                                        target.source(),
                                                        Integer.valueOf(-1));
                                    }
                                    handles().invoke("cubism.editor-model.model-source.update-instances", source);
                                })
                                .restored(() ->
                                        bindings(source, model).stream().anyMatch(b -> b.source() == target.source()))
                                .refresh(EnumSet.of(
                                        EditorRefreshRequirement.MODEL_INSTANCES,
                                        EditorRefreshRequirement.PART_PALETTE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY))
                                .build());
                        return null;
                    }));
        }

        @Override
        public Optional<String> providerVersion() {
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            return Optional.ofNullable(resolver.cubismVersion());
        }
    }

    private final class EditorAliasKeyform implements AliasKeyform {
        private final EditorAlias owner;
        private final Object aliasSource;
        private final Object form;
        private final AliasAuthoringSnapshot layout;
        private final Selection selection;

        private EditorAliasKeyform(
                final EditorAlias owner,
                final Object aliasSource,
                final Object form,
                final AliasAuthoringSnapshot layout,
                final Selection selection) {
            this.owner = owner;
            this.aliasSource = aliasSource;
            this.form = form;
            this.layout = layout;
            this.selection = selection;
        }

        private AliasAuthoringSnapshot checked() {
            final AliasBinding cur = owner.current();
            if (cur.source() != aliasSource) {
                throw new IllegalStateException("Alias keyform handle is stale.");
            }
            final AliasAuthoringSnapshot current = readSnapshot(cur.id(), cur.source());
            if (!current.sourceGuid().equals(layout.sourceGuid())
                    || !current.axes().equals(layout.axes())
                    || !current.cells().equals(layout.cells())
                    || formByGuid(aliasSource, selection.formGuid()) != form) {
                throw new IllegalStateException("Alias keyform handle is stale.");
            }
            return current;
        }

        @Override
        public List<Coordinate> coordinates() {
            return EditorHostThread.dispatch("Alias keyform coordinates", () -> {
                checked();
                return toCoordinates(selection.coordinates());
            });
        }

        @Override
        public Form snapshot() {
            return EditorHostThread.dispatch("Alias keyform snapshot", () -> findForm(checked(), selection.formGuid()));
        }

        @Override
        public boolean defaultKeyform() {
            return EditorHostThread.dispatch("Alias keyform default check", () -> {
                checked();
                return EditorKeyformSelectionSupport.isDefaultForm(selection.defaultFormGuid(), selection.formGuid());
            });
        }

        @Override
        public void setOpacity(final float opacity) {
            if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("keyform opacity must be finite and between 0 and 1");
            }
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.of(opacity),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty())));
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            if (drawOrder < 0 || drawOrder > 1000) {
                throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
            }
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.empty(),
                            Optional.of(drawOrder),
                            Optional.empty(),
                            Optional.empty())));
        }

        @Override
        public void setMultiplyColor(final Color color) {
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of(Objects.requireNonNull(color, "color")),
                            Optional.empty())));
        }

        @Override
        public void setScreenColor(final Color color) {
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of(Objects.requireNonNull(color, "color")))));
        }
    }

    @Override
    AliasKeyform newAliasKeyform(
            final EditorAlias alias,
            final Object aliasSource,
            final Object nativeForm,
            final AliasAuthoringSnapshot snapshot,
            final Selection selection) {
        return new EditorAliasKeyform(alias, aliasSource, nativeForm, snapshot, selection);
    }

    /**
     * Releases all prebound alias call-site handles owned by this access facade.
     */
    @Override
    public void close() {
        closeCallSites();
    }
}
