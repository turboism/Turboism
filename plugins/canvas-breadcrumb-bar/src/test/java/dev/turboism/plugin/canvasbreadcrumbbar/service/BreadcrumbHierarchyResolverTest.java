package dev.turboism.plugin.canvasbreadcrumbbar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbChain;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNode;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNodeKind;
import dev.turboism.plugin.canvasbreadcrumbbar.ui.BreadcrumbBarViewBuilder;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

public final class BreadcrumbHierarchyResolverTest {

    private final BreadcrumbHierarchyResolver resolver = new BreadcrumbHierarchyResolver();

    @Test
    void resolvesBottomUpChainAndSortsDirectChildrenDeformersBeforeArtMeshes() {
        final Deformer root = fakeRotation("D_Root", "Root Rig", null);
        final Deformer head = fakeWarp("D_Head", "Head Warp", "D_Root");
        final Deformer body = fakeRotation("D_Body", "Body Rot", "D_Root");
        final Drawable hair = fakeDrawable("ArtMesh_Hair", "Front Hair", "D_Head");
        final Drawable rootMesh = fakeDrawable("ArtMesh_BG", "A_Background", "D_Root");

        final CubismModel model = fakeModel(List.of(root, head, body), List.of(hair, rootMesh));
        final SelectionSummary selection = selectionOf("ArtMesh_Hair");

        final BreadcrumbChain chain = resolver.resolve(model, selection).orElseThrow();
        assertEquals(
                List.of("D_Root", "D_Head", "ArtMesh_Hair"),
                chain.path().stream().map(BreadcrumbNode::id).toList());
        assertEquals(
                List.of(
                        BreadcrumbNodeKind.ROTATION_DEFORMER,
                        BreadcrumbNodeKind.WARP_DEFORMER,
                        BreadcrumbNodeKind.ART_MESH),
                chain.path().stream().map(BreadcrumbNode::kind).toList());
        assertEquals(0, chain.extraSelectionCount());

        // Direct children of D_Root: deformers (Body Rot, Head Warp) sorted BEFORE ArtMesh (A_Background)
        final List<BreadcrumbNode> rootChildren = chain.directChildrenOf("D_Root");
        assertEquals(
                List.of("D_Body", "D_Head", "ArtMesh_BG"),
                rootChildren.stream().map(BreadcrumbNode::id).toList());
    }

    @Test
    void terminatesSafelyOnCyclicDeformerParents() {
        final Deformer a = fakeWarp("D_A", "Cycle A", "D_B");
        final Deformer b = fakeWarp("D_B", "Cycle B", "D_A");
        final CubismModel model = fakeModel(List.of(a, b), List.of());

        final BreadcrumbChain chain =
                resolver.resolve(model, selectionOf("D_A")).orElseThrow();
        assertEquals(
                List.of("D_B", "D_A"),
                chain.path().stream().map(BreadcrumbNode::id).toList());
    }

    @Test
    void collapsesChainsLongerThanFourNodesIntoRootEllipsisParentSelected() {
        final Deformer d1 = fakeRotation("D1", "Root", null);
        final Deformer d2 = fakeWarp("D2", "Torso", "D1");
        final Deformer d3 = fakeRotation("D3", "Neck", "D2");
        final Deformer d4 = fakeWarp("D4", "Head", "D3");
        final Deformer d5 = fakeWarp("D5", "Eye Group", "D4");
        final Drawable mesh = fakeDrawable("M1", "Left Iris", "D5");
        final CubismModel model = fakeModel(List.of(d1, d2, d3, d4, d5), List.of(mesh));

        final BreadcrumbChain chain = resolver.resolve(model, selectionOf("M1")).orElseThrow();
        assertEquals(6, chain.path().size());

        final BreadcrumbChain.CollapsedView collapsed = chain.collapse();
        assertTrue(collapsed.isCollapsed());
        assertEquals(
                List.of("D1"),
                collapsed.leadingNodes().stream().map(BreadcrumbNode::id).toList());
        assertEquals(
                List.of("D2", "D3", "D4"),
                collapsed.collapsedAncestors().stream().map(BreadcrumbNode::id).toList());
        assertEquals(
                List.of("D5", "M1"),
                collapsed.trailingNodes().stream().map(BreadcrumbNode::id).toList());

        final BreadcrumbBarViewBuilder builder = new BreadcrumbBarViewBuilder(PluginLocalization.unavailable());
        final HorizontalStripView strip = builder.build(chain);
        assertTrue(strip.items().stream()
                .anyMatch(child -> child instanceof HorizontalStripView.MenuButton menu && "...".equals(menu.label())));
    }

