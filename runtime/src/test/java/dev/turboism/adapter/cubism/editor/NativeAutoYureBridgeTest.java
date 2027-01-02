package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.adapter.cubism.editor.model.ModelExtensionLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAutoYureReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoYureWriteSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class NativeAutoYureBridgeTest {

    @Test
    void applyAndRemoveBindingAdmitNativeUndoInvokeCreatorAndUpdateBindings() {
        final FakeHost host = new FakeHost(List.of(-1.0F, 0.0F, 1.0F));
        final FakeWriter writer = new FakeWriter();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, resolver, (s, l) -> {});
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, runtime);

        final AutoYure autoYure = access.autoYure("model-1", host.modelSource, host.model);
        assertTrue(autoYure.bindings().isEmpty());

        final AutoYureConfig.Spec config = new AutoYureConfig.Spec(
                new YureDeformConfig.Spec(100.0F, 95.0F, 1.2F, 0.4),
                new YureDeformConfig.Spec(100.0F, 95.0F, 1.2F, 0.4),
                true,
                YureRootDirection.TOP,
                false);
        autoYure.applyBinding(
                new AutoYure.BindingSpec(new DeformerId("WarpHair"), new ParameterId("ParamHair"), config));

        assertEquals(1, writer.applyCount);
        assertEquals(1, host.creatorApplyCount);
        assertEquals(2, writer.lastEdit.undos.size(), "new extension apply must admit keyform + extension Undo");
        assertTrue(host.modelSource.updatedInstances > 0);
        final List<AutoYureBinding> afterApply = autoYure.bindings();
        assertEquals(1, afterApply.size());
        assertEquals("WarpHair", afterApply.get(0).deformerId().value());
        assertEquals("ParamHair", afterApply.get(0).parameterId().value());
        assertEquals(YureRootDirection.TOP, afterApply.get(0).config().rootDirection());

        // Second apply updates existing extension via SimpleUndo + keyform Undo
        final AutoYureConfig.Spec updated = new AutoYureConfig.Spec(
                new YureDeformConfig.Spec(80.0F, 90.0F, 1.1F, 0.5),
                new YureDeformConfig.Spec(80.0F, 90.0F, 1.1F, 0.5),
                false,
                YureRootDirection.LEFT,
                true);
        autoYure.applyBinding(
                new AutoYure.BindingSpec(new DeformerId("WarpHair"), new ParameterId("ParamHair"), updated));
        assertEquals(2, writer.applyCount);
        assertEquals(2, host.creatorApplyCount);
        assertEquals(YureRootDirection.LEFT, autoYure.bindings().get(0).config().rootDirection());
        assertTrue(autoYure.bindings().get(0).config().isFlip());

        // Remove binding clears extension and admits SimpleUndo + Undo_AddOrRemove_Extension
        autoYure.removeBinding(new DeformerId("WarpHair"), new ParameterId("ParamHair"));
        assertEquals(3, writer.applyCount);
        assertEquals(2, writer.lastEdit.undos.size());
        assertTrue(autoYure.bindings().isEmpty());
        assertTrue(host.warpSource.extensions.isEmpty());

        // Second remove is an idempotent no-op (zero additional Undo writes)
        autoYure.removeBinding(new DeformerId("WarpHair"), new ParameterId("ParamHair"));
        assertEquals(3, writer.applyCount);
    }

    @Test
    void rejectsNonWarpDeformerMissingParameterAndNonThreeKeyParameterBeforeMutating() {
        final FakeHost host = new FakeHost(List.of(-1.0F, 1.0F));
        final FakeWriter writer = new FakeWriter();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, resolver, (s, l) -> {});
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, runtime);
        final AutoYure autoYure = access.autoYure("model-1", host.modelSource, host.model);
        final AutoYureConfig.Spec config = new AutoYureConfig.Spec(
                new YureDeformConfig.Spec(100.0F, 100.0F, 1.0F, 0.5),
                new YureDeformConfig.Spec(100.0F, 100.0F, 1.0F, 0.5),
                true,
                YureRootDirection.TOP,
                false);

        assertThrows(
                IllegalArgumentException.class,
                () -> autoYure.applyBinding(
                        new AutoYure.BindingSpec(new DeformerId("RotHead"), new ParameterId("ParamHair"), config)));
        assertThrows(
                NoSuchElementException.class,
                () -> autoYure.applyBinding(
                        new AutoYure.BindingSpec(new DeformerId("MissingWarp"), new ParameterId("ParamHair"), config)));
        assertThrows(
                NoSuchElementException.class,
                () -> autoYure.applyBinding(
                        new AutoYure.BindingSpec(new DeformerId("WarpHair"), new ParameterId("MissingParam"), config)));
        assertThrows(
                IllegalArgumentException.class,
                () -> autoYure.applyBinding(
                        new AutoYure.BindingSpec(new DeformerId("WarpHair"), new ParameterId("ParamHair"), config)));

        assertEquals(0, writer.applyCount);
        assertEquals(0, host.creatorApplyCount);
        assertTrue(host.warpSource.extensions.isEmpty());
    }

    @Test
    void failsClosedWhenWriteCapabilityIsNotAuthorized() {
        final FakeHost host = new FakeHost(List.of(-1.0F, 0.0F, 1.0F));
        final FakeWriter writer = new FakeWriter();
        final VerifiedMemberResolver resolver = host.resolver(false);
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, resolver, (s, l) -> {});
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, runtime);
        final AutoYure autoYure = access.autoYure("model-1", host.modelSource, host.model);
        final AutoYureConfig.Spec config = new AutoYureConfig.Spec(
                new YureDeformConfig.Spec(100.0F, 100.0F, 1.0F, 0.5),
                new YureDeformConfig.Spec(100.0F, 100.0F, 1.0F, 0.5),
                true,
                YureRootDirection.TOP,
                false);

        assertThrows(
                UnsupportedOperationException.class,
                () -> autoYure.applyBinding(
                        new AutoYure.BindingSpec(new DeformerId("WarpHair"), new ParameterId("ParamHair"), config)));
        assertThrows(
                UnsupportedOperationException.class,
                () -> autoYure.removeBinding(new DeformerId("WarpHair"), new ParameterId("ParamHair")));
        assertEquals(0, writer.applyCount);
        assertEquals(0, host.creatorApplyCount);
    }

    @Test
    void unauthorizedAutoYureWritesRejectBeforePublishingBeforeVeto() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.autoyure.authorder");
            owner.activate();

            final AtomicInteger interceptCalls = new AtomicInteger();
            broker.subscribe(owner.key(), ModelExtensionLifecycleEvent.BeforeVeto.class, e -> {
                interceptCalls.incrementAndGet();
                e.cancel("vetoed by subscriber");
            });

            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final FakeHost host = new FakeHost(List.of(-1.0F, 0.0F, 1.0F));
            final FakeWriter writer = new FakeWriter();
            final VerifiedMemberResolver resolver = host.resolver(false);
            final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, resolver, (s, l) -> {});
            final EditorDocumentReadAccess access =
                    new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, runtime);
            access.bindModelExtensionLifecycleEvents(lifecycle);
            final AutoYure autoYure = access.autoYure("model-1", host.modelSource, host.model);
            final AutoYureConfig.Spec config = new AutoYureConfig.Spec(
                    new YureDeformConfig.Spec(100.0F, 100.0F, 1.0F, 0.5),
                    new YureDeformConfig.Spec(100.0F, 100.0F, 1.0F, 0.5),
                    true,
                    YureRootDirection.TOP,
                    false);

            final UnsupportedOperationException applyError = assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoYure.applyBinding(new AutoYure.BindingSpec(
                            new DeformerId("WarpHair"), new ParameterId("ParamHair"), config)));
            assertTrue(applyError.getMessage().contains("Auto-Yure authoring"));

            final UnsupportedOperationException removeError = assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoYure.removeBinding(new DeformerId("WarpHair"), new ParameterId("ParamHair")));
            assertTrue(removeError.getMessage().contains("Auto-Yure authoring"));

            assertEquals(
                    0, interceptCalls.get(), "Unauthorized AutoYure writes must not invoke BeforeVeto subscribers");
            assertEquals(0, writer.applyCount);
        } finally {
            scheduler.shutdown();
        }
    }

    static final class FakeWriter implements EditorAuthoringWriter {
        int applyCount;
        FakeGroupEdit lastEdit;

        @Override
        public void apply(final EditorAuthoringWrite write) {
            applyCount++;
            lastEdit = new FakeGroupEdit();
            final var contribution = write.contribution(() -> true);
            contribution.undoAdmission().admit(lastEdit, write.label());
            contribution.mutation().run();
            assertTrue(contribution.applied().getAsBoolean(), "postcondition must hold after mutation");
            contribution.afterCommit().run();
        }
    }

    public static final class FakeGroupEdit {
        final List<Object> undos = new ArrayList<>();

        public boolean add(final Object undo, final boolean flag) {
            undos.add(undo);
            return true;
        }
    }

    public interface FakeUndoListener {
        void onUndo();
    }

    public static final class FakeUndo {
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public FakeUndo(final String label, final Object target, final Object unused) {}

        public FakeUndo(final FakeWarpSource source, final FakeExtension ext, final int idx, final boolean add) {}

        public boolean addListener(final FakeUndoListener listener) {
            listeners.add(listener);
            return true;
        }
    }

    public static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }

    public static final class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getGuidString() {
            return value;
        }
    }

    public static final class FakeHandler {
        public FakeUndo createKeyformUndo(final String label) {
            return new FakeUndo(label, this, null);
        }
    }

    public static class FakeDeformerSource {
        final FakeId id;
        final List<Object> extensions = new ArrayList<>();
        final FakeHandler handler = new FakeHandler();

        FakeDeformerSource(final String id) {
            this.id = new FakeId(id);
        }

        public FakeId getId() {
            return id;
        }

        public List<Object> getExtensions() {
            return extensions;
        }

        public void addExtension(final Object ext) {
            extensions.add(ext);
        }

        public void removeExtension(final Object ext) {
            extensions.remove(ext);
        }

        public FakeHandler getHandler() {
            return handler;
        }
    }

    public static final class FakeWarpSource extends FakeDeformerSource {
        FakeWarpSource(final String id) {
            super(id);
        }
    }

    public static class FakeDeformer {
        final FakeDeformerSource source;

        FakeDeformer(final FakeDeformerSource source) {
            this.source = source;
        }

        public FakeDeformerSource getSource() {
            return source;
        }
    }

    public static final class FakeWarp extends FakeDeformer {
        FakeWarp(final FakeWarpSource source) {
            super(source);
        }
    }

    public static final class FakeParamSource {
        final FakeGuid guid;

        FakeParamSource(final String guid) {
            this.guid = new FakeGuid(guid);
        }

        public FakeGuid getGuid() {
            return guid;
        }
    }

    public static final class FakeParam {
        final FakeId id;
        final FakeParamSource source;

        FakeParam(final String id, final String guid) {
            this.id = new FakeId(id);
            this.source = new FakeParamSource(guid);
        }

        public FakeId getId() {
            return id;
        }

        public FakeParamSource getSource() {
            return source;
        }
    }

    public static final class FakeParamSet {
        final List<FakeParam> params;

        FakeParamSet(final List<FakeParam> params) {
            this.params = params;
        }

        public List<FakeParam> getParameters() {
            return params;
        }
    }

    public static final class FakeModelSource {
        final List<FakeDeformerSource> deformers;
        int updatedInstances;

        FakeModelSource(final List<FakeDeformerSource> deformers) {
            this.deformers = deformers;
        }

        public List<FakeDeformerSource> getAllDeformers() {
            return deformers;
        }

        public void updateInstances() {
            updatedInstances++;
        }
    }

    public static final class FakeModel {
        final List<FakeDeformer> deformers;
        final FakeParamSet paramSet;

        FakeModel(final List<FakeDeformer> deformers, final FakeParamSet paramSet) {
            this.deformers = deformers;
            this.paramSet = paramSet;
        }

        public List<FakeDeformer> getAllDeformers() {
            return deformers;
        }

        public FakeParamSet getParameterSet() {
            return paramSet;
        }
    }

    public static final class FakeDeformConfig {
        final float sx;
        final float sy;
        final float expand;
        final double decay;

        public FakeDeformConfig(final float sx, final float sy, final float expand, final double decay) {
            this.sx = sx;
            this.sy = sy;
            this.expand = expand;
            this.decay = decay;
        }

        public float scaleX() {
            return sx;
        }

        public float scaleY() {
            return sy;
        }

        public float expandScale() {
            return expand;
        }

        public double decayLevel() {
            return decay;
        }
    }

    public enum FakeRootDirection {
        TOP,
        RIGHT,
        BOTTOM,
        LEFT
    }

    public static final class FakeAutoYureConfig {
        final FakeDeformConfig left;
        final FakeDeformConfig right;
        final boolean sync;
        final FakeRootDirection root;
        final boolean flip;

        public FakeAutoYureConfig(
                final FakeDeformConfig left,
                final FakeDeformConfig right,
                final boolean sync,
                final FakeRootDirection root,
                final boolean flip) {
            this.left = left;
            this.right = right;
            this.sync = sync;
            this.root = root;
            this.flip = flip;
        }

        public FakeDeformConfig left() {
            return left;
        }

        public FakeDeformConfig right() {
            return right;
        }

        public boolean sync() {
            return sync;
        }

        public FakeRootDirection root() {
            return root;
        }

        public boolean flip() {
            return flip;
        }
    }

    public static final class FakeExtension {
        final Map<FakeGuid, FakeAutoYureConfig> map = new LinkedHashMap<>();

        public FakeExtension(final FakeWarpSource owner) {}

        public Map<FakeGuid, FakeAutoYureConfig> getParamToConfigMap() {
            return map;
        }

        public void addConfig(final FakeGuid guid, final FakeAutoYureConfig cfg) {
            map.put(guid, cfg);
        }

        public void removeConfig(final FakeGuid guid) {
            map.remove(guid);
        }
    }

    public static final class FakeCompletePack {}

    public static final class FakeEditMode {}

    public static final class FakeView {
        final FakeCompletePack pack = new FakeCompletePack();

        public FakeCompletePack getCompletePack() {
            return pack;
        }
    }

    public static final class FakeDoc {
        final FakeEditMode editMode = new FakeEditMode();
        final FakeView view = new FakeView();

        public FakeEditMode getEditMode() {
            return editMode;
        }

        public FakeView getLastActiveView() {
            return view;
        }
    }

    public static final class FakeApp {
        static FakeApp INSTANCE;
        final FakeDoc doc = new FakeDoc();

        public static FakeApp getInstance() {
            return INSTANCE;
        }

        public FakeDoc getCurrentDocument() {
            return doc;
        }
    }

    public static final class FakeCreator {
        static FakeHost CURRENT_HOST;

        public FakeCreator(final FakeCompletePack pack, final FakeModel model, final FakeEditMode editMode) {}

        public List<Float> keyValues(final FakeWarpSource source, final FakeParamSource param) {
            return CURRENT_HOST.keyValues;
        }

        public void apply(final FakeWarp warp, final FakeParam param, final FakeAutoYureConfig config) {
            CURRENT_HOST.creatorApplyCount++;
        }
    }

    static final class FakeHost {
        final FakeWarpSource warpSource = new FakeWarpSource("WarpHair");
        final FakeDeformerSource rotSource = new FakeDeformerSource("RotHead");
        final FakeWarp warp = new FakeWarp(warpSource);
        final FakeDeformer rot = new FakeDeformer(rotSource);
        final FakeParam param = new FakeParam("ParamHair", "guid:ParamHair");
        final FakeModelSource modelSource = new FakeModelSource(List.of(warpSource, rotSource));
        final FakeModel model = new FakeModel(List.of(warp, rot), new FakeParamSet(List.of(param)));
        final List<Float> keyValues;
        int creatorApplyCount;

        FakeHost(final List<Float> keyValues) {
            this.keyValues = keyValues;
            FakeApp.INSTANCE = new FakeApp();
            FakeCreator.CURRENT_HOST = this;
        }

        private static StaticSelector ctor(final String alias, final Class<?> owner, final String desc) {
            return StaticSelector.constructor(alias, internal(owner), desc, StaticSelector.ACCESS_PUBLIC);
        }

        private static StaticSelector staticField(
                final String alias, final Class<?> owner, final String name, final String desc) {
            return StaticSelector.field(
                    alias, internal(owner), name, desc, StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC);
        }

        VerifiedMemberResolver resolver(final boolean authorizeWrite) {
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(
                            "cubism.editor-model.app-controller.instance",
                            internal(FakeApp.class),
                            "getInstance",
                            "()L" + internal(FakeApp.class) + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    method(
                            "cubism.editor-model.app-controller.current-document",
                            FakeApp.class,
                            "getCurrentDocument",
                            "()L" + internal(FakeDoc.class) + ";"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.modeling-document.class", internal(FakeDoc.class)),
                    method(
                            "cubism.editor-model.modeling-document.edit-mode",
                            FakeDoc.class,
                            "getEditMode",
                            "()L" + internal(FakeEditMode.class) + ";"),
                    method(
                            "cubism.editor-model.modeling-document.last-active-view",
                            FakeDoc.class,
                            "getLastActiveView",
                            "()L" + internal(FakeView.class) + ";"),
                    method(
                            "cubism.editor-model.view.complete-pack",
                            FakeView.class,
                            "getCompletePack",
                            "()L" + internal(FakeCompletePack.class) + ";"),
                    method(
                            "cubism.editor-model.model.all-deformers",
                            FakeModel.class,
                            "getAllDeformers",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.model-source.all-deformers",
                            FakeModelSource.class,
                            "getAllDeformers",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.model-source.update-instances",
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    StaticSelector.classSelector("cubism.editor-model.warp.class", internal(FakeWarp.class)),
                    method(
                            "cubism.editor-model.deformer.source",
                            FakeDeformer.class,
                            "getSource",
                            "()L" + internal(FakeDeformerSource.class) + ";"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.warp-source.class", internal(FakeWarpSource.class)),
                    method(
                            "cubism.editor-model.model.parameter-set",
                            FakeModel.class,
                            "getParameterSet",
                            "()L" + internal(FakeParamSet.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParamSet.class,
                            "getParameters",
                            "()Ljava/util/List;"),
                    StaticSelector.classSelector("cubism.editor-model.parameter.class", internal(FakeParam.class)),
                    method(
                            "cubism.editor-model.parameter.source",
                            FakeParam.class,
                            "getSource",
                            "()L" + internal(FakeParamSource.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-source.guid",
                            FakeParamSource.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";"),
                    method(
                            "cubism.editor-model.parameter.id",
                            FakeParam.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.id",
                            FakeDeformerSource.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";"),
                    method("cubism.editor-model.id.value", FakeId.class, "getIdString", "()Ljava/lang/String;"),
                    method("cubism.editor-model.guid.value", FakeGuid.class, "getGuidString", "()Ljava/lang/String;"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.extensions",
                            FakeDeformerSource.class,
                            "getExtensions",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.add-extension",
                            FakeDeformerSource.class,
                            "addExtension",
                            "(Ljava/lang/Object;)V"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.remove-extension",
                            FakeDeformerSource.class,
                            "removeExtension",
                            "(Ljava/lang/Object;)V"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.handler",
                            FakeDeformerSource.class,
                            "getHandler",
                            "()L" + internal(FakeHandler.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                            FakeHandler.class,
                            "createKeyformUndo",
                            "(Ljava/lang/String;)L" + internal(FakeUndo.class) + ";"),
                    ctor(
                            "cubism.editor-model.undo-add-remove-extension.create",
                            FakeUndo.class,
                            "(L" + internal(FakeWarpSource.class) + ";L" + internal(FakeExtension.class) + ";IZ)V"),
                    ctor(
                            "cubism.editor-model.simple-undo.create",
                            FakeUndo.class,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"),
                    method("cubism.editor-model.undo.add", FakeGroupEdit.class, "add", "(Ljava/lang/Object;Z)Z"),
                    method(
                            "cubism.editor-model.undo.add-listener",
                            FakeUndo.class,
                            "addListener",
                            "(L" + internal(FakeUndoListener.class) + ";)Z"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.auto-yure-config-extension.class", internal(FakeExtension.class)),
                    ctor(
                            "cubism.editor-model.auto-yure-config-extension.create",
                            FakeExtension.class,
                            "(L" + internal(FakeWarpSource.class) + ";)V"),
                    method(
                            "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
                            FakeExtension.class,
                            "getParamToConfigMap",
                            "()Ljava/util/Map;"),
                    method(
                            "cubism.editor-model.auto-yure-config-extension.add-config",
                            FakeExtension.class,
                            "addConfig",
                            "(L" + internal(FakeGuid.class) + ";L" + internal(FakeAutoYureConfig.class) + ";)V"),
                    method(
                            "cubism.editor-model.auto-yure-config-extension.remove-config",
                            FakeExtension.class,
                            "removeConfig",
                            "(L" + internal(FakeGuid.class) + ";)V"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.auto-yure-config.class", internal(FakeAutoYureConfig.class)),
                    ctor(
                            "cubism.editor-model.auto-yure-config.create",
                            FakeAutoYureConfig.class,
                            "(L" + internal(FakeDeformConfig.class) + ";L" + internal(FakeDeformConfig.class) + ";ZL"
                                    + internal(FakeRootDirection.class) + ";Z)V"),
                    method(
                            "cubism.editor-model.auto-yure-config.left",
                            FakeAutoYureConfig.class,
                            "left",
                            "()L" + internal(FakeDeformConfig.class) + ";"),
                    method(
                            "cubism.editor-model.auto-yure-config.right",
                            FakeAutoYureConfig.class,
                            "right",
                            "()L" + internal(FakeDeformConfig.class) + ";"),
                    method(
                            "cubism.editor-model.auto-yure-config.sync-left-right",
                            FakeAutoYureConfig.class,
                            "sync",
                            "()Z"),
                    method(
                            "cubism.editor-model.auto-yure-config.root-direction",
                            FakeAutoYureConfig.class,
                            "root",
                            "()L" + internal(FakeRootDirection.class) + ";"),
                    method("cubism.editor-model.auto-yure-config.flip", FakeAutoYureConfig.class, "flip", "()Z"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.auto-yure-config-root-direction.class",
                            internal(FakeRootDirection.class)),
                    staticField(
                            "cubism.editor-model.auto-yure-config-root-direction.top",
                            FakeRootDirection.class,
                            "TOP",
                            "L" + internal(FakeRootDirection.class) + ";"),
                    staticField(
                            "cubism.editor-model.auto-yure-config-root-direction.right",
                            FakeRootDirection.class,
                            "RIGHT",
                            "L" + internal(FakeRootDirection.class) + ";"),
                    staticField(
                            "cubism.editor-model.auto-yure-config-root-direction.bottom",
                            FakeRootDirection.class,
                            "BOTTOM",
                            "L" + internal(FakeRootDirection.class) + ";"),
                    staticField(
                            "cubism.editor-model.auto-yure-config-root-direction.left",
                            FakeRootDirection.class,
                            "LEFT",
                            "L" + internal(FakeRootDirection.class) + ";"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.yure-deform-config.class", internal(FakeDeformConfig.class)),
                    ctor("cubism.editor-model.yure-deform-config.create", FakeDeformConfig.class, "(FFFD)V"),
                    method(
                            "cubism.editor-model.yure-deform-config.scale-percent-x",
                            FakeDeformConfig.class,
                            "scaleX",
                            "()F"),
                    method(
                            "cubism.editor-model.yure-deform-config.scale-percent-y",
                            FakeDeformConfig.class,
                            "scaleY",
                            "()F"),
                    method(
                            "cubism.editor-model.yure-deform-config.expand-scale",
                            FakeDeformConfig.class,
                            "expandScale",
                            "()F"),
                    method(
                            "cubism.editor-model.yure-deform-config.decay-level",
                            FakeDeformConfig.class,
                            "decayLevel",
                            "()D"),
                    ctor(
                            "cubism.editor-model.auto-yure-creator.create",
                            FakeCreator.class,
                            "(L" + internal(FakeCompletePack.class) + ";L" + internal(FakeModel.class) + ";L"
                                    + internal(FakeEditMode.class) + ";)V"),
                    method(
                            "cubism.editor-model.auto-yure-creator.apply",
                            FakeCreator.class,
                            "apply",
                            "(L" + internal(FakeWarp.class) + ";L" + internal(FakeParam.class) + ";L"
                                    + internal(FakeAutoYureConfig.class) + ";)V"),
                    method(
                            "cubism.editor-model.auto-yure-creator.key-values",
                            FakeCreator.class,
                            "keyValues",
                            "(L" + internal(FakeWarpSource.class) + ";L" + internal(FakeParamSource.class)
                                    + ";)Ljava/util/List;"));
            final Set<String> capabilities = authorizeWrite
                    ? Set.of(
                            EditorAutoYureReadSelectorContract.CAPABILITY_ID,
                            EditorAutoYureWriteSelectorContract.CAPABILITY_ID)
                    : Set.of(EditorAutoYureReadSelectorContract.CAPABILITY_ID);
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorAutoYureReadSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    selectors,
                    NativeAutoYureBridgeTest.class.getClassLoader());
        }
    }
}
