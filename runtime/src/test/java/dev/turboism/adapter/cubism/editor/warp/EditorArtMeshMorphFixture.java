package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.method;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.EditorObjectReadAccess;
import dev.turboism.adapter.cubism.editor.artmesh.*;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.parameter.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtMeshMorphSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;

/** Real resolver/access/coordinator with native-list and undo substitutes, never host execution. */
public final class EditorArtMeshMorphFixture implements EditorAuthoringTransactionCoordinator.Host {
    @Override
    public void undoEditGroup(
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding expected,
            final Object edit) {}

    public static final ThreadLocal<EditorArtMeshMorphFixture> CURRENT = new ThreadLocal<>();
    public static final String M = "cubism.editor-model.", H = "cubism.editor-history.semantic.";
    public final Source source = new Source();
    public final Model model = new Model(source);
    public final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
    public final EditorAuthoringTransactionCoordinator.Binding binding =
            new EditorAuthoringTransactionCoordinator.Binding(
                    "morph-test", "document", 1, "model", 1, Thread.currentThread());
    public VerifiedMemberResolver resolver;
    public Object currentSource = source;
    public final List<Undo> history = new ArrayList<>();
    public final List<HistoryEntry> entries = new ArrayList<>();
    public int position, revision, begins, mutations, snapshots, refreshes, dirty, counter;
    public final List<String> writeLog = new ArrayList<>();
    public boolean nativeAbort, denyTransaction, rejectRoot, throwRoot, rejectListener, throwListener, failSnapshot;
    public boolean partialAdd, wrongSeed, doubleAdd;
    public boolean forceNativeNull;
    public boolean warpMode;
    public boolean rotationMode;
    public boolean artPathMode;
    public boolean glueMode;
    public boolean partMode;
    public boolean partExtended53;
    public boolean aliasMode;
    public boolean aliasSupported53;
    public boolean weightConstraintsMode;
    public Undo lastChangeEditBaseUndo;
    public int instanceUpdates, repaints;
    public int positionsReads, formGuidReads, formsReads, parametersReads;
    public Runnable afterMutation = () -> {};
    public Runnable afterRefresh = () -> {};

    public void resetReadCounters() {
        positionsReads = 0;
        formGuidReads = 0;
        formsReads = 0;
        parametersReads = 0;
        for (NativeForm form : source.forms) {
            form.positionsReads = 0;
            form.guidReads = 0;
        }
    }

    public void enableWeightConstraints() {
        weightConstraintsMode = true;
        source.targets.weightConstraints =
                new com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraintSet();
        resolver = resolver("5.3.02", null, null);
    }

    public EditorArtMeshMorphFixture() {
        edt();
        CURRENT.set(this);
        source.model = model;
        resolver = resolver("5.3.02", null, null);
    }

    public void neutralWarp() {
        warpMode = true;
        source.grid.bindings.clear();
        source.grid.rows.clear();
        source.forms.clear();
        source.forms.add(new NativeForm(source, "base", source.positions));
        source.grid.rows.put("base", List.of(new Row(new AccessKey(List.of()))));
        source.deformer = new Object();
        resolver = resolver("5.3.02", null, null);
    }

    public void boundWarp() {
        warpMode = true;
        source.deformer = new Object();
        resolver = resolver("5.3.02", null, null);
    }

    public void rotationDeformer(final boolean bound) {
        rotationMode = true;
        if (!bound) {
            source.grid.bindings.clear();
            source.grid.rows.clear();
            source.forms.clear();
            source.forms.add(new NativeForm(source, "base", source.positions));
            source.grid.rows.put("base", List.of(new Row(new AccessKey(List.of()))));
        }
        source.deformer = new Object();
        resolver = resolver("5.3.02", null, null);
    }

    public void artPath() {
        artPathMode = true;
        resolver = resolver("5.3.02", null, null);
    }

    public void glue() {
        glueMode = true;
        resolver = resolver("5.3.02", null, null);
    }

    public void part(final boolean extended53) {
        partMode = true;
        partExtended53 = extended53;
        resolver = resolver(extended53 ? "5.3.02" : "5.2.03", null, null);
    }

    public void alias(final boolean supported53) {
        aliasMode = true;
        aliasSupported53 = supported53;
        resolver = resolver(supported53 ? "5.3.02" : "5.2.03", null, null);
    }

    public EditorRotationMorphState rotationState() {
        return new EditorRotationMorphState(resolver, source, model, model);
    }

    public void createRotationMorph(
            String parameter, float key, Float opacity, dev.turboism.sdk.cubism.model.RotationDeformerForm form) {
        EditorRotationMorphAccess.create(
                resolver,
                new dev.turboism.sdk.cubism.id.DeformerId("rot"),
                () -> currentSource,
                model,
                model,
                new dev.turboism.sdk.cubism.id.ParameterId("Param" + parameter),
                key,
                opacity,
                form,
                () -> {
                    if (denyTransaction) throw new UnsupportedOperationException("no coordinator");
                },
                () -> coordinator.isCreatedTargetRestored(binding, source),
                contribution -> coordinator.mutate(binding, contribution),
                this::refreshNative);
    }

    public EditorWarpMorphState warpState() {
        return new EditorWarpMorphState(resolver, source, model, model);
    }

    public void createWarpOpacity(String parameter, float key, float opacity) {
        EditorWarpMorphAccess.create(
                resolver,
                new dev.turboism.sdk.cubism.id.DeformerId("warp"),
                () -> currentSource,
                model,
                model,
                new dev.turboism.sdk.cubism.id.ParameterId("Param" + parameter),
                key,
                opacity,
                null,
                () -> {
                    if (denyTransaction) throw new UnsupportedOperationException("no coordinator");
                },
                () -> coordinator.isCreatedTargetRestored(binding, source),
                contribution -> coordinator.mutate(binding, contribution),
                this::refreshNative);
    }

    public ArtMeshMorphKeyform key(final float value) {
        return key("m", value, false);
    }

    public ArtMeshMorphKeyform create(final float value) {
        return key("m", value, true);
    }

    public ArtMeshMorphKeyform key(final String guid, final float value, final boolean create) {
        return EditorArtMeshMorphAccess.open(
                resolver,
                new ArtMeshId("mesh"),
                () -> currentSource,
                model,
                model,
                guid,
                value,
                create,
                () -> {
                    if (denyTransaction) throw new UnsupportedOperationException("no coordinator");
                },
                contribution -> coordinator.mutate(binding, contribution),
                this::refreshNative);
    }

    public EditorArtMeshMorphState state() {
        return EditorArtMeshMorphState.read(resolver, new ArtMeshId("mesh"), source, model, model);
    }

    public AuthoringTransactionResult<Void> transaction(final Runnable callback) {
        return coordinator.execute(binding, AuthoringTransactionOptions.of("morph test"), () -> {
            callback.run();
            return null;
        });
    }

