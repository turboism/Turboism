package dev.turboism.plugin.palettelabelstyle;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.RecordingPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.RecordingContextMenuRegistry;
import dev.turboism.test.ui.RecordingUiHost;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

final class PaletteLabelStyleTestFixtures {

    static final class RecordingPluginContext extends FakePluginContext {
        final DisposableScope disposableScope = new DisposableScope();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingContextMenuRegistry contextMenu = new RecordingContextMenuRegistry();
        final RecordingUiHost uiHost = new RecordingUiHost();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final FixedCubismFacade cubism = new FixedCubismFacade();
        final RecordingPluginLogger logger = new RecordingPluginLogger();

        RecordingPluginContext() {
            super(FakePluginContext.builder().localization(passThroughLocalization()));
        }

        @Override
        public PluginLogger logger() {
            return logger;
        }

        @Override
        public FixedCubismFacade cubism() {
            return cubism;
        }

        @Override
        public RecordingActionRegistry actions() {
            return actions;
        }

        @Override
        public RecordingContextMenuRegistry contextMenu() {
            return contextMenu;
        }

        @Override
        public DisposableScope disposableScope() {
            return disposableScope;
        }

        @Override
        public RecordingUiHost uiHost() {
            return uiHost;
        }

        @Override
        public InMemoryPluginStorage storage() {
            return storage;
        }

        FakeModel model() {
            return cubism.model;
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.ui.context.ContextMenuRegistry.class, () -> this.contextMenu())
                    .supply(dev.turboism.sdk.ui.UiHostCapabilityService.class, () -> this.uiHost())
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }

    static final class FixedCubismFacade implements CubismFacade {
        final FakeModel model = new FakeModel();
        private Optional<ProjectSnapshot> project =
                Optional.of(new ProjectSnapshot("project-1", "Project 1", Optional.empty(), List.of(), List.of()));
        boolean modelPresent = true;

        void noProject() {
            project = Optional.empty();
        }

        void noModel() {
            modelPresent = false;
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return project;
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismModelAccess model() {
            return () -> {
                if (!modelPresent) {
                    throw new IllegalStateException("no model active");
                }
                return model;
            };
        }
    }

    // ---------------------------------------------------------- model fakes

    static final class FakeModel extends dev.turboism.test.fake.FakeModel {
        final List<FakeParameter> parameters = new ArrayList<>();
        final List<FakeParameterGroup> groups = new ArrayList<>();
        final List<FakePart> parts = new ArrayList<>();
        final List<FakeDeformer> deformers = new ArrayList<>();
        final List<FakeDrawable> drawables = new ArrayList<>();
        int openReadScopeCalls;
        int closeReadScopeCalls;
        int allParametersCalls;
        int allParameterGroupsCalls;
        int allPartsCalls;
        int allDeformersCalls;
        int allDrawablesCalls;

        void resetScanCounts() {
            openReadScopeCalls = 0;
            closeReadScopeCalls = 0;
            allParametersCalls = 0;
            allParameterGroupsCalls = 0;
            allPartsCalls = 0;
            allDeformersCalls = 0;
            allDrawablesCalls = 0;
        }

        @Override
        public ReadScope openReadScope() {
            openReadScopeCalls++;
            return () -> closeReadScopeCalls++;
        }

        FakeModel() {
            this(true);
        }

        FakeModel(final boolean prePopulate) {
            if (prePopulate) {
                parameters.add(new FakeParameter("p1"));
                groups.add(new FakeParameterGroup("folder1"));
                parts.add(new FakePart("part1"));
                deformers.add(new FakeDeformer("warp1"));
                drawables.add(new FakeDrawable("mesh1"));
            }
        }

        static FakeModel empty() {
            return new FakeModel(false);
        }

        static FakeModel with(final String deformerId) {
            final FakeModel model = empty();
            model.addDeformer(deformerId);
            return model;
        }

        static FakeModel withParameter(final String id) {
            final FakeModel model = empty();
            model.addParameter(id);
            return model;
        }

