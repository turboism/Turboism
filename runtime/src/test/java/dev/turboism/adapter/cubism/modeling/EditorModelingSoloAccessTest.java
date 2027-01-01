package dev.turboism.adapter.cubism.modeling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.ModelingSoloVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class EditorModelingSoloAccessTest {

    @AfterEach
    void resetFakeHost() {
        FakeAppController.currentInstance = null;
    }

    @Test
    void updateSuppressesSynchronousReentrancyAndEmitsSingleAtomicEvent() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentInstance = new FakeAppController(view);
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();

        try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(createResolver("5.3.05"), events::add)) {
            view.hookHandler = access;

            final ModelingSoloState updated = access.update(new ModelingSoloUpdateRequest(
                    Optional.of(true),
                    Optional.of(List.of("ObjB", "ObjA")),
                    Optional.of(new Color(0.25f, 0.5f, 0.75f, 0.9f)),
                    Optional.of(false),
                    Optional.of(false)));

            assertEquals(1, events.size(), "Multi-field update() must emit exactly one atomic event");
            final ModelingSoloStateChangedEvent event = events.get(0);
            assertFalse(event.previousState().active());
            assertEquals(List.of(), event.previousState().targetObjectIds());
            assertEquals(
                    new Color(0.0f, 0.0f, 0.0f, 0.5f), event.previousState().maskColorRgba());
            assertEquals(Optional.of(true), event.previousState().applyOpacity());
            assertEquals(Optional.of(true), event.previousState().applyColor());

            assertEquals(updated, event.currentState());
            assertTrue(event.currentState().active());
            assertEquals(List.of("ObjA", "ObjB"), event.currentState().targetObjectIds());
            assertEquals(
                    new Color(0.25f, 0.5f, 0.75f, 0.9f), event.currentState().maskColorRgba());
            assertEquals(Optional.of(false), event.currentState().applyOpacity());
            assertEquals(Optional.of(false), event.currentState().applyColor());
        }
    }

    @Test
    void firstNativeToggleWithoutPriorReadEmitsEventViaEntryBaselineProbe() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentInstance = new FakeAppController(view);
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();

        try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(createResolver("5.3.05"), events::add)) {
            view.hookHandler = access;

            // Never called state() or update() before native toggle.
            view.setSolo(true);
            view.updateSoloState();

            assertEquals(1, events.size(), "First native solo toggle must not be dropped");
            assertFalse(events.get(0).previousState().active());
            assertTrue(events.get(0).currentState().active());
        }
    }

    @Test
    void firstNativeMaskColorAndDisplayControlChangesWithoutPriorReadEmitEvents() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentInstance = new FakeAppController(view);
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();

        try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(createResolver("5.3.05"), events::add)) {
            view.hookHandler = access;

            // First native change is mask color, without any prior read.
            view.setSoloMaskColor(new FakeColor(1.0f, 0.25f, 0.5f, 0.75f));
            assertEquals(1, events.size(), "First native setSoloMaskColor must emit an event");
            assertEquals(
                    new Color(0.0f, 0.0f, 0.0f, 0.5f),
                    events.get(0).previousState().maskColorRgba());
            assertEquals(
                    new Color(1.0f, 0.25f, 0.5f, 0.75f),
                    events.get(0).currentState().maskColorRgba());

            // Native 5.3.00+ display-control toggles.
            view.setEnableApplyOpacityForSolo(false);
            assertEquals(2, events.size());
            assertEquals(Optional.of(true), events.get(1).previousState().applyOpacity());
            assertEquals(Optional.of(false), events.get(1).currentState().applyOpacity());

            view.setEnableApplyColorForSolo(false);
            assertEquals(3, events.size());
            assertEquals(Optional.of(true), events.get(2).previousState().applyColor());
            assertEquals(Optional.of(false), events.get(2).currentState().applyColor());
        }
    }

    @Test
    void identicalNativeWritesDoNotEmitDuplicateEvents() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentInstance = new FakeAppController(view);
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();

        try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(createResolver("5.3.05"), events::add)) {
            view.hookHandler = access;

            // Writing identical values should not emit events.
            view.setSolo(false);
            view.updateSoloState();
            view.setSoloMaskColor(new FakeColor(0.0f, 0.0f, 0.0f, 0.5f));
            view.setEnableApplyOpacityForSolo(true);
            view.setEnableApplyColorForSolo(true);

            assertEquals(0, events.size(), "Identical native writes must not emit change events");
        }
    }

    @Test
    void exceptionDuringUpdateRestoresInHookAndEvictsStaleBaseline() {
        final FakeModelingView view = new FakeModelingView();
        view.failOnSetApplyColor = true;
        FakeAppController.currentInstance = new FakeAppController(view);
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();

        try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(createResolver("5.3.05"), events::add)) {
            view.hookHandler = access;

            assertThrows(
                    VerifiedAccessException.class,
                    () -> access.update(new ModelingSoloUpdateRequest(
                            Optional.of(true),
                            Optional.empty(),
                            Optional.of(new Color(0.2f, 0.4f, 0.6f, 0.8f)),
                            Optional.empty(),
                            Optional.of(false))));
            assertEquals(0, events.size(), "Failed update() must not emit events");

            // Subsequent native change must NOT be blocked by a leaked IN_HOOK flag, and its
            // previous snapshot must reflect the partially mutated host state rather than stale cache.
            view.failOnSetApplyColor = false;
            view.setSoloMaskColor(new FakeColor(0.9f, 0.8f, 0.7f, 1.0f));

            assertEquals(1, events.size(), "Native hook must work after failed update()");
            assertTrue(events.get(0).previousState().active(), "Evicted cache must re-read real host state");
            assertEquals(
                    new Color(0.2f, 0.4f, 0.6f, 0.8f),
                    events.get(0).previousState().maskColorRgba());
            assertEquals(
                    new Color(0.9f, 0.8f, 0.7f, 1.0f),
                    events.get(0).currentState().maskColorRgba());
        }
    }

    @Test
    void coordinatorConnectObservesActiveViewBaselineAndFailsOpenWithoutActiveView() {
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Registration sub = broker.subscribeInternal(
                broker.pluginOwner("test.solo"),
                ModelingSoloStateChangedEvent.class,
                EventPriority.NORMAL,
                events::add);
        try (ModelingSoloCoordinator coordinator = new ModelingSoloCoordinator()) {
            coordinator.attachEventBroker(broker);

            // Startup with no active view must fail-open cleanly.
            FakeAppController.currentInstance = new FakeAppController(null);
            coordinator.connect(createResolver("5.3.05"));
            flushEdt();
            assertEquals(0, events.size());

            // Connecting when a modeling view is already active must observe its baseline on EDT.
            final FakeModelingView view = new FakeModelingView();
            FakeAppController.currentInstance = new FakeAppController(view);
            coordinator.connect(createResolver("5.3.05"));
            flushEdt();

            // Mutate host field directly and invoke ONLY the exit hook (no entry probe) to prove
            // connect() captured the baseline.
            view.solo = true;
            coordinator.onSoloStateUpdated(view);

            assertEquals(1, events.size(), "connect() must capture active view baseline asynchronously on EDT");
            assertFalse(events.get(0).previousState().active());
            assertTrue(events.get(0).currentState().active());
        } finally {
            sub.close();
        }
    }

    @Test
    void modelingToolCoordinatorViewChangedTriggersSoloBaselineObservation() {
        final List<ModelingSoloStateChangedEvent> events = new ArrayList<>();
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Registration sub = broker.subscribeInternal(
                broker.pluginOwner("test.solo.view"),
                ModelingSoloStateChangedEvent.class,
                EventPriority.NORMAL,
                events::add);
        final Object bridgeOwner = new Object();
        try (ModelingSoloCoordinator soloCoordinator = new ModelingSoloCoordinator();
                ModelingToolCoordinator toolCoordinator = new ModelingToolCoordinator()) {
            soloCoordinator.attachEventBroker(broker);
            toolCoordinator.setViewActivatedObserver(soloCoordinator::onViewActivated);
            NativeModelingToolBridge.install(bridgeOwner, toolCoordinator);

            // Connect with no active view initially.
            final FakeAppController app = new FakeAppController(null);
            FakeAppController.currentInstance = app;
            soloCoordinator.connect(createResolver("5.3.05"));
            flushEdt();

            // Non-modeling view and null view must be ignored safely.
            NativeModelingToolBridge.afterViewChanged(app, null);
            NativeModelingToolBridge.afterViewChanged(app, "not-a-modeling-view");
            flushEdt();

            // Switching to a modeling view captures its baseline.
            final FakeModelingView activatedView = new FakeModelingView();
            app.currentView = activatedView;
            NativeModelingToolBridge.afterViewChanged(app, activatedView);
            flushEdt();

            // Direct exit hook without entry probe must now emit against the view-switch baseline.
            activatedView.solo = true;
            soloCoordinator.onSoloStateUpdated(activatedView);

            assertEquals(1, events.size(), "afterViewChanged must capture baseline for newly activated modeling view");
            assertFalse(events.get(0).previousState().active());
            assertTrue(events.get(0).currentState().active());
        } finally {
            NativeModelingToolBridge.uninstall(bridgeOwner);
            sub.close();
        }
    }

    @Test
    void hookTransformerWeavesEntryAndExitProbesAndFailsClosedOnMissingMethod() throws Exception {
        final String owner = "dev/turboism/adapter/cubism/modeling/SyntheticSoloView";
        final String colorDesc = "(Ljava/lang/Object;)V";
        final byte[] completeBytes = generateSyntheticViewClass(owner, true, true);
        final byte[] missingMaskColorBytes = generateSyntheticViewClass(owner, false, true);

        final ClassLoader loader = new ByteArrayClassLoader(getClass().getClassLoader());
        final StaticSelector updateSel = methodSelector("u", owner, "updateSoloState", "()V");
        final StaticSelector setSoloSel = methodSelector("s", owner, "setSolo", "(Z)V");
        final StaticSelector setMaskColorSel = methodSelector("m", owner, "setSoloMaskColor", colorDesc);
        final StaticSelector setOpacitySel = methodSelector("o", owner, "setEnableApplyOpacityForSolo", "(Z)V");
        final StaticSelector setColorSel = methodSelector("c", owner, "setEnableApplyColorForSolo", "(Z)V");

        final ModelingSoloHookTransformer transformer = new ModelingSoloHookTransformer(
                loader, updateSel, setSoloSel, setMaskColorSel, setOpacitySel, setColorSel);

        assertNull(
                transformer.transform(null, loader, owner, null, null, missingMaskColorBytes),
                "Transformer must fail closed when setSoloMaskColor is absent");

        final byte[] wovenBytes = transformer.transform(null, loader, owner, null, null, completeBytes);
        assertNotNull(wovenBytes, "Transformer must weave complete synthetic modeling view");

        final Class<?> wovenClass = ((ByteArrayClassLoader) loader).define(owner.replace('/', '.'), wovenBytes);
        final Object instance = wovenClass.getDeclaredConstructor().newInstance();
        final List<String> calls = new ArrayList<>();
        final Registration bridgeReg = NativeModelingSoloBridge.install(new NativeModelingSoloBridge.Handler() {
            @Override
            public void onBeforeSoloStateUpdate(final Object modelingView) {
                calls.add("before:" + (modelingView == instance));
            }

            @Override
            public void onSoloStateUpdated(final Object modelingView) {
                calls.add("after:" + (modelingView == instance));
            }
        });
        try {
            wovenClass.getMethod("setSolo", boolean.class).invoke(instance, true);
            assertEquals(List.of("before:true"), calls);
            calls.clear();

            wovenClass.getMethod("updateSoloState").invoke(instance);
            assertEquals(List.of("after:true"), calls);
            calls.clear();

            wovenClass.getMethod("setSoloMaskColor", Object.class).invoke(instance, new Object());
            assertEquals(List.of("before:true", "after:true"), calls);
            calls.clear();

            wovenClass.getMethod("setEnableApplyOpacityForSolo", boolean.class).invoke(instance, false);
            assertEquals(List.of("before:true", "after:true"), calls);
            calls.clear();

            wovenClass.getMethod("setEnableApplyColorForSolo", boolean.class).invoke(instance, false);
            assertEquals(List.of("before:true", "after:true"), calls);
        } finally {
            bridgeReg.close();
        }
    }

    private static void flushEdt() {
        EdtDispatch.call("test.flushEdt", () -> null);
    }

    static VerifiedMemberResolver createResolver(final String version) {
        final String appOwner = internalName(FakeAppController.class);
        final String viewOwner = internalName(FakeModelingView.class);
        final String modelOwner = internalName(FakeModel.class);
        final String objOwner = internalName(FakeControllable.class);
        final String srcOwner = internalName(FakeSource.class);
        final String idOwner = internalName(FakeId.class);
        final String colorOwner = internalName(FakeColor.class);

        final List<StaticSelector> selectors = List.of(
                new StaticSelector(
                        "cubism.modeling-solo.app-controller.instance",
                        "cubism.modeling-solo.app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        appOwner,
                        "getInstance",
                        "()L" + appOwner + ";",
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        0),
                methodSelector(
                        "cubism.modeling-solo.app-controller.current-view",
                        appOwner,
                        "getCurrentView",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.modeling-solo.modeling-view.class", viewOwner),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.get-model",
                        viewOwner,
                        "getModel",
                        "()L" + modelOwner + ";"),
                methodSelector("cubism.modeling-solo.modeling-view.is-solo", viewOwner, "isSolo", "()Z"),
                methodSelector("cubism.modeling-solo.modeling-view.set-solo", viewOwner, "setSolo", "(Z)V"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.get-solo-mask-color",
                        viewOwner,
                        "getSoloMaskColor",
                        "()L" + colorOwner + ";"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.set-solo-mask-color",
                        viewOwner,
                        "setSoloMaskColor",
                        "(L" + colorOwner + ";)V"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.get-solo-target-objects",
                        viewOwner,
                        "getSoloTargetObjects",
                        "()Ljava/util/HashSet;"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.update-solo-state", viewOwner, "updateSoloState", "()V"),
                methodSelector(
                        "cubism.modeling-solo.model.get-all-objects",
                        modelOwner,
                        "getAllObjects",
                        "()Ljava/util/List;"),
                methodSelector("cubism.modeling-solo.controllable.get-id", objOwner, "getId", "()L" + idOwner + ";"),
                methodSelector(
                        "cubism.modeling-solo.controllable.get-source", objOwner, "getSource", "()L" + srcOwner + ";"),
                methodSelector(
                        "cubism.modeling-solo.controllable-source.get-temporary-lock-for-solo",
                        srcOwner,
                        "getTemporaryLockForSolo",
                        "()Z"),
                methodSelector(
                        "cubism.modeling-solo.controllable-source.set-temporary-lock-for-solo",
                        srcOwner,
                        "setTemporaryLockForSolo",
                        "(Z)V"),
                methodSelector("cubism.modeling-solo.id.get-id-string", idOwner, "getIdString", "()Ljava/lang/String;"),
                new StaticSelector(
                        "cubism.modeling-solo.color.ctor-rgba",
                        "cubism.modeling-solo.color.ctor-rgba",
                        StaticSelector.Kind.CONSTRUCTOR,
                        colorOwner,
                        "<init>",
                        "(FFFF)V",
                        Opcodes.ACC_PUBLIC,
                        0),
                methodSelector("cubism.modeling-solo.color.get-red", colorOwner, "getRed", "()F"),
                methodSelector("cubism.modeling-solo.color.get-green", colorOwner, "getGreen", "()F"),
                methodSelector("cubism.modeling-solo.color.get-blue", colorOwner, "getBlue", "()F"),
                methodSelector("cubism.modeling-solo.color.get-alpha", colorOwner, "getAlpha", "()F"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.get-enable-apply-opacity",
                        viewOwner,
                        "getEnableApplyOpacityForSolo",
                        "()Z"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.set-enable-apply-opacity",
                        viewOwner,
                        "setEnableApplyOpacityForSolo",
                        "(Z)V"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.get-enable-apply-color",
                        viewOwner,
                        "getEnableApplyColorForSolo",
                        "()Z"),
                methodSelector(
                        "cubism.modeling-solo.modeling-view.set-enable-apply-color",
                        viewOwner,
                        "setEnableApplyColorForSolo",
                        "(Z)V"));

        final Set<String> capabilities = new HashSet<>(ModelingSoloVerificationManifest.CORE_CAPABILITY_IDS);
        capabilities.add(ModelingSoloVerificationManifest.DISPLAY_CONTROLS_CAPABILITY_ID);

        return TestVerifiedResolvers.create(
                version,
                ModelingSoloVerificationManifest.ADAPTER_SLICE_ID,
                capabilities,
                selectors,
                EditorModelingSoloAccessTest.class.getClassLoader());
    }

    private static StaticSelector methodSelector(
            final String alias, final String owner, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.METHOD,
                owner,
                name,
                descriptor,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                Opcodes.ACC_STATIC);
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static byte[] generateSyntheticViewClass(
            final String owner, final boolean includeMaskColor, final boolean includeDisplayControls) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);

        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        emitEmptyFinalMethod(cw, "updateSoloState", "()V");
        emitEmptyFinalMethod(cw, "setSolo", "(Z)V");
        if (includeMaskColor) {
            emitEmptyFinalMethod(cw, "setSoloMaskColor", "(Ljava/lang/Object;)V");
        }
        if (includeDisplayControls) {
            emitEmptyFinalMethod(cw, "setEnableApplyOpacityForSolo", "(Z)V");
            emitEmptyFinalMethod(cw, "setEnableApplyColorForSolo", "(Z)V");
        }

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitEmptyFinalMethod(final ClassWriter cw, final String name, final String descriptor) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, name, descriptor, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        private ByteArrayClassLoader(final ClassLoader parent) {
            super(parent);
        }

        private Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }

    public static final class FakeAppController {
        static volatile FakeAppController currentInstance;
        Object currentView;

        FakeAppController(final Object currentView) {
            this.currentView = currentView;
        }

        public static FakeAppController getInstance() {
            return currentInstance;
        }

        public final Object getCurrentView() {
            return currentView;
        }
    }

    public static final class FakeModelingView {
        final FakeModel model = new FakeModel(List.of(new FakeControllable("ObjA"), new FakeControllable("ObjB")));
        final HashSet<Object> targets = new HashSet<>();
        boolean solo;
        FakeColor maskColor = new FakeColor(0.0f, 0.0f, 0.0f, 0.5f);
        boolean applyOpacity = true;
        boolean applyColor = true;
        boolean failOnSetApplyColor;
        NativeModelingSoloBridge.Handler hookHandler;

        public final FakeModel getModel() {
            return model;
        }

        public final boolean isSolo() {
            return solo;
        }

        public final void setSolo(final boolean value) {
            if (hookHandler != null) {
                hookHandler.onBeforeSoloStateUpdate(this);
            }
            this.solo = value;
        }

        public final FakeColor getSoloMaskColor() {
            return maskColor;
        }

        public final void setSoloMaskColor(final FakeColor value) {
            if (hookHandler != null) {
                hookHandler.onBeforeSoloStateUpdate(this);
            }
            this.maskColor = value;
            if (hookHandler != null) {
                hookHandler.onSoloStateUpdated(this);
            }
        }

        public final HashSet<Object> getSoloTargetObjects() {
            return targets;
        }

        public final void updateSoloState() {
            if (hookHandler != null) {
                hookHandler.onSoloStateUpdated(this);
            }
        }

        public final boolean getEnableApplyOpacityForSolo() {
            return applyOpacity;
        }

        public final void setEnableApplyOpacityForSolo(final boolean value) {
            if (hookHandler != null) {
                hookHandler.onBeforeSoloStateUpdate(this);
            }
            this.applyOpacity = value;
            if (hookHandler != null) {
                hookHandler.onSoloStateUpdated(this);
            }
        }

        public final boolean getEnableApplyColorForSolo() {
            return applyColor;
        }

        public final void setEnableApplyColorForSolo(final boolean value) {
            if (hookHandler != null) {
                hookHandler.onBeforeSoloStateUpdate(this);
            }
            if (failOnSetApplyColor) {
                throw new IllegalStateException("Simulated host failure in setEnableApplyColorForSolo");
            }
            this.applyColor = value;
            if (hookHandler != null) {
                hookHandler.onSoloStateUpdated(this);
            }
        }
    }

    public static final class FakeModel {
        private final List<Object> objects;

        FakeModel(final List<Object> objects) {
            this.objects = objects;
        }

        public final List<Object> getAllObjects() {
            return objects;
        }
    }

    public static final class FakeControllable {
        private final FakeId id;
        private final FakeSource source = new FakeSource();

        FakeControllable(final String idString) {
            this.id = new FakeId(idString);
        }

        public final FakeId getId() {
            return id;
        }

        public final FakeSource getSource() {
            return source;
        }
    }

    public static final class FakeSource {
        private boolean temporaryLock;

        public final boolean getTemporaryLockForSolo() {
            return temporaryLock;
        }

        public final void setTemporaryLockForSolo(final boolean value) {
            this.temporaryLock = value;
        }
    }

    public static final class FakeId {
        private final String idString;

        FakeId(final String idString) {
            this.idString = idString;
        }

        public final String getIdString() {
            return idString;
        }
    }

    public static final class FakeColor {
        private final float r;
        private final float g;
        private final float b;
        private final float a;

        public FakeColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public final float getRed() {
            return r;
        }

        public final float getGreen() {
            return g;
        }

        public final float getBlue() {
            return b;
        }

        public final float getAlpha() {
            return a;
        }
    }
}