    public void refreshNative() {
        edt();
        refreshes++;
        final var callback = afterRefresh;
        afterRefresh = () -> {};
        callback.run();
    }

    public void undo() {
        history.get(--position).undo();
        revision++;
    }

    public void redo() {
        history.get(position++).redo();
        revision++;
    }

    public static void edt() {
        assertTrue(SwingUtilities.isEventDispatchThread());
    }

    public Drawable drawable(final VerifiedMemberResolver r, final boolean withCoordinator) {
        final EditorCurrentGuard guard = (id, value) -> {
            edt();
            if (!"model".equals(id) || value != model || currentSource != source)
                throw new IllegalStateException("stale model");
        };
        return new EditorObjectReadAccess(
                        r,
                        guard,
                        new EditorMorphTargetAccess(r, guard::requireCurrent),
                        null,
                        null,
                        null,
                        withCoordinator ? coordinator : null,
                        withCoordinator ? () -> binding : null)
                .drawables("model", model, model)
                .find(new ArtMeshId("mesh"));
    }

    public static EditorArtMeshMorphFixture instance() {
        edt();
        return CURRENT.get();
    }

    public EditorArtMeshMorphFixture completePack() {
        edt();
        return this;
    }

    public void updatePalette(final boolean update) {
        edt();
    }

    public void repaint(final boolean update) {
        edt();
        repaints++;
        refreshNative();
    }

