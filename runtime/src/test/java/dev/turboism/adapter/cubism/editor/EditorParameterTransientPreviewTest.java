package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.NativeParameterLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterTransientPreviewSelectorContract;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.Stubs;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class EditorParameterTransientPreviewTest {

    @AfterEach
    void clearHost() {
        Host.currentDocument = null;
        Host.completePack = null;
        Host.mainFrame = null;
    }

    @Test
    void applyTransientValuesBatchesWritesWithoutUndoOrDirtyMarking() {
        final Fixture fixture = new Fixture("model-a", 12.0F, -0.75F);
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");

        final Map<ParameterId, Float> restValues = new LinkedHashMap<>();
        restValues.put(new ParameterId("ParamAngleX"), 0.0F);
        restValues.put(new ParameterId("ParamMouthOpenY"), 0.0F);

        access.active().parameters().applyTransientValues(restValues);

        assertEquals(0.0F, fixture.angleX.value);
        assertEquals(0.0F, fixture.mouthOpenY.value);
        assertEquals(2, fixture.operation.calls);
        assertEquals(1, fixture.source.updateInstancesCalls);
        assertEquals(1, fixture.completePack.parameterRefreshes);
        assertEquals(false, fixture.completePack.lastParameterImmediate);
        assertEquals(1, fixture.completePack.canvasRepaints);
        assertEquals(true, fixture.completePack.lastCanvasImmediate);
        assertEquals(0, fixture.editMode.beginCalls, "transient preview must never begin an Undo edit");
        assertEquals(0, fixture.editMode.endCalls, "transient preview must never end an Undo edit");
        assertEquals(0, fixture.document.dirtyUpdates, "transient preview must never mark the document dirty");

        // Clamping and restoring back to Active Pose also produces zero Undo/dirty side effects.
        final Map<ParameterId, Float> activeValues = new LinkedHashMap<>();
        activeValues.put(new ParameterId("ParamAngleX"), 99.0F);
        activeValues.put(new ParameterId("ParamMouthOpenY"), -0.75F);

        access.active().parameters().applyTransientValues(activeValues);

        assertEquals(30.0F, fixture.angleX.value, "values must be clamped to parameter min/max");
        assertEquals(-0.75F, fixture.mouthOpenY.value);
        assertEquals(4, fixture.operation.calls);
        assertEquals(2, fixture.source.updateInstancesCalls);
        assertEquals(2, fixture.completePack.parameterRefreshes);
        assertEquals(2, fixture.completePack.canvasRepaints);
        assertEquals(0, fixture.editMode.beginCalls);
        assertEquals(0, fixture.document.dirtyUpdates);
    }

    @Test
    void applyTransientValuesWithEmptyOrUnchangedMapHasZeroHostSideEffects() {
        final Fixture fixture = new Fixture("model-a", 12.0F, 0.0F);
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");

        access.active().parameters().applyTransientValues(Map.of());
        access.active().parameters().applyTransientValues(Map.of(new ParameterId("ParamAngleX"), 12.0F));

        assertEquals(0, fixture.operation.calls);
        assertEquals(0, fixture.source.updateInstancesCalls);
        assertEquals(0, fixture.completePack.parameterRefreshes);
        assertEquals(0, fixture.completePack.canvasRepaints);
        assertEquals(0, fixture.editMode.beginCalls);
        assertEquals(0, fixture.document.dirtyUpdates);
    }

    @Test
    void applyTransientValuesValidatesInputBeforeMutatingHost() {
        final Fixture fixture = new Fixture("model-a", 12.0F, -0.5F);
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");

        assertThrows(
                IllegalArgumentException.class,
                () -> access.active()
                        .parameters()
                        .applyTransientValues(Map.of(new ParameterId("ParamAngleX"), Float.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> access.active()
                        .parameters()
                        .applyTransientValues(Map.of(new ParameterId("ParamAngleX"), Float.POSITIVE_INFINITY)));
        assertThrows(
                NoSuchElementException.class,
                () -> access.active().parameters().applyTransientValues(Map.of(new ParameterId("ParamMissing"), 0.0F)));

        assertEquals(0, fixture.operation.calls);
        assertEquals(12.0F, fixture.angleX.value);
        assertEquals(0, fixture.document.dirtyUpdates);
    }

    @Test
    void applyTransientValuesBypassesLockedParameterVetoWithoutDisablingNormalLock() {
        final Fixture fixture = new Fixture("model-a", 12.0F, -0.5F);
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");

        final List<String> observedEvents = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        coordinator.register(new ParameterLifecycleCoordinator.PluginHooks(
                descriptor(),
                List.of(new CubismPlugin() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        // Simulate ParameterLockPlugin holding ParamAngleX locked at its current value.
                        if ("ParamAngleX".equals(parameter.id().value())) {
                            return parameter.getValue();
                        }
                        return value;
                    }

                    @Override
                    public void onParameterValueChanged(
                            final Parameter parameter, final float oldValue, final float newValue) {
                        observedEvents.add(parameter.id().value() + ":" + oldValue + "->" + newValue);
                    }
                }),
                logger()));
        final NativeParameterLifecycleBridge bridge = new NativeParameterLifecycleBridge(coordinator, access::active);
        NativeParameterLifecycleBridge.install(bridge);
        try {
            // Transient preview writes through the native bridge guard without being vetoed or firing On events.
            access.active().parameters().applyTransientValues(Map.of(new ParameterId("ParamAngleX"), 0.0F));
            coordinator.awaitIdle();
            assertEquals(0.0F, fixture.angleX.value);
            assertEquals(List.of(), observedEvents);

            // Normal native edits remain intercepted and vetoed by the lock plugin.
            final float vetoed = NativeParameterLifecycleBridge.beforeNative("ParamAngleX", 25.0F);
            NativeParameterLifecycleBridge.afterNative();
            coordinator.awaitIdle();
            assertEquals(0.0F, vetoed);
        } finally {
            NativeParameterLifecycleBridge.uninstall(bridge);
            coordinator.close();
        }
    }

    @Test
    void applyTransientValuesFailsClosedWhenWriteCapabilityIsUnavailable() {
        final Fixture fixture = new Fixture("model-a", 12.0F, -0.5F);
        Host.install(fixture);
        final EditorBackedCubismModelAccess readOnly = new EditorBackedCubismModelAccess(resolver(false), "session-a");

        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnly.active()
                        .parameters()
                        .applyTransientValues(Map.of(new ParameterId("ParamAngleX"), 0.0F)));
        assertEquals(0, fixture.operation.calls);
        assertEquals(12.0F, fixture.angleX.value);
    }

    @Test
    void selectorContractRequiresZeroUndoOrDirtyAliases() {
        assertEquals(
                "adapter.editor-model.readwrite", EditorParameterTransientPreviewSelectorContract.ADAPTER_SLICE_ID);
        assertEquals("cubism.editor-model.write", EditorParameterTransientPreviewSelectorContract.CAPABILITY_ID);
        assertTrue(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.parameter-operation.set-value"));
        assertTrue(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.model-source.update-instances"));
        assertTrue(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.complete-pack.update-parameter"));
        assertTrue(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.complete-pack.repaint-canvas"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.edit-mode.begin"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.undo.add"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.modeling-document.mark-dirty"));
    }

    private static VerifiedMemberResolver resolver(final boolean allowWrite) {
        final String host = internal(Host.class);
        final String document = internal(Document.class);
        final String source = internal(ModelSource.class);
        final String model = internal(Model.class);
        final String set = internal(ParameterSet.class);
        final String parameter = internal(NativeParameter.class);
        final String metadata = internal(ParameterSource.class);
        final String id = internal(Id.class);
        final String completePack = internal(CompletePack.class);
        final String mainFrame = internal(MainFrame.class);
        final String palette = internal(ParameterPalette.class);
        final String paletteView = internal(ParameterPaletteView.class);
        final String operation = internal(ParameterOperation.class);

        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("cubism.editor-model.app-controller.class", host),
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        host,
                        "instance",
                        desc(Host.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.editor-model.app-controller.current-document",
                        Host.class,
                        "currentDocument",
                        desc(Document.class)),
                method(
                        "cubism.editor-model.app-controller.complete-pack",
                        Host.class,
                        "completePack",
                        desc(CompletePack.class)),
                method("cubism.editor-model.app-controller.main-frame", Host.class, "mainFrame", desc(MainFrame.class)),
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", document),
                method(
                        "cubism.editor-model.modeling-document.model-source",
                        Document.class,
                        "modelSource",
                        desc(ModelSource.class)),
                StaticSelector.classSelector("cubism.editor-model.model-source.class", source),
                method("cubism.editor-model.model-source.guid", ModelSource.class, "guid", desc(Id.class)),
                method(
                        "cubism.editor-model.model-source.current-instance",
                        ModelSource.class,
                        "currentInstance",
                        desc(Model.class)),
                method(
                        "cubism.editor-model.model-source.update-instances",
                        ModelSource.class,
                        "updateInstances",
                        "()V"),
                StaticSelector.classSelector("cubism.editor-model.model.class", model),
                method(
                        "cubism.editor-model.model.parameter-set",
                        Model.class,
                        "parameterSet",
                        desc(ParameterSet.class)),
                StaticSelector.classSelector("cubism.editor-model.parameter-set.class", set),
                method(
                        "cubism.editor-model.parameter-set.parameters",
                        ParameterSet.class,
                        "parameters",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.parameter.class", parameter),
                method("cubism.editor-model.parameter.id", NativeParameter.class, "id", desc(Id.class)),
                method("cubism.editor-model.parameter.value", NativeParameter.class, "value", "()F"),
                method(
                        "cubism.editor-model.parameter.source",
                        NativeParameter.class,
                        "source",
                        desc(ParameterSource.class)),
                StaticSelector.classSelector("cubism.editor-model.parameter-source.class", metadata),
                method("cubism.editor-model.parameter-source.minimum", ParameterSource.class, "minimum", "()F"),
                method("cubism.editor-model.parameter-source.maximum", ParameterSource.class, "maximum", "()F"),
                method("cubism.editor-model.parameter-source.default", ParameterSource.class, "defaultValue", "()F"),
                method(
                        "cubism.editor-model.parameter-source.name",
                        ParameterSource.class,
                        "name",
                        "()Ljava/lang/String;"),
                method("cubism.editor-model.parameter-source.repeat", ParameterSource.class, "repeat", "()Z"),
                method(
                        "cubism.editor-model.parameter-source.morph-target",
                        ParameterSource.class,
                        "morphTarget",
                        "()Z"),
                method("cubism.editor-model.parameter-source.combined", ParameterSource.class, "combined", "()Z"),
                StaticSelector.classSelector("cubism.editor-model.id.class", id),
                method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.guid.class", id),
                method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.complete-pack.class", completePack),
                method(
                        "cubism.editor-model.complete-pack.update-parameter",
                        CompletePack.class,
                        "updateParameter",
                        "(Z)V"),
                method("cubism.editor-model.complete-pack.repaint-canvas", CompletePack.class, "repaintCanvas", "(Z)V"),
                StaticSelector.classSelector("cubism.editor-model.main-frame.class", mainFrame),
                method(
                        "cubism.editor-model.main-frame.parameter-palette",
                        MainFrame.class,
                        "parameterPalette",
                        desc(ParameterPalette.class)),
                StaticSelector.classSelector("cubism.editor-model.parameter-palette.class", palette),
                method(
                        "cubism.editor-model.parameter-palette.view",
                        ParameterPalette.class,
                        "view",
                        desc(ParameterPaletteView.class)),
                StaticSelector.classSelector("cubism.editor-model.parameter-palette-view.class", paletteView),
                method(
                        "cubism.editor-model.parameter-palette-view.operation",
                        ParameterPaletteView.class,
                        "operation",
                        desc(ParameterOperation.class)),
                StaticSelector.classSelector("cubism.editor-model.parameter-operation.class", operation),
                method(
                        "cubism.editor-model.parameter-operation.set-value",
                        ParameterOperation.class,
                        "setValue",
                        "(L" + metadata + ";F)V"));

        final Set<String> capabilities = allowWrite
                ? Set.of("cubism.editor-model.read", "cubism.editor-model.write")
                : Set.of("cubism.editor-model.read");
        return TestVerifiedResolvers.create(
                "5.3.05", "adapter.editor-model.readwrite", capabilities, selectors, Host.class.getClassLoader());
    }

    private static PluginDescriptor descriptor() {
        return Stubs.descriptorBuilder("plugin-lock-sim").license("Test").build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }

    private static final class Fixture {
        final NativeParameter angleX;
        final NativeParameter mouthOpenY;
        final ParameterSet parameterSet;
        final Model model;
        final ModelSource source;
        final EditMode editMode;
        final Document document;
        final CompletePack completePack;
        final ParameterOperation operation;
        final MainFrame mainFrame;

        Fixture(final String modelId, final float angleXValue, final float mouthOpenYValue) {
            this.angleX = new NativeParameter("ParamAngleX", angleXValue, -30.0F, 30.0F, 0.0F);
            this.mouthOpenY = new NativeParameter("ParamMouthOpenY", mouthOpenYValue, -1.0F, 1.0F, 0.0F);
            this.parameterSet = new ParameterSet(List.of(angleX, mouthOpenY));
            this.model = new Model(parameterSet);
            this.source = new ModelSource(modelId, model);
            this.editMode = new EditMode();
            this.document = new Document(source, editMode);
            this.completePack = new CompletePack();
            this.operation = new ParameterOperation(parameterSet);
            this.mainFrame = new MainFrame(new ParameterPalette(new ParameterPaletteView(operation)));
        }
    }

    public static final class Host {
        static final Host INSTANCE = new Host();
        static Document currentDocument;
        static CompletePack completePack;
        static MainFrame mainFrame;

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return currentDocument;
        }

        public CompletePack completePack() {
            return completePack;
        }

        public MainFrame mainFrame() {
            return mainFrame;
        }

        static void install(final Fixture fixture) {
            currentDocument = fixture.document;
            completePack = fixture.completePack;
            mainFrame = fixture.mainFrame;
        }
    }

    public static final class Document {
        final ModelSource source;
        final EditMode editMode;
        int dirtyUpdates;

        Document(final ModelSource source, final EditMode editMode) {
            this.source = source;
            this.editMode = editMode;
        }

        public ModelSource modelSource() {
            return source;
        }

        public void markDirty() {
            dirtyUpdates++;
        }
    }

    public static final class EditMode {
        int beginCalls;
        int endCalls;
    }

    public static final class ModelSource {
        final Id guid;
        final Model currentInstance;
        int updateInstancesCalls;

        ModelSource(final String id, final Model model) {
            this.guid = new Id(id);
            this.currentInstance = model;
        }

        public Id guid() {
            return guid;
        }

        public Model currentInstance() {
            return currentInstance;
        }

        public void updateInstances() {
            updateInstancesCalls++;
        }
    }

    public static final class Model {
        final ParameterSet parameterSet;

        Model(final ParameterSet parameterSet) {
            this.parameterSet = parameterSet;
        }

        public ParameterSet parameterSet() {
            return parameterSet;
        }
    }

    public static final class ParameterSet {
        final List<NativeParameter> parameters;

        ParameterSet(final List<NativeParameter> parameters) {
            this.parameters = parameters;
        }

        public List<NativeParameter> parameters() {
            return parameters;
        }
    }

    public static final class NativeParameter {
        final Id id;
        final ParameterSource source;
        float value;

        NativeParameter(final String id, final float value, final float min, final float max, final float def) {
            this.id = new Id(id);
            this.source = new ParameterSource(id, min, max, def);
            this.value = value;
        }

        public Id id() {
            return id;
        }

        public float value() {
            return value;
        }

        public ParameterSource source() {
            return source;
        }
    }

    public static final class ParameterSource {
        final String name;
        final float min;
        final float max;
        final float def;

        ParameterSource(final String name, final float min, final float max, final float def) {
            this.name = name;
            this.min = min;
            this.max = max;
            this.def = def;
        }

        public float minimum() {
            return min;
        }

        public float maximum() {
            return max;
        }

        public float defaultValue() {
            return def;
        }

        public String name() {
            return name;
        }

        public boolean repeat() {
            return false;
        }

        public boolean morphTarget() {
            return false;
        }

        public boolean combined() {
            return false;
        }
    }

    public static final class CompletePack {
        int parameterRefreshes;
        int canvasRepaints;
        boolean lastParameterImmediate;
        boolean lastCanvasImmediate;

        public void updateParameter(final boolean immediate) {
            parameterRefreshes++;
            lastParameterImmediate = immediate;
        }

        public void repaintCanvas(final boolean immediate) {
            canvasRepaints++;
            lastCanvasImmediate = immediate;
        }
    }

    public static final class MainFrame {
        final ParameterPalette parameterPalette;

        MainFrame(final ParameterPalette parameterPalette) {
            this.parameterPalette = parameterPalette;
        }

        public ParameterPalette parameterPalette() {
            return parameterPalette;
        }
    }

    public static final class ParameterPalette {
        final ParameterPaletteView view;

        ParameterPalette(final ParameterPaletteView view) {
            this.view = view;
        }

        public ParameterPaletteView view() {
            return view;
        }
    }

    public static final class ParameterPaletteView {
        final ParameterOperation operation;

        ParameterPaletteView(final ParameterOperation operation) {
            this.operation = operation;
        }

        public ParameterOperation operation() {
            return operation;
        }
    }

    public static final class ParameterOperation {
        final ParameterSet parameterSet;
        int calls;

        ParameterOperation(final ParameterSet parameterSet) {
            this.parameterSet = parameterSet;
        }

        public void setValue(final ParameterSource source, final float value) {
            calls++;
            for (final NativeParameter parameter : parameterSet.parameters) {
                if (parameter.source == source) {
                    // Simulate ByteBuddy-instrumented native bridge around host parameter write.
                    final float effective = NativeParameterLifecycleBridge.beforeNative(parameter.id.value, value);
                    try {
                        parameter.value = Math.max(source.min, Math.min(source.max, effective));
                    } finally {
                        NativeParameterLifecycleBridge.afterNative();
                    }
                    return;
                }
            }
            throw new IllegalArgumentException("Unknown source: " + source);
        }
    }

    public static final class Id {
        final String value;

        Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
