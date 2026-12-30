package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.adapter.host.animation.SessionAnimationAttribute;
import dev.turboism.adapter.host.animation.SessionAnimationLease;
import dev.turboism.adapter.host.animation.SessionAnimationParameterGroup;
import dev.turboism.adapter.host.animation.SessionAnimationTrack;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SessionAnimationCoverageTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-07-07T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void everySessionAnimationWrapperExplicitlyDeclaresAllSdkMethods() {
        final List<WrapperContract> contracts = List.of(
                new WrapperContract(SessionAnimationDocument.class, AnimationDocument.class),
                new WrapperContract(SessionAnimationScene.class, AnimationScene.class),
                new WrapperContract(SessionAnimationTrack.class, AnimationTrack.class),
                new WrapperContract(SessionAnimationParameterGroup.class, AnimationParameterGroup.class),
                new WrapperContract(SessionAnimationAttribute.class, AnimationAttribute.class));

        final List<String> missing = new ArrayList<>();
        for (final WrapperContract contract : contracts) {
            missing.addAll(findMissingSdkMethods(contract.wrapperClass(), contract.sdkInterface()));
        }
        assertEquals(
                List.of(),
                missing,
                "SessionAnimation* wrappers must explicitly declare every public non-static SDK method signature");
    }

    @Test
    void reflectionCoverageGuardrailDetectsMissingDefaultMethod() {
        final List<String> missing = findMissingSdkMethods(IncompleteSampleWrapper.class, SampleAnimationSdk.class);
        assertEquals(List.of("IncompleteSampleWrapper#addedDefaultMethod(int, String)"), missing);
    }

    @Test
    void allFiveSessionAnimationWrappersPropagateConditionalVetoGuarded() {
        final DynamicCubismModelAccess host = new DynamicCubismModelAccess();
        final List<Class<?>> wrapperClasses = List.of(
                SessionAnimationDocument.class,
                SessionAnimationScene.class,
                SessionAnimationTrack.class,
                SessionAnimationParameterGroup.class,
                SessionAnimationAttribute.class);
        for (final Class<?> wrapperClass : wrapperClasses) {
            assertTrue(
                    DeferredSemanticLifecycleScope.ConditionalVetoGuarded.class.isAssignableFrom(wrapperClass),
                    wrapperClass.getSimpleName() + " must implement ConditionalVetoGuarded");
        }

        // Document
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationDocument(host, 1L, new StubAnimationDocument())));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationDocument(host, 1L, new VetoGuardedDocument())));
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationDocument(host, 1L, new ConditionalDocument(false))));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationDocument(host, 1L, new ConditionalDocument(true))));

        // Scene
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationScene(host, 1L, new StubAnimationScene())));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationScene(host, 1L, new VetoGuardedScene())));

        // Track
        final SessionAnimationLease lease = SessionAnimationScene.leaseFor(host, 1L);
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationTrack(lease, new StubAnimationTrack())));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationTrack(lease, new VetoGuardedTrack(new AtomicBoolean(false)))));

        // ParameterGroup
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationParameterGroup(lease, new StubAnimationParameterGroup())));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationParameterGroup(lease, new VetoGuardedParameterGroup(new AtomicBoolean(false)))));

        // Attribute
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationAttribute(lease, new StubAnimationAttribute("attr-1"))));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(
                new SessionAnimationAttribute(lease, new VetoGuardedAttribute("attr-1"))));
    }

    @Test
    void liveSessionWrapsAllChildAnimationObjectsAndEnforcesGenerationLease() {
        final StubAnimationAttribute rawAttr = new StubAnimationAttribute("attr-step");
        final StubAnimationParameterGroup rawGroup = new StubAnimationParameterGroup(rawAttr);
        final StubAnimationTrack rawChildTrack = new StubAnimationTrack("track-child", rawAttr, rawGroup);
        final StubAnimationTrack rawTrack = new StubAnimationTrack("track-root", rawAttr, rawGroup, rawChildTrack);
        final StubAnimationScene rawScene = new StubAnimationScene("scene-1", rawTrack);
        final StubAnimationDocument rawDoc = new StubAnimationDocument("anim-1", rawScene);
        final CubismModel model = modelWithAnimationDocument(rawDoc);

        final DynamicCubismModelAccess access = new DynamicCubismModelAccess();
        access.connect(() -> model);

        final AnimationDocument doc = access.active().animationDocuments().get(0);
        assertInstanceOf(SessionAnimationDocument.class, doc);

        final AnimationScene listedScene = doc.scenes().get(0);
        final AnimationScene createdScene = doc.createScene("NewScene");
        final AnimationScene duplicatedScene = doc.duplicateScene("scene-1", "DupScene");
        assertInstanceOf(SessionAnimationScene.class, listedScene);
        assertInstanceOf(SessionAnimationScene.class, createdScene);
        assertInstanceOf(SessionAnimationScene.class, duplicatedScene);

        final AnimationTrack listedTrack = listedScene.tracks().get(0);
        final AnimationTrack paramCtrlTrack =
                listedScene.parameterControllerTracks().get(0);
        final AnimationTrack groupTrack = listedScene.addGroupTrack("GroupA");
        final AnimationTrack addedTrack = listedScene.addTrack(AnimationTrackKind.TEXT, "TextA");
        final AnimationTrack boundTrack = listedScene.addTrack(
                AnimationTrackKind.TEXT, "TextB", new AnimationTrackAssetBinding.TextAsset("hi", Optional.empty()));
        assertInstanceOf(SessionAnimationTrack.class, listedTrack);
        assertInstanceOf(SessionAnimationTrack.class, paramCtrlTrack);
        assertInstanceOf(SessionAnimationTrack.class, groupTrack);
        assertInstanceOf(SessionAnimationTrack.class, addedTrack);
        assertInstanceOf(SessionAnimationTrack.class, boundTrack);

        final AnimationTrack childTrack = listedTrack.children().get(0);
        final AnimationTrack childGroup = listedTrack.addChildGroup("ChildGroup");
        final AnimationTrack childAdded = listedTrack.addChildTrack(AnimationTrackKind.TEXT, "ChildText");
        final AnimationTrack childBound = listedTrack.addChildTrack(
                AnimationTrackKind.TEXT,
                "ChildTextB",
                new AnimationTrackAssetBinding.TextAsset("yo", Optional.empty()));
        assertInstanceOf(SessionAnimationTrack.class, childTrack);
        assertInstanceOf(SessionAnimationTrack.class, childGroup);
        assertInstanceOf(SessionAnimationTrack.class, childAdded);
        assertInstanceOf(SessionAnimationTrack.class, childBound);

        final AnimationParameterGroup paramGroup = listedTrack.parameterGroups().get(0);
        assertInstanceOf(SessionAnimationParameterGroup.class, paramGroup);

        final AnimationAttribute listedAttr = listedTrack.attributes().get(0);
        final AnimationAttribute visualAttr =
                listedTrack.visualFrameStepAttribute().orElseThrow();
        final AnimationAttribute groupFrameStepAttr =
                paramGroup.frameStepAttribute().orElseThrow();
        final AnimationAttribute createdFrameStepAttr = paramGroup.getOrCreateFrameStepAttribute();
        assertInstanceOf(SessionAnimationAttribute.class, listedAttr);
        assertInstanceOf(SessionAnimationAttribute.class, visualAttr);
        assertInstanceOf(SessionAnimationAttribute.class, groupFrameStepAttr);
        assertInstanceOf(SessionAnimationAttribute.class, createdFrameStepAttr);

        // Advance generation: all previously obtained wrappers must reject calls with staleFailure().
        access.connect(() -> model);
        assertThrows(IllegalStateException.class, doc::animationName);
        assertThrows(IllegalStateException.class, listedScene::name);
        assertThrows(IllegalStateException.class, createdScene::name);
        assertThrows(IllegalStateException.class, duplicatedScene::name);
        assertThrows(IllegalStateException.class, listedTrack::name);
        assertThrows(IllegalStateException.class, groupTrack::name);
        assertThrows(IllegalStateException.class, childTrack::name);
        assertThrows(IllegalStateException.class, paramGroup::id);
        assertThrows(IllegalStateException.class, listedAttr::id);
        assertThrows(IllegalStateException.class, visualAttr::id);
        assertThrows(IllegalStateException.class, groupFrameStepAttr::id);
        assertThrows(IllegalStateException.class, createdFrameStepAttr::id);

        // Fresh generation works until deactivate().
        final AnimationParameterGroup freshGroup = access.active()
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .parameterGroups()
                .get(0);
        assertEquals("group-1", freshGroup.id());
        access.deactivate();
        assertThrows(IllegalStateException.class, freshGroup::id);
    }

    @Test
    void attributeUnwrappingRejectsNullStaleAndCrossHostArguments() {
        final StubAnimationAttribute rawAttr = new StubAnimationAttribute("attr-step");
        final StubAnimationParameterGroup rawGroup = new StubAnimationParameterGroup(rawAttr);
        final StubAnimationTrack rawTrack = new StubAnimationTrack("track-root", rawAttr, rawGroup);
        final StubAnimationScene rawScene = new StubAnimationScene("scene-1", rawTrack);
        final StubAnimationDocument rawDoc = new StubAnimationDocument("anim-1", rawScene);
        final CubismModel model = modelWithAnimationDocument(rawDoc);

        final DynamicCubismModelAccess hostA = new DynamicCubismModelAccess();
        hostA.connect(() -> model);
        final AnimationTrack gen1Track = hostA.active()
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0);
        final AnimationAttribute staleGenAttr = gen1Track.attributes().get(0);

        // Advance hostA to generation 2
        hostA.connect(() -> model);
        final AnimationTrack currentTrack = hostA.active()
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0);
        final AnimationParameterGroup currentGroup =
                currentTrack.parameterGroups().get(0);
        final AnimationAttribute currentAttr = currentTrack.attributes().get(0);

        // Separate hostB
        final DynamicCubismModelAccess hostB = new DynamicCubismModelAccess();
        hostB.connect(() -> model);
        final AnimationAttribute crossHostAttr = hostB.active()
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .get(0);

        // 1. setVisualFrameStepAttribute allows null and unwraps valid same-host same-gen attribute
        currentTrack.setVisualFrameStepAttribute(null);
        assertNull(rawTrack.lastVisualFrameStepAttr.get());
        currentTrack.setVisualFrameStepAttribute(currentAttr);
        assertSame(rawAttr, rawTrack.lastVisualFrameStepAttr.get());

        // 2. setFrameStepAttribute rejects null with NPE and unwraps valid same-host same-gen attribute
        assertThrows(NullPointerException.class, () -> currentGroup.setFrameStepAttribute(null));
        currentGroup.setFrameStepAttribute(currentAttr);
        assertSame(rawAttr, rawGroup.lastFrameStepAttr.get());

        // 3. copyKeyframesFrom unwraps valid same-host same-gen attribute
        assertEquals(3, currentAttr.copyKeyframesFrom(currentAttr, true));
        assertSame(rawAttr, rawAttr.lastCopySource.get());

        // 4. Stale generation attribute rejected everywhere with IllegalStateException (staleFailure)
        assertThrows(IllegalStateException.class, () -> currentTrack.setVisualFrameStepAttribute(staleGenAttr));
        assertThrows(IllegalStateException.class, () -> currentGroup.setFrameStepAttribute(staleGenAttr));
        assertThrows(IllegalStateException.class, () -> currentAttr.copyKeyframesFrom(staleGenAttr, false));

        // 5. Cross-host attribute rejected everywhere with IllegalStateException (staleFailure)
        assertThrows(IllegalStateException.class, () -> currentTrack.setVisualFrameStepAttribute(crossHostAttr));
        assertThrows(IllegalStateException.class, () -> currentGroup.setFrameStepAttribute(crossHostAttr));
        assertThrows(IllegalStateException.class, () -> currentAttr.copyKeyframesFrom(crossHostAttr, false));

        // 6. Unwrapped raw attribute rejected everywhere with IllegalStateException (staleFailure)
        assertThrows(IllegalStateException.class, () -> currentTrack.setVisualFrameStepAttribute(rawAttr));
        assertThrows(IllegalStateException.class, () -> currentGroup.setFrameStepAttribute(rawAttr));
        assertThrows(IllegalStateException.class, () -> currentAttr.copyKeyframesFrom(rawAttr, false));
    }

    @Test
    void endToEndVetoGuardedTrackAndParameterGroupWritesDeferSemanticEvents() {
        final AtomicBoolean veto = new AtomicBoolean(true);
        final StubAnimationAttribute rawAttr = new StubAnimationAttribute("attr-step");
        final VetoGuardedParameterGroup rawGroup = new VetoGuardedParameterGroup(veto, rawAttr);
        final VetoGuardedTrack rawTrack = new VetoGuardedTrack(veto, rawAttr, rawGroup);
        final StubAnimationScene rawScene = new StubAnimationScene("scene-1", rawTrack);
        final StubAnimationDocument rawDoc = new StubAnimationDocument("anim-1", rawScene);
        final CubismModel model = modelWithAnimationDocument(rawDoc);

        final DynamicCubismModelAccess sessionAccess = new DynamicCubismModelAccess();
        sessionAccess.connect(() -> model);

        final List<String> phases = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        Stubs.pluginDescriptor("semantic.observer"),
                        List.of(new SemanticOperationHooks() {
                            @Override
                            public void beforeCubismOperation(final CubismOperationEvent event) {
                                phases.add("before:" + event.operation());
                            }

                            @Override
                            public void onCubismOperationConfirmed(final CubismOperationEvent event) {
                                phases.add("on:" + event.operation());
                            }

                            @Override
                            public void afterCubismOperation(final CubismOperationEvent event) {
                                phases.add("after:" + event.operation());
                            }
                        }),
                        Stubs.noopLogger()));

        try {
            final CubismFacadeImpl facade = CubismFacadeImpl.builder(
                            RecordingHostSnapshotSource.empty(),
                            new CubismPermissionGate(
                                    "plugin.veto",
                                    List.of(
                                            grantedPermission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                                            grantedPermission(CubismFacadeImpl.MODEL_WRITE_PERMISSION)),
                                    ignored -> {},
                                    FIXED_CLOCK))
                    .modelAccess(sessionAccess)
                    .parameterLifecycle(new ParameterLifecycleCoordinator())
                    .partLifecycle(new PartLifecycleCoordinator())
                    .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                    .editorObjectLifecycle(lifecycle)
                    .activeScope(() -> true)
                    .build();

            final AnimationTrack track = facade.model()
                    .active()
                    .animationDocuments()
                    .get(0)
                    .scenes()
                    .get(0)
                    .tracks()
                    .get(0);
            final AnimationParameterGroup group = track.parameterGroups().get(0);
            final AnimationAttribute sameGenAttr = track.attributes().get(0);

            final List<NamedAction> actions = List.of(
                    new NamedAction(
                            "track.setVisualFrameStepAttribute(null)", () -> track.setVisualFrameStepAttribute(null)),
                    new NamedAction(
                            "track.setVisualFrameStepAttribute(attr)",
                            () -> track.setVisualFrameStepAttribute(sameGenAttr)),
                    new NamedAction("group.setShyMode", () -> group.setShyMode(true)),
                    new NamedAction("group.setFreezeMode", () -> group.setFreezeMode(true)),
                    new NamedAction("group.setExpanded(boolean)", () -> group.setExpanded(true)),
                    new NamedAction("group.setExpanded(Boolean)", () -> group.setExpanded(Boolean.FALSE)),
                    new NamedAction("group.getOrCreateFrameStepAttribute", group::getOrCreateFrameStepAttribute),
                    new NamedAction("group.setFrameStepAttribute", () -> group.setFrameStepAttribute(sameGenAttr)),
                    new NamedAction("group.deleteFrameStepAttribute", group::deleteFrameStepAttribute));

            final List<String> expectedAdmitted = List.of(
                    "before:" + CubismOperation.UPDATE_ANIMATION_TRACK,
                    "on:" + CubismOperation.UPDATE_ANIMATION_TRACK,
                    "after:" + CubismOperation.UPDATE_ANIMATION_TRACK);

            for (final NamedAction action : actions) {
                // Vetoed: must throw and emit ZERO semantic lifecycle events
                veto.set(true);
                phases.clear();
                assertThrows(IllegalStateException.class, action.runnable()::run, action.name() + " should be vetoed");
                lifecycle.semantic().awaitIdle();
                assertEquals(
                        List.of(),
                        List.copyOf(phases),
                        action.name() + " must emit zero semantic lifecycle events when BeforeVeto rejects");

                // Admitted: must succeed and emit Before -> On -> After
                veto.set(false);
                phases.clear();
                action.runnable().run();
                lifecycle.semantic().awaitIdle();
                assertEquals(
                        expectedAdmitted,
                        List.copyOf(phases),
                        action.name() + " must emit Before, On, After when BeforeVeto admits");
            }
        } finally {
            lifecycle.close();
        }
    }

    static List<String> findMissingSdkMethods(final Class<?> wrapperClass, final Class<?> sdkInterface) {
        final List<String> missing = new ArrayList<>();
        final Method[] methods = sdkInterface.getMethods();
        Arrays.sort(
                methods,
                Comparator.comparing(Method::getName)
                        .thenComparing(m -> Arrays.stream(m.getParameterTypes())
                                .map(Class::getSimpleName)
                                .collect(Collectors.joining(","))));
        for (final Method method : methods) {
            if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic() || method.isBridge()) {
                continue;
            }
            try {
                wrapperClass.getDeclaredMethod(method.getName(), method.getParameterTypes());
            } catch (final NoSuchMethodException ignored) {
                final String params = Arrays.stream(method.getParameterTypes())
                        .map(Class::getSimpleName)
                        .collect(Collectors.joining(", "));
                missing.add(wrapperClass.getSimpleName() + "#" + method.getName() + "(" + params + ")");
            }
        }
        return missing;
    }

    private static PluginPermission grantedPermission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "read";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static CubismModel modelWithAnimationDocument(final AnimationDocument document) {
        return new CubismModel() {
            @Override
            public ModelId id() {
                return new ModelId("model-anim");
            }

            @Override
            public Parameters parameters() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Parts parts() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Drawables drawables() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Deformers deformers() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Glues glues() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void update() {}

            @Override
            public List<AnimationDocument> animationDocuments() {
                return List.of(document);
            }
        };
    }

    private record WrapperContract(Class<?> wrapperClass, Class<?> sdkInterface) {}

    private record NamedAction(String name, Runnable runnable) {}

    interface SampleAnimationSdk {
        String existingMethod();

        default void addedDefaultMethod(final int frame, final String label) {
            throw new UnsupportedOperationException();
        }
    }

    static final class IncompleteSampleWrapper implements SampleAnimationSdk {
        @Override
        public String existingMethod() {
            return "ok";
        }
    }

    private static class StubAnimationDocument implements AnimationDocument {
        private final String name;
        private final AnimationScene scene;

        StubAnimationDocument() {
            this("doc", new StubAnimationScene());
        }

        StubAnimationDocument(final String name, final AnimationScene scene) {
            this.name = name;
            this.scene = scene;
        }

        @Override
        public String animationName() {
            return name;
        }

        @Override
        public int sceneCount() {
            return 1;
        }

        @Override
        public Optional<String> currentSceneName() {
            return Optional.of(scene.name());
        }

        @Override
        public List<String> sceneNames() {
            return List.of(scene.name());
        }

        @Override
        public List<AnimationScene> scenes() {
            return List.of(scene);
        }

        @Override
        public AnimationScene createScene(final String name) {
            return scene;
        }

        @Override
        public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
            return scene;
        }
    }

    private static final class VetoGuardedDocument extends StubAnimationDocument
            implements DeferredSemanticLifecycleScope.VetoGuarded {}

    private static final class ConditionalDocument extends StubAnimationDocument
            implements DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
        private final boolean guarded;

        ConditionalDocument(final boolean guarded) {
            this.guarded = guarded;
        }

        @Override
        public boolean isVetoGuarded() {
            return guarded;
        }
    }

    private static class StubAnimationScene implements AnimationScene {
        private final String guid;
        private final AnimationTrack track;

        StubAnimationScene() {
            this("scene-1", new StubAnimationTrack());
        }

        StubAnimationScene(final String guid, final AnimationTrack track) {
            this.guid = guid;
            this.track = track;
        }

        @Override
        public String name() {
            return "Scene";
        }

        @Override
        public String guid() {
            return guid;
        }

        @Override
        public Optional<String> tag() {
            return Optional.empty();
        }

        @Override
        public Map<Integer, String> markers() {
            return Map.of();
        }

        @Override
        public int startFrame() {
            return 0;
        }

        @Override
        public int durationFrames() {
            return 60;
        }

        @Override
        public double framesPerSecond() {
            return 30.0;
        }

        @Override
        public int width() {
            return 1280;
        }

        @Override
        public int height() {
            return 720;
        }

        @Override
        public boolean loopMotion() {
            return false;
        }

        @Override
        public int workspaceStartFrame() {
            return 0;
        }

        @Override
        public int workspaceEndFrame() {
            return 60;
        }

        @Override
        public List<AnimationTrack> tracks() {
            return List.of(track);
        }

        @Override
        public List<AnimationTrack> parameterControllerTracks() {
            return List.of(track);
        }

        @Override
        public AnimationTrack addGroupTrack(final String name) {
            return track;
        }

        @Override
        public AnimationTrack addTrack(final AnimationTrackKind kind, final String name) {
            return track;
        }

        @Override
        public AnimationTrack addTrack(
                final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
            return track;
        }
    }

    private static final class VetoGuardedScene extends StubAnimationScene
            implements DeferredSemanticLifecycleScope.VetoGuarded {}

    private static class StubAnimationTrack implements AnimationTrack {
        final AtomicReference<AnimationAttribute> lastVisualFrameStepAttr = new AtomicReference<>();
        private final String guid;
        private final AnimationAttribute attr;
        private final AnimationParameterGroup group;
        private final AnimationTrack child;

        StubAnimationTrack() {
            this("track-1", new StubAnimationAttribute("attr-1"), new StubAnimationParameterGroup(), null);
        }

        StubAnimationTrack(final String guid, final AnimationAttribute attr, final AnimationParameterGroup group) {
            this(guid, attr, group, null);
        }

        StubAnimationTrack(
                final String guid,
                final AnimationAttribute attr,
                final AnimationParameterGroup group,
                final AnimationTrack child) {
            this.guid = guid;
            this.attr = attr;
            this.group = group;
            this.child = child;
        }

        @Override
        public String guid() {
            return guid;
        }

        @Override
        public String name() {
            return "Track";
        }

        @Override
        public AnimationTrackKind kind() {
            return AnimationTrackKind.LIVE2D_MODEL;
        }

        @Override
        public int startFrame() {
            return 0;
        }

        @Override
        public int durationFrames() {
            return 60;
        }

        @Override
        public List<Integer> keyframeFrames() {
            return List.of();
        }

        @Override
        public boolean visible() {
            return true;
        }

        @Override
        public boolean editable() {
            return true;
        }

        @Override
        public boolean muted() {
            return false;
        }

        @Override
        public boolean repeat() {
            return false;
        }

        @Override
        public List<AnimationTrack> children() {
            return child == null ? List.of() : List.of(child);
        }

        @Override
        public List<AnimationAttribute> attributes() {
            return List.of(attr);
        }

        @Override
        public Optional<String> linkedModelGuid() {
            return Optional.empty();
        }

        @Override
        public Optional<String> linkedSceneGuid() {
            return Optional.empty();
        }

        @Override
        public AnimationTrack addChildGroup(final String name) {
            return child == null ? this : child;
        }

        @Override
        public AnimationTrack addChildTrack(final AnimationTrackKind kind, final String name) {
            return child == null ? this : child;
        }

        @Override
        public AnimationTrack addChildTrack(
                final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
            return child == null ? this : child;
        }

        @Override
        public List<AnimationParameterGroup> parameterGroups() {
            return List.of(group);
        }

        @Override
        public Optional<AnimationAttribute> visualFrameStepAttribute() {
            return Optional.of(attr);
        }

        @Override
        public void setVisualFrameStepAttribute(final AnimationAttribute attribute) {
            lastVisualFrameStepAttr.set(attribute);
        }
    }

    private static final class VetoGuardedTrack extends StubAnimationTrack
            implements DeferredSemanticLifecycleScope.VetoGuarded {
        private final AtomicBoolean veto;

        VetoGuardedTrack(final AtomicBoolean veto) {
            super();
            this.veto = veto;
        }

        VetoGuardedTrack(final AtomicBoolean veto, final AnimationAttribute attr, final AnimationParameterGroup group) {
            super("track-veto", attr, group);
            this.veto = veto;
        }

        @Override
        public void setVisualFrameStepAttribute(final AnimationAttribute attribute) {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected setVisualFrameStepAttribute");
            }
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> super.setVisualFrameStepAttribute(attribute));
        }
    }

    private static class StubAnimationParameterGroup implements AnimationParameterGroup {
        final AtomicReference<AnimationAttribute> lastFrameStepAttr = new AtomicReference<>();
        private final AnimationAttribute attr;

        StubAnimationParameterGroup() {
            this(new StubAnimationAttribute("attr-step"));
        }

        StubAnimationParameterGroup(final AnimationAttribute attr) {
            this.attr = attr;
        }

        @Override
        public String id() {
            return "group-1";
        }

        @Override
        public Optional<String> guid() {
            return Optional.of("group-guid-1");
        }

        @Override
        public boolean shyMode() {
            return false;
        }

        @Override
        public boolean freezeMode() {
            return false;
        }

        @Override
        public Optional<Boolean> expanded() {
            return Optional.of(Boolean.TRUE);
        }

        @Override
        public Optional<AnimationAttribute> frameStepAttribute() {
            return Optional.of(attr);
        }

        @Override
        public AnimationAttribute getOrCreateFrameStepAttribute() {
            return attr;
        }

        @Override
        public void setFrameStepAttribute(final AnimationAttribute frameStepAttribute) {
            lastFrameStepAttr.set(frameStepAttribute);
        }

        @Override
        public boolean deleteFrameStepAttribute() {
            return true;
        }
    }

    private static final class VetoGuardedParameterGroup extends StubAnimationParameterGroup
            implements DeferredSemanticLifecycleScope.VetoGuarded {
        private final AtomicBoolean veto;

        VetoGuardedParameterGroup(final AtomicBoolean veto) {
            super();
            this.veto = veto;
        }

        VetoGuardedParameterGroup(final AtomicBoolean veto, final AnimationAttribute attr) {
            super(attr);
            this.veto = veto;
        }

        @Override
        public void setShyMode(final boolean shyMode) {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected setShyMode");
            }
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
        }

        @Override
        public void setFreezeMode(final boolean freezeMode) {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected setFreezeMode");
            }
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
        }

        @Override
        public void setExpanded(final Boolean expanded) {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected setExpanded");
            }
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
        }

        @Override
        public AnimationAttribute getOrCreateFrameStepAttribute() {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected getOrCreateFrameStepAttribute");
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(super::getOrCreateFrameStepAttribute, ignored -> true);
        }

        @Override
        public void setFrameStepAttribute(final AnimationAttribute frameStepAttribute) {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected setFrameStepAttribute");
            }
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(
                    () -> super.setFrameStepAttribute(frameStepAttribute));
        }

        @Override
        public boolean deleteFrameStepAttribute() {
            if (veto.get()) {
                throw new IllegalStateException("BeforeVeto rejected deleteFrameStepAttribute");
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    super::deleteFrameStepAttribute, Boolean::booleanValue);
        }
    }

    private static class StubAnimationAttribute implements AnimationAttribute {
        final AtomicReference<AnimationAttribute> lastCopySource = new AtomicReference<>();
        private final String id;

        StubAnimationAttribute(final String id) {
            this.id = id;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String name() {
            return id;
        }

        @Override
        public String guid() {
            return "guid-" + id;
        }

        @Override
        public String effectId() {
            return "effect-1";
        }

        @Override
        public Optional<ParameterId> parameterId() {
            return Optional.empty();
        }

        @Override
        public AnimationAttributeKind kind() {
            return AnimationAttributeKind.INTEGER;
        }

        @Override
        public boolean active() {
            return true;
        }

        @Override
        public boolean editable() {
            return true;
        }

        @Override
        public List<AnimationKeyframe> keyframes() {
            return List.of();
        }

        @Override
        public int copyKeyframesFrom(final AnimationAttribute source, final boolean replace) {
            lastCopySource.set(source);
            return 3;
        }
    }

    private static final class VetoGuardedAttribute extends StubAnimationAttribute
            implements DeferredSemanticLifecycleScope.VetoGuarded {
        VetoGuardedAttribute(final String id) {
            super(id);
        }
    }
}