        static FakeModel withPart(final String id) {
            final FakeModel model = empty();
            model.addPart(id);
            return model;
        }

        static FakeModel withGroupFolder(final String id) {
            final FakeModel model = empty();
            model.addGroupFolder(id);
            return model;
        }

        static FakeModel withArtMesh(final String id) {
            final FakeModel model = empty();
            model.addArtMesh(id);
            return model;
        }

        void addParameter(final String id) {
            parameters.add(new FakeParameter(id));
        }

        void addGroupFolder(final String id) {
            groups.add(new FakeParameterGroup(id));
        }

        void addPart(final String id) {
            parts.add(new FakePart(id));
        }

        void addDeformer(final String id) {
            deformers.add(new FakeDeformer(id));
        }

        void addArtMesh(final String id) {
            drawables.add(new FakeDrawable(id));
        }

        public FakeParameter parameter(final String id) {
            return find(parameters, "parameter:" + id);
        }

        FakeParameterGroup group(final String id) {
            return find(groups, "group:" + id);
        }

        FakePart part(final String id) {
            return find(parts, "part:" + id);
        }

        FakeDeformer deformer(final String id) {
            return find(deformers, "deformer:" + id);
        }

        FakeDrawable drawable(final String id) {
            return find(drawables, "drawable:" + id);
        }

        private static <T> T find(final List<T> values, final String marker) {
            return values.stream()
                    .filter(value -> String.valueOf(value).contains(marker))
                    .findFirst()
                    .orElseThrow(() -> new java.util.NoSuchElementException(marker));
        }

        @Override
        public ModelId id() {
            return new ModelId("model-1");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    allParametersCalls++;
                    return List.copyOf(parameters);
                }

                @Override
                public Parameter find(final ParameterId id) {
                    return parameters.stream()
                            .filter(p -> p.id().equals(id))
                            .findFirst()
                            .orElse(null);
                }
            };
        }

        @Override
        public ParameterGroups parameterGroups() {
            return new ParameterGroups() {
                @Override
                public List<ParameterGroup> all() {
                    allParameterGroupsCalls++;
                    return List.copyOf(groups);
                }

                @Override
                public ParameterGroup root() {
                    return groups.isEmpty() ? null : groups.get(0);
                }

                @Override
                public ParameterGroup find(final ParameterGroupId id) {
                    return groups.stream()
                            .filter(g -> g.id().equals(id))
                            .findFirst()
                            .orElse(null);
                }
            };
        }

        @Override
        public Parts parts() {
            return new Parts() {
                @Override
                public List<Part> all() {
                    allPartsCalls++;
                    return List.copyOf(parts);
                }

                @Override
                public Part find(final PartId id) {
                    return parts.stream()
                            .filter(p -> p.id().equals(id))
                            .findFirst()
                            .orElse(null);
                }
            };
        }

        @Override
        public Deformers deformers() {
            return new Deformers() {
                @Override
                public List<Deformer> all() {
                    allDeformersCalls++;
                    return List.copyOf(deformers);
                }

                @Override
                public Deformer find(final DeformerId id) {
                    return deformers.stream()
                            .filter(d -> d.id().equals(id))
                            .findFirst()
                            .orElse(null);
                }
            };
        }

        @Override
        public Drawables drawables() {
            return new Drawables() {
                @Override
                public List<Drawable> all() {
                    allDrawablesCalls++;
                    return List.copyOf(drawables);
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    return drawables.stream()
                            .filter(d -> d.id().equals(id))
                            .findFirst()
                            .orElse(null);
                }
            };
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {
            throw new UnsupportedOperationException("not used");
        }
    }

    static final class FakeParameter extends dev.turboism.test.fake.FakeParameter {
        final FakePaletteEntry entry = new FakePaletteEntry();

        FakeParameter(final String id) {
            super(id, id);
            withRange(-1.0F, 1.0F);
            withUi(() -> Optional.of(entry));
        }

        @Override
        public String toString() {
            return "parameter:" + id().value();
        }
    }