    public VerifiedMemberResolver resolver(
            final String version, final String missingAlias, final String missingCapability) {
        final var s = new LinkedHashMap<String, StaticSelector>();
        java.util.function.Consumer<StaticSelector> add = selector -> s.put(selector.alias(), selector);
        add.accept(method(M + "guid.value", Guid.class, "value"));
        add.accept(method(M + "form-guid.value", Guid.class, "value"));
        add.accept(method(M + "id.value", Guid.class, "value"));
        final String[][] sourceMethods = {
            {"parameter-controllable-source.guid", "guid"},
            {"art-mesh-source.guid", "guid"},
            {"art-mesh-source.positions", "positions"},
            {"art-mesh-source.uvs", "uvs"},
            {"art-mesh-source.indices", "indices"},
            {"art-mesh-source.keyforms", "forms"},
            {"parameter-controllable.keyform-grid", "grid"},
            {"parameter-controllable.morph-target-set", "targets"},
            {"parameter-controllable-source.default-key-form", "base"},
            {"parameter-controllable-source.extensions", "extensions"},
            {"parameter-controllable-source.locked-in-hierarchy", "locked"},
            {"parameter-controllable-source.target-deformer-source", "deformer"},
            {"parameter-controllable-source.extended-morph-set", "extended"}
        };
        for (var pair : sourceMethods) add.accept(method(M + pair[0], Source.class, pair[1]));
        add.accept(method(M + "model.parameter-set", Model.class, "self"));
        add.accept(method(M + "parameter-set.parameters", Model.class, "parameters"));
        add.accept(method(M + "model-source.root-part", Model.class, "self"));
        add.accept(method(M + "part-source.children", PartContainer.class, "children"));
        add.accept(method(M + "parameter.source", Definition.class, "self"));
        add.accept(method(M + "parameter.value", Definition.class, "value"));
        for (String name : List.of("guid", "id", "name", "minimum", "maximum", "repeat"))
            add.accept(method(M + "parameter-source." + name, Definition.class, name));
        add.accept(method(M + "parameter-source.default", Definition.class, "defaultValue"));
        add.accept(method(M + "parameter-source.snap-epsilon", Definition.class, "epsilon"));
        add.accept(method(M + "parameter-source.morph-target", Definition.class, "morph"));
        add.accept(method(M + "parameter-source.model-source", Definition.class, "model"));
        add.accept(method(M + "keyform-grid.bindings", Grid.class, "bindings"));
        add.accept(method(M + "keyform-binding.keys", Definition.class, "keys"));
        add.accept(method(M + "keyform-binding.parameter-guid", Definition.class, "guid"));
        add.accept(method(M + "keyform-binding.parameter-id", Definition.class, "id"));
        add.accept(method(H + "keyform-binding.parameter", Definition.class, "self"));
        add.accept(method(H + "keyform-grid.forms-for-guid", Grid.class, "rows", Guid.class));
        add.accept(method(H + "keyform-on-grid.access-key", Row.class, "key"));
        add.accept(method(H + "keyform-access-key.coordinates", AccessKey.class, "coordinates"));
        add.accept(method(H + "key-on-parameter.binding", Coordinate.class, "binding"));
        add.accept(method(H + "key-on-parameter.value", Coordinate.class, "value"));
        add.accept(method(H + "form.guid", NativeForm.class, "guid"));
        add.accept(method(H + "art-mesh-form.source", NativeForm.class, "source"));
        add.accept(method(M + "art-mesh-form.positions", NativeForm.class, "positions"));
        add.accept(method(M + "art-mesh-form.set-positions", NativeForm.class, "setPositions", float[].class));
        add.accept(method(M + "drawable-form.draw-order", NativeForm.class, "order"));
        add.accept(method(M + "drawable-form.set-draw-order", NativeForm.class, "setOrder", int.class));
        add.accept(method(M + "drawable-form.opacity", NativeForm.class, "opacity"));
        add.accept(method(M + "drawable-form.set-opacity", NativeForm.class, "setOpacity", float.class));
        add.accept(method(M + "drawable-form.multiply-color", NativeForm.class, "multiply"));
        add.accept(method(M + "drawable-form.screen-color", NativeForm.class, "screen"));
        add.accept(method(M + "drawable-form.coord-type", NativeForm.class, "coordinate"));
        add.accept(method(M + "coord-type.label", CoordType.class, "label"));
        add.accept(method(M + "form.name", NativeForm.class, "name"));
        add.accept(method(M + "form.notes", NativeForm.class, "notes"));
        for (String name : List.of("red", "green", "blue", "alpha")) {
            add.accept(method(M + "float-color." + name, Color.class, name));
            String setter = "set" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            add.accept(method(M + "float-color.set-" + name, Color.class, setter, float.class));
        }
        add.accept(method(M + "morph-target-set.morph-targets", TargetSet.class, "targets"));
        add.accept(method(M + "morph-target-set.owner", TargetSet.class, "owner"));
        add.accept(method(M + "morph-target-set.constraints", TargetSet.class, "constraints"));
        add.accept(method(M + "morph-target-set.remove", TargetSet.class, "remove", Target.class));
        add.accept(method(
                M + "morph-constraints.entries",
                weightConstraintsMode
                        ? com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraintSet.class
                        : Constraints.class,
                "entries"));
        add.accept(
                method(M + "morph-target-set.can-add-key", TargetSet.class, "canAdd", Definition.class, float.class));
        add.accept(method(M + "morph-target-set.create-undo", TargetSet.class, "snapshot", String.class));
        add.accept(StaticSelector.field(
                M + "morph-target-utils.instance",
                name(MorphTargetUtils.class),
                "INSTANCE",
                "L" + name(MorphTargetUtils.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        add.accept(method(
                M + "morph-target.change-parameter",
                MorphTargetUtils.class,
                "changeParameter",
                Target.class,
                Guid.class,
                Float.class));
        add.accept(method(M + "morph-target.parameter-guid", Target.class, "parameterGuid"));
        add.accept(method(M + "morph-target.keyform-guid", Target.class, "formGuid"));
        add.accept(method(M + "morph-target.key-value", Target.class, "value"));
        add.accept(method(M + "morph-target.owner", Target.class, "owner"));
        add.accept(method(M + "morph-target.edit-base-parameter-map", Target.class, "editBaseMap"));
        add.accept(method(M + "morph-target-edit-base-map.current-entries", EditBaseMap.class, "currentEntries"));
        add.accept(
                method(M + "morph-target-edit-base-map.setup", EditBaseMap.class, "setup", Source.class, Model.class));
        add.accept(method(M + "morph-target-edit-base-map.setup-exe", EditBaseMap.class, "setupExe", Iterable.class));
        add.accept(method(M + "morph-target-edit-base-map.clear", EditBaseMap.class, "clear"));
        add.accept(method(M + "native-list.immutable", NativeList.class, "immutable"));
        add.accept(StaticSelector.classSelector(M + "extended-interpolation.class", name(Extended.class)));
        add.accept(StaticSelector.field(
                M + "morph-authoring-utils.instance",
                name(Utils.class),
                "INSTANCE",
                "L" + name(Utils.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        add.accept(method(
                M + "morph-authoring-utils.create-key",
                Utils.class,
                "create",
                Model.class,
                Source.class,
                float.class,
                Guid.class,
                Group.class));
        add.accept(constructor("list-undo.create", ListSnapshot.class, String.class, ArrayList.class));
        add.accept(constructor("group-undo.create", Group.class, String.class));
        add.accept(method(M + "undo.add", Group.class, "add", Undo.class, boolean.class));
        add.accept(method(M + "undo.add-listener", Undo.class, "addListener", Listener.class));
        add.accept(method(M + "undo.execute-undo", Undo.class, "undo"));
        add.accept(StaticSelector.classSelector(M + "undo-listener.class", name(Listener.class)));
        add.accept(StaticSelector.classSelector(M + "art-mesh.class", name(Mesh.class)));
        add.accept(StaticSelector.classSelector(M + "art-mesh-source.class", name(Source.class)));
        add.accept(StaticSelector.classSelector(M + "part-source.class", name(PartContainer.class)));
        add.accept(method(M + "model-source.all-art-meshes", Model.class, "allArtMeshes"));
        add.accept(method(M + "model.all-art-meshes", Model.class, "meshes"));
        add.accept(method(M + "art-mesh.source", Mesh.class, "source"));
        add.accept(method(M + "parameter-controllable-source.id", Source.class, "id"));
        add.accept(method(M + "model-source.update-instances", Model.class, "updateInstances"));
        add.accept(StaticSelector.staticMethod(
                M + "app-controller.instance",
                name(EditorArtMeshMorphFixture.class),
                "instance",
                "()L" + name(EditorArtMeshMorphFixture.class) + ";",
                StaticSelector.ACCESS_PUBLIC));
        add.accept(method(M + "app-controller.complete-pack", EditorArtMeshMorphFixture.class, "completePack"));
        add.accept(method(
                M + "complete-pack.update-part-palette",
                EditorArtMeshMorphFixture.class,
                "updatePalette",
                boolean.class));
        add.accept(method(
                M + "complete-pack.update-deformer-palette",
                EditorArtMeshMorphFixture.class,
                "updatePalette",
                boolean.class));
        add.accept(
                method(M + "complete-pack.repaint-canvas", EditorArtMeshMorphFixture.class, "repaint", boolean.class));
        if (warpMode) {
            add.accept(method(M + "deformer-source.guid", Source.class, "guid"));
            add.accept(method(M + "warp-source.row", Source.class, "row"));
            add.accept(method(M + "warp-source.col", Source.class, "col"));
            add.accept(method(M + "warp-source.quad-transform", Source.class, "quad"));
            add.accept(method(M + "warp-source.keyforms", Source.class, "forms"));
            add.accept(method(M + "warp-form.positions", NativeForm.class, "positions"));
            add.accept(method(M + "warp-form.set-positions", NativeForm.class, "setPositions", float[].class));
            add.accept(method(M + "deformer-form.opacity", NativeForm.class, "opacity"));
            add.accept(method(M + "deformer-form.set-opacity", NativeForm.class, "setOpacity", float.class));
            add.accept(method(M + "deformer-form.multiply-color", NativeForm.class, "multiply"));
            add.accept(method(M + "deformer-form.screen-color", NativeForm.class, "screen"));
            add.accept(method(H + "deformer-form.source", NativeForm.class, "source"));
            for (String alias :
                    dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract.READ_ALIASES)
                s.putIfAbsent(alias, method(alias, Unused.class, "fail"));
            for (String alias :
                    dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract.WARP_REQUIRED_ALIASES)
                s.putIfAbsent(alias, method(alias, Unused.class, "fail"));
        }
        if (rotationMode) {
            add.accept(method(M + "deformer-source.guid", Source.class, "guid"));
            add.accept(method(M + "rotation-source.base-angle", Source.class, "baseAngle"));
            add.accept(method(M + "rotation-source.keyforms", Source.class, "forms"));
            add.accept(method(M + "rotation-form.angle", NativeForm.class, "angle"));
            add.accept(method(M + "rotation-form.origin-x", NativeForm.class, "originX"));
            add.accept(method(M + "rotation-form.origin-y", NativeForm.class, "originY"));
            add.accept(method(M + "rotation-form.scale", NativeForm.class, "scale"));
            add.accept(method(M + "rotation-form.reflect-x", NativeForm.class, "reflectX"));
            add.accept(method(M + "rotation-form.reflect-y", NativeForm.class, "reflectY"));
            add.accept(method(M + "rotation-form.set-angle", NativeForm.class, "setAngle", float.class));
            add.accept(method(M + "rotation-form.set-origin-x", NativeForm.class, "setOriginX", float.class));
            add.accept(method(M + "rotation-form.set-origin-y", NativeForm.class, "setOriginY", float.class));
            add.accept(method(M + "rotation-form.set-scale", NativeForm.class, "setScale", float.class));
            add.accept(method(M + "rotation-form.set-reflect-x", NativeForm.class, "setReflectX", boolean.class));
            add.accept(method(M + "rotation-form.set-reflect-y", NativeForm.class, "setReflectY", boolean.class));
            add.accept(method(M + "deformer-form.opacity", NativeForm.class, "opacity"));
            add.accept(method(M + "deformer-form.set-opacity", NativeForm.class, "setOpacity", float.class));
            add.accept(method(M + "deformer-form.multiply-color", NativeForm.class, "multiply"));
            add.accept(method(M + "deformer-form.screen-color", NativeForm.class, "screen"));
            add.accept(method(H + "deformer-form.source", NativeForm.class, "source"));
            add.accept(method(M + "parameter-controllable.calculated-form", DeformerInstance.class, "calculated"));
            add.accept(method(M + "parameter-controllable.interpolated-form", DeformerInstance.class, "interpolated"));
            add.accept(method(M + "deformer.current-keyform", DeformerInstance.class, "currentKeyform"));
            add.accept(method(M + "model-source.default-keyform-locked", Model.class, "defaultKeyformLocked"));
            for (String alias :
                    dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract.READ_ALIASES)
                s.putIfAbsent(alias, method(alias, Unused.class, "fail"));
            for (String alias :
                    dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract
                            .ROTATION_REQUIRED_ALIASES) s.putIfAbsent(alias, method(alias, Unused.class, "fail"));
        }
        if (artPathMode) {
            add.accept(method(M + "art-path-source.keyforms", Source.class, "forms"));
            add.accept(method(M + "art-path-form.positions", NativeForm.class, "artPathPoints"));
            add.accept(method(M + "art-path-point.curve-position", ArtPathPointFixture.class, "curvePosition"));
            add.accept(method(M + "spline-curve-point.point", CurvePositionFixture.class, "point"));
            add.accept(method(
                    M + "spline-curve-point.set-point", CurvePositionFixture.class, "setPoint", VectorFixture.class));
            add.accept(method(M + "vector.x", VectorFixture.class, "x"));
            add.accept(method(M + "vector.y", VectorFixture.class, "y"));
            add.accept(constructor("vector.create", VectorFixture.class, Float.class, Float.class));
        }
        if (glueMode) {
            add.accept(method(M + "glue-source.keyforms", Source.class, "forms"));
            add.accept(method(M + "glue-form.intensity", NativeForm.class, "intensity"));
            add.accept(method(M + "glue-form.set-intensity", NativeForm.class, "setIntensity", float.class));
        }
        if (partMode) {
            add.accept(method(M + "part-source.keyforms", Source.class, "forms"));
            add.accept(method(M + "part-form.draw-order", NativeForm.class, "order"));
            add.accept(method(M + "part-form.set-draw-order", NativeForm.class, "setOrder", int.class));
            if (partExtended53) {
                add.accept(method(M + "part-form.opacity", NativeForm.class, "opacity"));
                add.accept(method(M + "part-form.set-opacity", NativeForm.class, "setOpacity", float.class));
                add.accept(method(M + "part-form.multiply-color", NativeForm.class, "multiply"));
                add.accept(method(M + "part-form.screen-color", NativeForm.class, "screen"));
            }
        }
        if (aliasMode && aliasSupported53) {
            add.accept(method(M + "alias-source.keyforms", Source.class, "forms"));
            add.accept(method(M + "alias-form.opacity", NativeForm.class, "opacity"));
            add.accept(method(M + "alias-form.set-opacity", NativeForm.class, "setOpacity", float.class));
            add.accept(method(M + "alias-form.draw-order", NativeForm.class, "order"));
            add.accept(method(M + "alias-form.set-draw-order", NativeForm.class, "setOrder", int.class));
            add.accept(method(M + "alias-form.multiply-color", NativeForm.class, "multiply"));
            add.accept(method(M + "alias-form.screen-color", NativeForm.class, "screen"));
        }
        final var legacy = new HashSet<>(EditorObjectReadSelectorContract.REQUIRED_ALIASES);
        legacy.addAll(EditorHistoryReadSelectorContract.REQUIRED_ALIASES);
        for (String alias : legacy) s.putIfAbsent(alias, method(alias, Unused.class, "fail"));
        for (String alias : EditorArtMeshMorphSelectorContract.REQUIRED_ALIASES)
            s.putIfAbsent(alias, method(alias, Unused.class, "fail"));
        s.remove(missingAlias);
        final var caps = new HashSet<>(EditorArtMeshAuthoringReadSelectorContract.CAPABILITY_IDS);
        caps.add(EditorArtMeshMorphSelectorContract.CAPABILITY_ID);
        caps.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        caps.add("cubism.editor-history.read");
        if (warpMode) {
            caps.addAll(dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract.CAPABILITY_IDS);
            caps.add(
                    dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID);
        }
        if (rotationMode) {
            caps.addAll(
                    dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract.CAPABILITY_IDS);
            caps.add(
                    dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract
                            .WRITE_CAPABILITY_ID);
            caps.add(
                    dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract
                            .CAPABILITY_ID);
        }
        caps.remove(missingCapability);
        return TestVerifiedResolvers.create(
                version,
                EditorArtMeshMorphSelectorContract.ADAPTER_SLICE_ID,
                caps,
                List.copyOf(s.values()),
                getClass().getClassLoader());
    }

    private static StaticSelector constructor(final String alias, final Class<?> owner, final Class<?>... args) {
        return StaticSelector.constructor(
                M + alias, name(owner), MethodType.methodType(void.class, args).toMethodDescriptorString(), 1);
    }

    private static String name(final Class<?> c) {
        return c.getName().replace('.', '/');
    }

    public static final class Unused {
        public Object fail() {
            throw new AssertionError("unused selector invoked");
        }
    }

    public interface PartContainer {
        List<Object> children();
    }

    public static final class PartNode implements PartContainer {
        public final List<Object> children = new ArrayList<>();

        public PartNode(final Object... initial) {
            children.addAll(List.of(initial));
        }

        @Override
        public List<Object> children() {
            return children;
        }
    }

    public static final class DeformerInstance {
        public NativeForm calculated;
        public NativeForm interpolated;
        public NativeForm currentKeyform;

        public NativeForm calculated() {
            return calculated;
        }

        public NativeForm interpolated() {
            return interpolated;
        }

        public NativeForm currentKeyform() {
            return currentKeyform;
        }
    }

    public static final class Extended {
        public int setupCalls;
        public int updateCalls;
        public int undoRecorded;
        public int undoApplied;
        public int redoApplied;
        public final ExtendedHandler handler = new ExtendedHandler(this);

        public void setupFormStructure(final boolean a, final boolean b) {
            setupCalls++;
        }

        public void updateInterpolatedForms(final boolean a) {
            updateCalls++;
        }

        public ExtendedHandler getHandler() {
            return handler;
        }
    }

    public static final class ExtendedHandler {
        public final Extended owner;

        public ExtendedHandler(final Extended owner) {
            this.owner = owner;
        }

        public void a(final Group group, final String label, final boolean flag) {
            owner.undoRecorded++;
            group.add(
                    new Undo() {
                        @Override
                        public void undo() {
                            owner.undoApplied++;
                        }

                        @Override
                        public void redo() {
                            owner.redoApplied++;
                        }
                    },
                    true);
        }
    }

    public record Guid(String value) {}

    public static final class Color {
        private float red, green, blue, alpha;

        public Color(final float red, final float green, final float blue, final float alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
        }

        public float red() {
            return red;
        }

        public float green() {
            return green;
        }

        public float blue() {
            return blue;
        }

        public float alpha() {
            return alpha;
        }

        public void setRed(final float value) {
            edt();
            red = value;
            final var f = CURRENT.get();
            if (f != null) {
                f.mutations++;
                f.afterMutation.run();
            }
        }

        public void setGreen(final float value) {
            edt();
            green = value;
            final var f = CURRENT.get();
            if (f != null) {
                f.mutations++;
                f.afterMutation.run();
            }
        }

        public void setBlue(final float value) {
            edt();
            blue = value;
            final var f = CURRENT.get();
            if (f != null) {
                f.mutations++;
                f.afterMutation.run();
            }
        }

        public void setAlpha(final float value) {
            edt();
            alpha = value;
            final var f = CURRENT.get();
            if (f != null) {
                f.mutations++;
                f.afterMutation.run();
            }
        }

        public Color copy() {
            return new Color(red, green, blue, alpha);
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Color c
                    && Float.compare(red, c.red) == 0
                    && Float.compare(green, c.green) == 0
                    && Float.compare(blue, c.blue) == 0
                    && Float.compare(alpha, c.alpha) == 0;
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(red, green, blue, alpha);
        }

        @Override
        public String toString() {
            return "Color[" + red + "," + green + "," + blue + "," + alpha + "]";
        }
    }

    public record CoordType(String label) {}

    public static final class NativeList<E> extends ArrayList<E> {
        public boolean immutable;

        public boolean immutable() {
            edt();
            return immutable;
        }
    }

    public static final class Definition {
        public final String id;
        public final boolean morph;
        public float value, minimum, defaultValue, maximum = 1, epsilon = .001f;
        public boolean repeat;

        public Definition(final String id, final boolean morph) {
            this.id = id;
            this.morph = morph;
            minimum = morph ? 0 : -1;
        }

        public Definition self() {
            edt();
            return this;
        }

        public Guid guid() {
            return new Guid(id);
        }

        public Guid id() {
            return new Guid("Param" + id);
        }

        public String name() {
            return id;
        }

        public Model model() {
            return CURRENT.get().model;
        }

        public float value() {
            return value;
        }

        public float minimum() {
            return minimum;
        }

        public float defaultValue() {
            return defaultValue;
        }

        public float maximum() {
            return maximum;
        }

        public float epsilon() {
            return epsilon;
        }

        public boolean morph() {
            return morph;
        }

        public boolean repeat() {
            return repeat;
        }

        public List<Float> keys() {
            return List.of(-1f, 0f, 1f);
        }
    }

    public record Coordinate(Definition binding, float value) {}

    public record AccessKey(List<Coordinate> coordinates) {}

    public record Row(AccessKey key) {}

    public static final class Grid {
        public final List<Definition> bindings =
                new ArrayList<>(List.of(new Definition("x", false), new Definition("y", false)));
        public final Map<String, List<Row>> rows = new LinkedHashMap<>();

        public List<Definition> bindings() {
            return bindings;
        }

        public List<Row> rows(final Guid guid) {
            return rows.getOrDefault(guid.value(), List.of());
        }
    }

    public static final class NativeForm {
        public final Source source;
        public final Guid guid;
        public float[] positions;
        public int order = 500;
        public float opacity = 1;
        public float intensity = 0.5f;
        public float angle = 0f, originX = 0f, originY = 0f, scale = 1f;
        public boolean reflectX = false, reflectY = false;
        public Color multiply = new Color(1, 1, 1, 1), screen = new Color(0, 0, 0, 1);
        public String name = "form", notes, coordinate = "Canvas";
        public int positionsReads;
        public int guidReads;

        public NativeForm(final Source source, final String guid, final float[] positions) {
            this.source = source;
            this.guid = new Guid(guid);
            this.positions = positions.clone();
        }

        public NativeForm copy() {
            final var f = new NativeForm(source, guid.value(), positions);
            f.order = order;
            f.opacity = opacity;
            f.intensity = intensity;
            f.angle = angle;
            f.originX = originX;
            f.originY = originY;
            f.scale = scale;
            f.reflectX = reflectX;
            f.reflectY = reflectY;
            f.multiply = multiply.copy();
            f.screen = screen.copy();
            f.name = name;
            f.notes = notes;
            f.coordinate = coordinate;
            return f;
        }

        public void restore(final NativeForm f) {
            positions = f.positions.clone();
            order = f.order;
            opacity = f.opacity;
            intensity = f.intensity;
            angle = f.angle;
            originX = f.originX;
            originY = f.originY;
            scale = f.scale;
            reflectX = f.reflectX;
            reflectY = f.reflectY;
            multiply = f.multiply.copy();
            screen = f.screen.copy();
            name = f.name;
            notes = f.notes;
            coordinate = f.coordinate;
        }

        public Source source() {
            return source;
        }

        public Guid guid() {
            guidReads++;
            final var f = CURRENT.get();
            if (f != null) f.formGuidReads++;
            return guid;
        }

        public float[] positions() {
            positionsReads++;
            final var f = CURRENT.get();
            if (f != null) f.positionsReads++;
            return positions;
        }

        public int order() {
            return order;
        }

        public float opacity() {
            return opacity;
        }

        public float intensity() {
            return intensity;
        }

        public void setIntensity(final float value) {
            edt();
            final var f = CURRENT.get();
            intensity = value;
            f.mutations++;
            f.writeLog.add("intensity:" + guid.value());
            f.afterMutation.run();
        }

        public List<ArtPathPointFixture> artPathPoints() {
            final var list = new ArrayList<ArtPathPointFixture>(positions.length / 2);
            for (int i = 0; i < positions.length; i += 2) {
                list.add(new ArtPathPointFixture(this, i));
            }
            return list;
        }

        public Color multiply() {
            return multiply;
        }

        public Color screen() {
            return screen;
        }

        public CoordType coordinate() {
            return new CoordType(coordinate);
        }

        public String name() {
            return name;
        }

        public String notes() {
            return notes;
        }

        public void setPositions(final float[] positions) {
            edt();
            this.positions = positions;
            final var f = CURRENT.get();
            f.mutations++;
            f.writeLog.add("positions:" + guid.value());
            f.afterMutation.run();
        }

        public void setOpacity(final float value) {
            edt();
            opacity = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public float angle() {
            return angle;
        }

        public float originX() {
            return originX;
        }

        public float originY() {
            return originY;
        }

        public float scale() {
            return scale;
        }

        public boolean reflectX() {
            return reflectX;
        }

        public boolean reflectY() {
            return reflectY;
        }

        public void setAngle(final float value) {
            edt();
            angle = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public void setOriginX(final float value) {
            edt();
            originX = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public void setOriginY(final float value) {
            edt();
            originY = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public void setScale(final float value) {
            edt();
            scale = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public void setReflectX(final boolean value) {
            edt();
            reflectX = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public void setReflectY(final boolean value) {
            edt();
            reflectY = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public void setOrder(final int value) {
            edt();
            this.order = value;
            final var f = CURRENT.get();
            f.mutations++;
            f.writeLog.add("order:" + guid.value());
            f.afterMutation.run();
        }
    }

    public static final class ArtPathPointFixture {
        public final NativeForm form;
        public final int offset;

        public ArtPathPointFixture(final NativeForm form, final int offset) {
            this.form = form;
            this.offset = offset;
        }

        public CurvePositionFixture curvePosition() {
            return new CurvePositionFixture(form, offset);
        }
    }

    public static final class CurvePositionFixture {
        public final NativeForm form;
        public final int offset;

        public CurvePositionFixture(final NativeForm form, final int offset) {
            this.form = form;
            this.offset = offset;
        }

        public VectorFixture point() {
            return new VectorFixture(form.positions[offset], form.positions[offset + 1]);
        }

        public void setPoint(final VectorFixture vec) {
            edt();
            form.positions[offset] = vec.x;
            form.positions[offset + 1] = vec.y;
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }
    }

    public static final class VectorFixture {
        public final float x;
        public final float y;

        public VectorFixture(final Float x, final Float y) {
            this.x = x;
            this.y = y;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }
    }

    public static final class EditBaseMap {
        public final LinkedHashMap<Guid, Float> entries = new LinkedHashMap<>();

        public Iterable<Map.Entry<Guid, Float>> currentEntries() {
            return List.copyOf(entries.entrySet());
        }

        public Undo setup(final Source source, final Model model) {
            edt();
            final var f = CURRENT.get();
            final var oldEntries = new LinkedHashMap<>(entries);
            final var nextEntries = new LinkedHashMap<Guid, Float>();
            for (Definition p : model.parameters) {
                if (!p.morph) {
                    nextEntries.put(p.guid(), p.value());
                }
            }
            entries.clear();
            entries.putAll(nextEntries);
            f.mutations++;
            f.afterMutation.run();
            final Undo changeUndo = new Undo() {
                @Override
                public void undo() {
                    entries.clear();
                    entries.putAll(oldEntries);
                }

                @Override
                public void redo() {
                    entries.clear();
                    entries.putAll(nextEntries);
                }
            };
            f.lastChangeEditBaseUndo = changeUndo;
            return changeUndo;
        }

        public void setupExe(final Iterable<?> rawEntries) {
            edt();
            final var f = CURRENT.get();
            entries.clear();
            for (Object item : rawEntries) {
                if (item instanceof Map.Entry<?, ?> e) {
                    entries.put((Guid) e.getKey(), ((Number) e.getValue()).floatValue());
                } else {
                    try {
                        Object k = item.getClass().getMethod("getFirst").invoke(item);
                        Object v = item.getClass().getMethod("getSecond").invoke(item);
                        entries.put((Guid) k, ((Number) v).floatValue());
                    } catch (ReflectiveOperationException ex) {
                        throw new RuntimeException(ex);
                    }
                }
            }
            f.mutations++;
            f.afterMutation.run();
        }

        public void clear() {
            edt();
            final var f = CURRENT.get();
            entries.clear();
            f.mutations++;
            f.afterMutation.run();
        }

        public EditBaseMap copy() {
            final var clone = new EditBaseMap();
            clone.entries.putAll(entries);
            return clone;
        }
    }

    public static final class Target {
        public final Source owner;
        public Guid parameterGuid;
        public final Guid formGuid;
        public Float value;
        public final EditBaseMap editBaseMap;

        public Target(final Source owner, final Guid parameterGuid, final Guid formGuid, final Float value) {
            this(owner, parameterGuid, formGuid, value, new EditBaseMap());
        }

        public Target(
                final Source owner,
                final Guid parameterGuid,
                final Guid formGuid,
                final Float value,
                final EditBaseMap editBaseMap) {
            this.owner = owner;
            this.parameterGuid = parameterGuid;
            this.formGuid = formGuid;
            this.value = value;
            this.editBaseMap = editBaseMap;
        }

        public Source owner() {
            return owner;
        }

        public Guid parameterGuid() {
            return parameterGuid;
        }

        public Guid formGuid() {
            return formGuid;
        }

        public Float value() {
            return value;
        }

        public EditBaseMap editBaseMap() {
            return editBaseMap;
        }

        public Target copy() {
            return new Target(owner, parameterGuid, formGuid, value, editBaseMap.copy());
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Target t
                    && owner == t.owner
                    && java.util.Objects.equals(parameterGuid, t.parameterGuid)
                    && java.util.Objects.equals(formGuid, t.formGuid)
                    && java.util.Objects.equals(value, t.value);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(owner, parameterGuid, formGuid, value);
        }
    }

    public static final class MorphTargetUtils {
        public static final MorphTargetUtils INSTANCE = new MorphTargetUtils();

        public Undo changeParameter(final Target target, final Guid newParamGuid, final Float newKey) {
            edt();
            final var f = CURRENT.get();
            f.mutations++;
            final Guid oldParamGuid = target.parameterGuid;
            final Float oldKey = target.value;
            target.parameterGuid = newParamGuid;
            target.value = newKey;
            f.afterMutation.run();
            return new Undo() {
                @Override
                public void undo() {
                    target.parameterGuid = oldParamGuid;
                    target.value = oldKey;
                }

                @Override
                public void redo() {
                    target.parameterGuid = newParamGuid;
                    target.value = newKey;
                }
            };
        }
    }

    public static final class Constraints {
        public final List<Object> entries = new ArrayList<>();

        public List<Object> entries() {
            return entries;
        }
    }

    public static final class TargetSet {
        public final Source source;
        public final NativeList<Target> targets = new NativeList<>();
        public final Constraints constraints = new Constraints();
        public com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraintSet weightConstraints;

        public TargetSet(final Source source) {
            this.source = source;
        }

        public Source owner() {
            return source;
        }

        public List<Target> targets() {
            return targets;
        }

        public Object constraints() {
            return weightConstraints != null ? weightConstraints : constraints;
        }

        public boolean canAdd(final Definition p, final float value) {
            return Math.abs(value - p.defaultValue) > p.epsilon
                    && value >= p.minimum
                    && value <= p.maximum
                    && targets.stream()
                            .noneMatch(t ->
                                    t.parameterGuid().equals(p.guid()) && Math.abs(t.value() - value) <= p.epsilon);
        }

        public void remove(final Target target) {
            edt();
            targets.remove(target);
            final var f = CURRENT.get();
            f.mutations++;
            f.afterMutation.run();
        }

        public Undo snapshot(final String label) {
            return new TargetSnapshot(this);
        }
    }

    public static final class Source {
        public final Grid grid = new Grid();
        public final NativeList<NativeForm> forms = new NativeList<>();
        public final TargetSet targets = new TargetSet(this);
        public final List<Object> extensions = new ArrayList<>();
        public float[] positions = {8, 8, 264, 8, 264, 136, 8, 136};
        public Model model;
        public float baseAngle = 0f;
        public boolean locked;
        public Object deformer, extended;

        public Source() {
            for (int i = 0; i < 9; i++) {
                String id = "f" + i;
                forms.add(new NativeForm(this, id, positions));
                grid.rows.put(
                        id,
                        List.of(new Row(new AccessKey(List.of(
                                new Coordinate(grid.bindings.get(0), i / 3 - 1),
                                new Coordinate(grid.bindings.get(1), i % 3 - 1))))));
            }
        }

        public float baseAngle() {
            return baseAngle;
        }

        public int row() {
            return 1;
        }

        public int col() {
            return 1;
        }

        public boolean quad() {
            return false;
        }

        public Guid guid() {
            edt();
            return new Guid("source");
        }

        public Guid id() {
            edt();
            return new Guid("mesh");
        }

        public float[] positions() {
            return positions;
        }

        public float[] uvs() {
            return new float[] {0, 0, 1, 0, 1, 1, 0, 1};
        }

        public int[] indices() {
            return new int[] {0, 1, 2, 0, 2, 3};
        }

        public List<NativeForm> forms() {
            final var f = CURRENT.get();
            if (f != null) f.formsReads++;
            return forms;
        }

        public NativeForm base() {
            return forms.get(0);
        }

        public Grid grid() {
            return grid;
        }

        public TargetSet targets() {
            return targets;
        }

        public List<Object> extensions() {
            return extensions;
        }

        public boolean locked() {
            return locked;
        }

        public Object deformer() {
            return deformer;
        }

        public Object extended() {
            return extended;
        }
    }

    public static final class Model implements PartContainer {
        public final Source source;
        public final List<Definition> parameters = new ArrayList<>();
        public final List<Object> rootChildren = new ArrayList<>();
        public boolean defaultKeyformLocked;
        public Mesh mesh;

        public Model(final Source source) {
            this.source = source;
            parameters.addAll(source.grid.bindings);
            parameters.add(new Definition("m", true));
            parameters.add(new Definition("n", true));
            rootChildren.add(source);
            mesh = new Mesh(source);
        }

        public Model self() {
            return this;
        }

        public List<Definition> parameters() {
            final var f = CURRENT.get();
            if (f != null) f.parametersReads++;
            return parameters;
        }

        @Override
        public List<Object> children() {
            return rootChildren;
        }

        public List<Source> allArtMeshes() {
            return List.of(source);
        }

        public boolean defaultKeyformLocked() {
            return defaultKeyformLocked;
        }

        public List<Mesh> meshes() {
            edt();
            return List.of(mesh);
        }

        public void updateInstances() {
            edt();
            CURRENT.get().instanceUpdates++;
        }
    }

    public interface Listener {
        void changed(Object event);
    }

    public record Mesh(Source source) {}

    public abstract static class Undo {
        final List<Listener> listeners = new ArrayList<>();

        public boolean addListener(final Listener listener) {
            if (CURRENT.get().throwListener) throw new IllegalStateException("listener");
            if (CURRENT.get().rejectListener) return false;
            listeners.add(listener);
            return true;
        }

        void notifyListeners() {
            listeners.forEach(l -> l.changed(this));
        }

        public abstract void undo();

        public abstract void redo();
    }

    public static final class Group extends Undo {
        public final List<Undo> children = new ArrayList<>();
        public boolean root;

        public Group(final String label) {}

        public boolean add(final Undo child, final boolean accepted) {
            assertTrue(accepted);
            final var f = CURRENT.get();
            if (root && f.throwRoot) throw new IllegalStateException("root admission");
            if (root && f.rejectRoot) return false;
            children.add(child);
            return true;
        }

        @Override
        public void undo() {
            for (int i = children.size() - 1; i >= 0; i--) children.get(i).undo();
            notifyListeners();
        }

        @Override
        public void redo() {
            children.forEach(Undo::redo);
            notifyListeners();
        }
    }

    public static final class ListSnapshot extends Undo {
        public final ArrayList<NativeForm> list;
        public final List<NativeForm> beforeRefs, beforeValues;
        public List<NativeForm> afterRefs, afterValues;

        public ListSnapshot(final String label, final ArrayList<NativeForm> list) {
            final var f = CURRENT.get();
            f.snapshots++;
            if (f.failSnapshot) throw new IllegalStateException("snapshot");
            this.list = list;
            beforeRefs = List.copyOf(list);
            beforeValues = list.stream().map(NativeForm::copy).toList();
        }

        @Override
        public void undo() {
            if (afterRefs == null) {
                afterRefs = List.copyOf(list);
                afterValues = list.stream().map(NativeForm::copy).toList();
            }
            restore(beforeRefs, beforeValues);
        }

        @Override
        public void redo() {
            restore(afterRefs, afterValues);
        }

        public void restore(final List<NativeForm> refs, final List<NativeForm> values) {
            for (int i = 0; i < refs.size(); i++) refs.get(i).restore(values.get(i));
            list.clear();
            list.addAll(refs);
        }
    }

    public static final class TargetSnapshot extends Undo {
        public final TargetSet set;
        public final List<Target> before;
        public final List<com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraint> beforeConstraints;
        public List<Target> after;
        public List<com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraint> afterConstraints;

        public TargetSnapshot(final TargetSet set) {
            this.set = set;
            before = set.targets.stream().map(Target::copy).toList();
            beforeConstraints = set.weightConstraints != null ? set.weightConstraints.copyEntries() : null;
        }

        @Override
        public void undo() {
            if (after == null) {
                after = set.targets.stream().map(Target::copy).toList();
                afterConstraints = set.weightConstraints != null ? set.weightConstraints.copyEntries() : null;
            }
            restore(before, beforeConstraints);
        }

        @Override
        public void redo() {
            restore(after, afterConstraints);
        }

        public void restore(
                final List<Target> values,
                final List<com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraint> constraints) {
            set.targets.clear();
            values.stream().map(Target::copy).forEach(set.targets::add);
            if (set.weightConstraints != null && constraints != null) {
                set.weightConstraints.restoreEntries(constraints);
            }
        }
    }

    public static final class Utils {
        public static final Utils INSTANCE = new Utils();

        public Target create(
                final Model model, final Source source, final float key, final Guid guid, final Group group) {
            assertNull(group, "eager native undo must not be registered");
            edt();
            final var f = CURRENT.get();
            f.mutations++;
            final var p = model.parameters.stream()
                    .filter(d -> d.guid().equals(guid))
                    .findFirst()
                    .orElseThrow();
            if (f.forceNativeNull || !source.targets.canAdd(p, key)) return null;
            // Native substitute blends every stored field, independently of the production seed oracle.
            final var targets = source.targets.targets.stream()
                    .filter(t -> t.parameterGuid().equals(guid))
                    .sorted(java.util.Comparator.comparingDouble(t -> t.value()))
                    .toList();
            final NativeForm base = source.forms.get(source.grid.bindings.isEmpty() ? 0 : 4);
            var knots = new ArrayList<java.util.Map.Entry<Float, NativeForm>>();
            knots.add(java.util.Map.entry(p.defaultValue, base));
            for (Target target : targets) {
                NativeForm tf = source.forms.stream()
                        .filter(v -> v.guid.equals(target.formGuid()))
                        .findFirst()
                        .orElseThrow();
                knots.add(java.util.Map.entry(target.value(), tf));
            }
            knots.sort(java.util.Comparator.comparingDouble(java.util.Map.Entry::getKey));
            NativeForm left = base, right = base;
            float ratio = 0f;
            if (key <= knots.get(0).getKey()) {
                left = right = knots.get(0).getValue();
            } else if (key >= knots.get(knots.size() - 1).getKey()) {
                left = right = knots.get(knots.size() - 1).getValue();
            } else {
                for (int i = 1; i < knots.size(); i++) {
                    if (key <= knots.get(i).getKey()) {
                        left = knots.get(i - 1).getValue();
                        right = knots.get(i).getValue();
                        float lo = knots.get(i - 1).getKey();
                        float hi = knots.get(i).getKey();
                        ratio = (key - lo) / (hi - lo);
                        break;
                    }
                }
            }
            final float[] expected = new float[base.positions.length];
            for (int i = 0; i < expected.length; i++) {
                expected[i] += left.positions[i] * (1 - ratio);
                expected[i] += right.positions[i] * ratio;
                expected[i] = (base.positions[i] + expected[i]) + base.positions[i] * -1f;
            }
            if (f.wrongSeed) for (int i = 0; i < expected.length; i++) expected[i] -= base.positions[i];
            final var form = new NativeForm(source, "new" + (++f.counter), expected);
            float order = 0;
            order += left.order * (1 - ratio);
            order += right.order * ratio;
            final int interpolated = (int) (order + (order > 0 ? .001f : order < 0 ? -.001f : 0));
            float deltaOrder = base.order;
            deltaOrder += interpolated;
            deltaOrder += base.order * -1f;
            final int delta = (int) (deltaOrder + Math.signum(deltaOrder) * .001f);
            form.order = (int) (delta + Math.signum(delta) * .001f);
            form.opacity = 0;
            form.opacity += left.opacity * (1 - ratio);
            form.opacity += right.opacity * ratio;
            form.opacity = (base.opacity + form.opacity) + base.opacity * -1f;
            form.multiply = seedColor(base.multiply, blendColor(left.multiply, right.multiply, ratio));
            form.screen = seedColor(base.screen, blendColor(left.screen, right.screen, ratio));
            form.coordinate = base.coordinate;
            form.name = p.name() + " (" + key + ")";
            form.notes = base.notes;
            source.forms.add(form);
            if (f.partialAdd) throw new IllegalStateException("after first eager add");
            final var target = new Target(source, guid, form.guid, key);
            source.targets.targets.add(target);
            if (f.doubleAdd) {
                source.forms.add(form);
                source.targets.targets.add(target);
            }
            f.afterMutation.run();
            return target;
        }

        private static Color seedColor(final Color base, final Color interpolated) {
            final float[] a = {base.red(), base.green(), base.blue(), base.alpha()};
            final float[] b = {interpolated.red(), interpolated.green(), interpolated.blue(), interpolated.alpha()};
            for (int i = 0; i < b.length; i++) {
                b[i] += a[i];
                b[i] += -a[i];
            }
            return new Color(b[0], b[1], b[2], b[3]);
        }

        private static Color blendColor(final Color left, final Color right, final float ratio) {
            final float[] a = {left.red(), left.green(), left.blue(), left.alpha()};
            final float[] b = {right.red(), right.green(), right.blue(), right.alpha()};
            final float[] result = new float[4];
            for (int i = 0; i < result.length; i++) {
                result[i] += a[i] * (1 - ratio);
                result[i] += b[i] * ratio;
            }
            return new Color(result[0], result[1], result[2], result[3]);
        }
    }

    @Override
    public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
        return currentSource == source;
    }

    public HistorySnapshot history() {
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1,
                revision,
                position,
                List.copyOf(entries),
                position > 0,
                position < entries.size(),
                "document-binding",
                "manager-binding");
    }

    @Override
    public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
        return history();
    }

    @Override
    public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
        begins++;
        final var root = new Group(label);
        root.root = true;
        return root;
    }

    @Override
    public void endEdit(
            final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
        if (abort) {
            if (nativeAbort) ((Undo) edit).undo();
        } else {
            while (history.size() > position) {
                history.remove(position);
                entries.remove(position);
            }
            history.add((Undo) edit);
            entries.add(new HistoryEntry(position, "morph", true));
            position++;
            revision++;
        }
    }

    @Override
    public void refresh(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Set<EditorRefreshRequirement> requirements) {
        dirty++;
        if (requirements.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
            model.updateInstances();
            refreshNative();
        }
    }

    @Override
    public Optional<String> prepareHistoryMetadata(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Object edit,
            final String transactionId,
            final HistoryEntryDetail detail,
            final Optional<HistoryAction> action) {
        return Optional.empty();
    }

    @Override
    public Optional<String> committedHistoryEntryId(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final HistorySnapshot before,
            final HistorySnapshot after,
            final String transactionId,
            final String label) {
        return Optional.of("entry-" + after.position());
    }

    @Override
    public String diagnosticId(final String code, final Throwable failure) {
        return code;
    }
}