    @Test
    void computesExtraSelectionCountForMultiSelection() {
        final Deformer root = fakeWarp("D_Root", "Root", null);
        final Drawable m1 = fakeDrawable("M1", "Eye L", "D_Root");
        final Drawable m2 = fakeDrawable("M2", "Eye R", "D_Root");
        final Drawable m3 = fakeDrawable("M3", "Brow L", "D_Root");
        final CubismModel model = fakeModel(List.of(root), List.of(m1, m2, m3));

        final SelectionSummary selection = new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(new ArtMeshId("M1"), new ArtMeshId("M2"), new ArtMeshId("M3")),
                List.of(),
                List.of(new ModelObjectId("M1"), new ModelObjectId("M2"), new ModelObjectId("M3")));

        final BreadcrumbChain chain = resolver.resolve(model, selection).orElseThrow();
        assertEquals(2, chain.extraSelectionCount());

        final BreadcrumbBarViewBuilder builder = new BreadcrumbBarViewBuilder(PluginLocalization.unavailable());
        final HorizontalStripView strip = builder.build(chain);
        assertTrue(strip.items().stream()
                .anyMatch(child -> child instanceof HorizontalStripView.Text text
                        && text.value().contains("+2")));
    }

    @Test
    void returnsEmptyWhenNothingSelected() {
        final CubismModel model = fakeModel(List.of(fakeWarp("D1", "Root", null)), List.of());
        assertFalse(resolver.resolve(model, SelectionSummary.empty()).isPresent());
    }

    public static SelectionSummary selectionOf(final String objectId) {
        return new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ModelObjectId(objectId)));
    }

    public static CubismModel fakeModel(final List<Deformer> deformers, final List<Drawable> drawables) {
        final Deformers deformersView = new Deformers() {
            @Override
            public List<Deformer> all() {
                return deformers;
            }

            @Override
            public Deformer find(final DeformerId id) {
                return deformers.stream()
                        .filter(d -> d.id().equals(id))
                        .findFirst()
                        .orElseThrow(NoSuchElementException::new);
            }
        };
        final Drawables drawablesView = new Drawables() {
            @Override
            public List<Drawable> all() {
                return drawables;
            }

            @Override
            public Drawable find(final ArtMeshId id) {
                return drawables.stream()
                        .filter(d -> d.id().equals(id))
                        .findFirst()
                        .orElseThrow(NoSuchElementException::new);
            }
        };
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> new ModelId("Model_Test");
                        case "deformers" -> deformersView;
                        case "drawables" -> drawablesView;
                        case "parameters" ->
                            (Parameters) Proxy.newProxyInstance(
                                    Parameters.class.getClassLoader(),
                                    new Class<?>[] {Parameters.class},
                                    (p, m, a) -> List.of());
                        case "parts" ->
                            (Parts) Proxy.newProxyInstance(
                                    Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (p, m, a) -> List.of());
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    public static WarpDeformer fakeWarp(final String id, final String name, final String parentId) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(), new Class<?>[] {WarpDeformer.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> new DeformerId(id);
                        case "name" -> name;
                        case "parentDeformerId" ->
                            parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                        case "parentDeformerIndex" -> -1;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    public static RotationDeformer fakeRotation(final String id, final String name, final String parentId) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "parentDeformerId" ->
                        parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                    case "parentDeformerIndex" -> -1;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    public static Drawable fakeDrawable(final String id, final String name, final String parentId) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> new ArtMeshId(id);
                        case "name" -> name;
                        case "parentDeformerId" ->
                            parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }
}
