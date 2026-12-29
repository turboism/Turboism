package dev.turboism.plugin.commandpalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CommandPaletteModelEntityDialogTest {

    @Test
    void selectingArtMeshDispatchesWithFocusAndDisplaysEntityFooter() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final AtomicReference<ModelObjectReference> selectedRef = new AtomicReference<>();
        final AtomicReference<Boolean> focusRequested = new AtomicReference<>();
        final ModelSelectionService selectionService = new ModelSelectionService() {
            @Override
            public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
                selectedRef.set(target);
                focusRequested.set(focusViewport);
                return ModelSelectionResult.selectedAndFocused();
            }

            @Override
            public ModelSelectionResult selectParameter(final ParameterId parameterId) {
                return ModelSelectionResult.selected();
            }
        };

        final FakePluginContext context = createContext(selectionService);
        final ModelEntityIndex entityIndex = new ModelEntityIndex();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> exec = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, entityIndex, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("@mesh hair");
                assertEquals(1, palette.listModel().getSize());
                assertTrue(palette.footerSelectionText().contains("ArtMesh"));
                assertTrue(palette.footerSelectionText().contains("ArtMeshHair"));
                exec.set(palette.executeSelection());
            });
            exec.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshHair"), selectedRef.get());
                assertEquals(Boolean.TRUE, focusRequested.get());
                assertFalse(holder[0].isShowing());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void selectingParameterSucceedsOnDegradedPaletteShown() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final AtomicReference<ParameterId> selectedParam = new AtomicReference<>();
        final ModelSelectionService selectionService = new ModelSelectionService() {
            @Override
            public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
                return ModelSelectionResult.selected();
            }

            @Override
            public ModelSelectionResult selectParameter(final ParameterId parameterId) {
                selectedParam.set(parameterId);
                return ModelSelectionResult.degradedPaletteShown("fallback");
            }
        };

        final FakePluginContext context = createContext(selectionService);
        final ModelEntityIndex entityIndex = new ModelEntityIndex();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> exec = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, entityIndex, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("@param angle");
                assertEquals(1, palette.listModel().getSize());
                assertTrue(palette.footerSelectionText().contains("Parameter"));
                assertTrue(palette.footerSelectionText().contains("ParamAngleX"));
                exec.set(palette.executeSelection());
            });
            exec.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(new ParameterId("ParamAngleX"), selectedParam.get());
                assertFalse(holder[0].isShowing());
                assertFalse(holder[0].errorBanner().isVisible());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void notFoundInvalidatesIndexAndReopensWithErrorBanner() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final ModelSelectionService selectionService = new ModelSelectionService() {
            @Override
            public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
                return ModelSelectionResult.notFound("missing");
            }

            @Override
            public ModelSelectionResult selectParameter(final ParameterId parameterId) {
                return ModelSelectionResult.notFound("missing");
            }
        };

        final FakePluginContext context = createContext(selectionService);
        final ModelEntityIndex entityIndex = new ModelEntityIndex();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> exec = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, entityIndex, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                assertFalse(entityIndex.isDirty());
                palette.inputField().setText("@mesh hair");
                exec.set(palette.executeSelection());
            });
            exec.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(holder[0].isShowing());
                assertTrue(holder[0].errorBanner().isVisible());
                assertTrue(holder[0].errorMessage().contains("Hair Front"));
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void unavailableSelectionServiceShowsInlineErrorWithoutClosing() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final FakePluginContext context = createContext(ModelSelectionService.unavailable());
        final ModelEntityIndex entityIndex = new ModelEntityIndex();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, entityIndex, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("@mesh hair");
                palette.executeSelection();
                assertTrue(palette.isShowing());
                assertTrue(palette.errorBanner().isVisible());
                assertTrue(palette.errorMessage().contains("unavailable"));
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    private static FakePluginContext createContext(final ModelSelectionService selectionService) {
        final ModelObjectService objectService = new ModelObjectService() {
            @Override
            public List<ModelObjectDescriptor> list() {
                return List.of(
                        new ModelObjectDescriptor(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshHair"),
                                "Hair Front",
                                Optional.empty()),
                        new ModelObjectDescriptor(
                                new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_Head"),
                                "Head Warp",
                                Optional.empty()),
                        new ModelObjectDescriptor(
                                new ModelObjectReference(ModelObjectKind.PART, "PartFace"),
                                "Face Part",
                                Optional.empty()));
            }

            @Override
            public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ModelObjectDescriptor reparent(
                    final ModelObjectReference target, final ModelObjectReference parent, final int index) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ModelObjectDescriptor create(final ModelObjectCreateRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void delete(final ModelObjectReference target, final ModelObjectDeletePolicy policy) {
                throw new UnsupportedOperationException();
            }
        };
        final HierarchyNode root = new HierarchyNode(
                new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
        final HierarchyNode artMesh = new HierarchyNode(
                new ModelObjectId("ArtMeshHair"),
                "Hair Front",
                HierarchyNode.Kind.ART_MESH,
                Optional.of(root.id()),
                List.of());
        final HierarchyNode deformer = new HierarchyNode(
                new ModelObjectId("D_Head"),
                "Head Warp",
                HierarchyNode.Kind.DEFORMER,
                Optional.of(root.id()),
                List.of());
        final HierarchyNode part = new HierarchyNode(
                new ModelObjectId("PartFace"), "Face Part", HierarchyNode.Kind.PART, Optional.of(root.id()), List.of());
        final HierarchyNode param = new HierarchyNode(
                new ModelObjectId("ParamAngleX"),
                "Angle X",
                HierarchyNode.Kind.PARAMETER,
                Optional.of(root.id()),
                List.of());
        final ModelHierarchyQueryService hierarchyService = new ModelHierarchyQueryService() {
            @Override
            public Optional<ModelHierarchy> currentHierarchy() {
                return Optional.of(new ModelHierarchy(root, List.of(root, artMesh, deformer, part, param)));
            }

            @Override
            public List<HierarchyNode> childrenOf(final ModelObjectId id) {
                return List.of();
            }

            @Override
            public Optional<HierarchyNode> findNode(final ModelObjectId id) {
                return Optional.empty();
            }
        };
        return new FakePluginContext(FakePluginContext.builder()) {
            @Override
            public PluginServiceDirectory services() {
                final PluginServices.Builder builder = PluginServices.builder()
                        .supply(ModelObjectService.class, () -> objectService)
                        .supply(ModelHierarchyQueryService.class, () -> hierarchyService);
                if (selectionService != null) {
                    builder.supply(ModelSelectionService.class, () -> selectionService);
                }
                return builder.fallback(PluginServices.of(this)).build();
            }
        };
    }
}