    static final class FakeParameterGroup implements ParameterGroup {
        final FakePaletteEntry entry = new FakePaletteEntry();
        final String id;

        FakeParameterGroup(final String id) {
            this.id = id;
        }

        @Override
        public ParameterGroupId id() {
            return new ParameterGroupId(id);
        }

        @Override
        public dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance ui() {
            return new dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance() {
                @Override
                public Optional<dev.turboism.sdk.ui.appearance.PaletteEntry> parameterPaletteEntry() {
                    return Optional.of(entry);
                }

                @Override
                public Optional<dev.turboism.sdk.ui.appearance.NativeLabelColorState> nativeLabelColor() {
                    return Optional.empty();
                }

                @Override
                public void setNativeLabelColor(dev.turboism.sdk.ui.appearance.NativeLabelColor color) {}
            };
        }

        @Override
        public Optional<String> name() {
            return Optional.of(id);
        }

        @Override
        public Optional<ParameterGroupId> parentId() {
            return Optional.empty();
        }

        @Override
        public List<ParameterGroupId> childGroupIds() {
            return List.of();
        }

        @Override
        public List<ParameterId> parameterIds() {
            return List.of();
        }

        @Override
        public String toString() {
            return "group:" + id;
        }
    }

    static final class FakePart implements Part {
        final FakePaletteEntry entry = new FakePaletteEntry();
        final String id;

        FakePart(final String id) {
            this.id = id;
        }

        @Override
        public PartId id() {
            return new PartId(id);
        }

        @Override
        public dev.turboism.sdk.ui.appearance.model.PartAppearance ui() {
            return new dev.turboism.sdk.ui.appearance.model.PartAppearance() {
                @Override
                public Optional<dev.turboism.sdk.ui.appearance.PaletteEntry> partPaletteEntry() {
                    return Optional.of(entry);
                }

                @Override
                public Optional<dev.turboism.sdk.ui.appearance.NativeLabelColorState> nativeLabelColor() {
                    return Optional.empty();
                }

                @Override
                public void setNativeLabelColor(dev.turboism.sdk.ui.appearance.NativeLabelColor color) {}
            };
        }

        @Override
        public void setName(final String name) {}

        @Override
        public float getOpacity() {
            return 1.0F;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public void setOpacity(final float opacity) {}

        @Override
        public String toString() {
            return "part:" + id;
        }
    }

    static final class FakeDeformer implements Deformer {
        final FakePaletteEntry partEntry = new FakePaletteEntry();
        final FakePaletteEntry deformerEntry = new FakePaletteEntry();
        final List<dev.turboism.sdk.ui.appearance.NativeLabelColor> nativeLabelColors = new ArrayList<>();
        final String id;

        FakeDeformer(final String id) {
            this.id = id;
        }

        @Override
        public DeformerId id() {
            return new DeformerId(id);
        }

        @Override
        public dev.turboism.sdk.ui.appearance.model.DeformerAppearance ui() {
            return new dev.turboism.sdk.ui.appearance.model.DeformerAppearance() {
                @Override
                public Optional<dev.turboism.sdk.ui.appearance.PaletteEntry> partPaletteEntry() {
                    return Optional.of(partEntry);
                }

                @Override
                public Optional<dev.turboism.sdk.ui.appearance.PaletteEntry> deformerPaletteEntry() {
                    return Optional.of(deformerEntry);
                }

                @Override
                public Optional<dev.turboism.sdk.ui.appearance.NativeLabelColorState> nativeLabelColor() {
                    return Optional.empty();
                }

                @Override
                public void setNativeLabelColor(dev.turboism.sdk.ui.appearance.NativeLabelColor color) {
                    nativeLabelColors.add(color);
                }
            };
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return emptyInts();
        }

        @Override
        public String toString() {
            return "deformer:" + id;
        }
    }

    static final class FakeDrawable extends dev.turboism.test.fake.FakeDrawable {
        final FakePaletteEntry partEntry = new FakePaletteEntry();
        final FakePaletteEntry deformerEntry = new FakePaletteEntry();
        final List<dev.turboism.sdk.ui.appearance.NativeLabelColor> nativeLabelColors = new ArrayList<>();

        FakeDrawable(final String id) {
            super(id);
            withUi(new dev.turboism.sdk.ui.appearance.model.DrawableAppearance() {
                @Override
                public Optional<dev.turboism.sdk.ui.appearance.PaletteEntry> partPaletteEntry() {
                    return Optional.of(partEntry);
                }

                @Override
                public Optional<dev.turboism.sdk.ui.appearance.PaletteEntry> deformerPaletteEntry() {
                    return Optional.of(deformerEntry);
                }

                @Override
                public Optional<dev.turboism.sdk.ui.appearance.NativeLabelColorState> nativeLabelColor() {
                    return Optional.empty();
                }

                @Override
                public void setNativeLabelColor(dev.turboism.sdk.ui.appearance.NativeLabelColor color) {
                    nativeLabelColors.add(color);
                }
            });
        }

        @Override
        public String toString() {
            return "drawable:" + id().value();
        }
    }

    static final class FakePaletteEntry implements dev.turboism.sdk.ui.appearance.PaletteEntry {
        final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final Object eventLock = new Object();
        private final List<Runnable> eventListeners = new ArrayList<>();

        List<String> events() {
            return List.copyOf(events);
        }

        List<String> textEvents() {
            return events.stream().filter(e -> e.startsWith("text:")).toList();
        }

        List<String> backgroundEvents() {
            return events.stream().filter(e -> e.startsWith("background:")).toList();
        }

        void awaitEvents(final int minCount) {
            awaitCondition(
                    () -> events.size() >= minCount, "expected at least " + minCount + " palette entry event(s)");
        }

        void awaitTextEvents(final int minCount) {
            awaitCondition(
                    () -> textEvents().size() >= minCount,
                    "expected at least " + minCount + " palette entry text event(s)");
        }

        private void awaitCondition(final java.util.function.BooleanSupplier condition, final String failureMessage) {
            final java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
            final Runnable listener = () -> {
                if (condition.getAsBoolean()) {
                    reached.countDown();
                }
            };
            synchronized (eventLock) {
                if (condition.getAsBoolean()) {
                    return;
                }
                eventListeners.add(listener);
            }
            try {
                if (!reached.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out waiting: " + failureMessage + "; observed=" + events());
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting: " + failureMessage, interrupted);
            } finally {
                synchronized (eventLock) {
                    eventListeners.remove(listener);
                }
            }
        }

        @Override
        public Registration overrideTextColor(dev.turboism.sdk.ui.appearance.UiColor color) {
            return override("text", color);
        }

        @Override
        public Registration overrideBackgroundColor(dev.turboism.sdk.ui.appearance.UiColor color) {
            return override("background", color);
        }

        private Registration override(final String property, final dev.turboism.sdk.ui.appearance.UiColor color) {
            recordEvent(property + ":" + LabelStylePresets.toHex(color));
            return () -> recordEvent(property + ":closed");
        }

        private void recordEvent(final String event) {
            final List<Runnable> snapshot;
            synchronized (eventLock) {
                events.add(event);
                snapshot = List.copyOf(eventListeners);
            }
            for (final Runnable listener : snapshot) {
                listener.run();
            }
        }

        @Override
        public Registration overrideFontSize(final float points) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public Registration overrideBold(final boolean bold) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public Registration overrideItalic(final boolean italic) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public dev.turboism.sdk.ui.appearance.PaletteEntryState resolved() {
            return dev.turboism.sdk.ui.appearance.PaletteEntryState.empty();
        }

        @Override
        public Optional<dev.turboism.sdk.ui.appearance.PaletteEntryState> actual() {
            return Optional.empty();
        }
    }

    static IntSequence emptyInts() {
        return Stubs.emptyIntsWithoutIndex();
    }

    static FloatSequence emptyFloats() {
        return Stubs.emptyFloatsWithoutIndex();
    }
}
