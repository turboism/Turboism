package dev.turboism.plugin.canvasbreadcrumbbar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test
    void reusesCachedHierarchyIndexAcrossRepeatedSelectionsOnSameModel() {
        final AtomicInteger deformerAllCalls = new AtomicInteger();
        final AtomicInteger drawableAllCalls = new AtomicInteger();
        final AtomicInteger parentCalls = new AtomicInteger();

        final Deformer root = countingRotation("D_Root", "Root Rig", null, parentCalls);
        final Deformer head = countingWarp("D_Head", "Head Warp", "D_Root", parentCalls);
        final Deformer body = countingRotation("D_Body", "Body Rot", "D_Root", parentCalls);
        final Drawable hair = countingDrawable("ArtMesh_Hair", "Front Hair", "D_Head", parentCalls);
        final Drawable rootMesh = countingDrawable("ArtMesh_BG", "A_Background", "D_Root", parentCalls);

        final CubismModel model = countingModel(
                new AtomicReference<>(new ModelId("Model_Cached")),
                new AtomicReference<>(List.of(root, head, body)),
                new AtomicReference<>(List.of(hair, rootMesh)),
                deformerAllCalls,
                drawableAllCalls,
                new AtomicBoolean(false));

        final BreadcrumbChain hairChain =
                resolver.resolve(model, selectionOf("ArtMesh_Hair")).orElseThrow();
        final BreadcrumbChain headChain =
                resolver.resolve(model, selectionOf("D_Head")).orElseThrow();
        final BreadcrumbChain bodyChain =
                resolver.resolve(model, selectionOf("D_Body")).orElseThrow();
        final BreadcrumbChain bgChain =
                resolver.resolve(model, selectionOf("ArtMesh_BG")).orElseThrow();

        assertEquals(1, deformerAllCalls.get());
        assertEquals(1, drawableAllCalls.get());
        // Each of the 5 objects had parentDeformerId() queried exactly once during index construction.
        assertEquals(5, parentCalls.get());
        assertTrue(resolver.isCachedFor(model));

        assertEquals(
                List.of("D_Root", "D_Head", "ArtMesh_Hair"),
                hairChain.path().stream().map(BreadcrumbNode::id).toList());
        assertEquals(
                List.of("D_Body", "D_Head", "ArtMesh_BG"),
                hairChain.directChildrenOf("D_Root").stream()
                        .map(BreadcrumbNode::id)
                        .toList());
        assertEquals(
                List.of("D_Root", "D_Head"),
                headChain.path().stream().map(BreadcrumbNode::id).toList());
        assertEquals(
                List.of("ArtMesh_Hair"),
                headChain.directChildrenOf("D_Head").stream()
                        .map(BreadcrumbNode::id)
                        .toList());
        assertEquals(
                List.of("D_Root", "D_Body"),
                bodyChain.path().stream().map(BreadcrumbNode::id).toList());
        assertEquals(
                List.of("D_Root", "ArtMesh_BG"),
                bgChain.path().stream().map(BreadcrumbNode::id).toList());
    }

    @Test
    void rescansAfterInvalidateAndPicksUpRenamesAndReparents() {
        final AtomicInteger deformerAllCalls = new AtomicInteger();
        final AtomicInteger drawableAllCalls = new AtomicInteger();
        final AtomicReference<String> rootName = new AtomicReference<>("Root");
        final AtomicReference<String> eyeParent = new AtomicReference<>("D_Head");

        final Deformer root = mutableRotation("D_Root", rootName, new AtomicReference<>(null));
        final Deformer head = fakeWarp("D_Head", "Head", "D_Root");
        final Deformer body = fakeWarp("D_Body", "Body", "D_Root");
        final Drawable eye = mutableDrawable("M_Eye", new AtomicReference<>("Eye"), eyeParent);

        final CubismModel model = countingModel(
                new AtomicReference<>(new ModelId("Model_Mutable")),
                new AtomicReference<>(List.of(root, head, body)),
                new AtomicReference<>(List.of(eye)),
                deformerAllCalls,
                drawableAllCalls,
                new AtomicBoolean(false));

        final BreadcrumbChain before =
                resolver.resolve(model, selectionOf("M_Eye")).orElseThrow();
        assertEquals(
                List.of("D_Root", "D_Head", "M_Eye"),
                before.path().stream().map(BreadcrumbNode::id).toList());
        assertEquals("Root", before.path().get(0).displayName());
        assertEquals(1, deformerAllCalls.get());
        assertEquals(1, drawableAllCalls.get());

        rootName.set("Character Root");
        eyeParent.set("D_Body");
        resolver.invalidate();
        assertFalse(resolver.isCachedFor(model));

        final BreadcrumbChain after =
                resolver.resolve(model, selectionOf("M_Eye")).orElseThrow();
        assertEquals(
                List.of("D_Root", "D_Body", "M_Eye"),
                after.path().stream().map(BreadcrumbNode::id).toList());
        assertEquals("Character Root", after.path().get(0).displayName());
        assertEquals(2, deformerAllCalls.get());
        assertEquals(2, drawableAllCalls.get());
    }

    @Test
    void rescansWhenModelInstanceOrModelIdChanges() {
        final AtomicInteger model1DeformerCalls = new AtomicInteger();
        final AtomicInteger model1DrawableCalls = new AtomicInteger();
        final AtomicReference<ModelId> model1Id = new AtomicReference<>(new ModelId("Model_SameId"));
        final CubismModel model1 = countingModel(
                model1Id,
                new AtomicReference<>(List.of(fakeRotation("D_Root", "Model 1 Root", null))),
                new AtomicReference<>(List.of(fakeDrawable("M_Eye", "Eye", "D_Root"))),
                model1DeformerCalls,
                model1DrawableCalls,
                new AtomicBoolean(false));

        final AtomicInteger model2DeformerCalls = new AtomicInteger();
        final AtomicInteger model2DrawableCalls = new AtomicInteger();
        final CubismModel model2 = countingModel(
                new AtomicReference<>(new ModelId("Model_SameId")),
                new AtomicReference<>(List.of(fakeRotation("D_Root", "Model 2 Root", null))),
                new AtomicReference<>(List.of(fakeDrawable("M_Eye", "Eye", "D_Root"))),
                model2DeformerCalls,
                model2DrawableCalls,
                new AtomicBoolean(false));

        final BreadcrumbChain first =
                resolver.resolve(model1, selectionOf("M_Eye")).orElseThrow();
        assertEquals("Model 1 Root", first.path().get(0).displayName());
        assertEquals(1, model1DeformerCalls.get());

        // Switching to a different CubismModel instance with the same ModelId must rescan.
        final BreadcrumbChain second =
                resolver.resolve(model2, selectionOf("M_Eye")).orElseThrow();
        assertEquals("Model 2 Root", second.path().get(0).displayName());
        assertEquals(1, model2DeformerCalls.get());
        assertEquals(1, model2DrawableCalls.get());

        // Changing ModelId on the same CubismModel instance must also rescan.
        resolver.resolve(model1, selectionOf("M_Eye")).orElseThrow();
        assertEquals(2, model1DeformerCalls.get());
        model1Id.set(new ModelId("Model_ChangedId"));
        assertFalse(resolver.isCachedFor(model1));
        resolver.resolve(model1, selectionOf("M_Eye")).orElseThrow();
        assertEquals(3, model1DeformerCalls.get());
    }

    @Test
    void leavesCacheUninitializedWhenModelScanThrowsAndRecoversOnNextResolve() {
        final AtomicInteger deformerAllCalls = new AtomicInteger();
        final AtomicInteger drawableAllCalls = new AtomicInteger();
        final AtomicBoolean failScan = new AtomicBoolean(true);

        final CubismModel model = countingModel(
                new AtomicReference<>(new ModelId("Model_Flaky")),
                new AtomicReference<>(List.of(fakeRotation("D_Root", "Root", null))),
                new AtomicReference<>(List.of(fakeDrawable("M_Eye", "Eye", "D_Root"))),
                deformerAllCalls,
                drawableAllCalls,
                failScan);

        assertThrows(IllegalStateException.class, () -> resolver.resolve(model, selectionOf("M_Eye")));
        assertFalse(resolver.isCachedFor(model));
        assertEquals(1, deformerAllCalls.get());

        failScan.set(false);
        final BreadcrumbChain recovered =
                resolver.resolve(model, selectionOf("M_Eye")).orElseThrow();
        assertEquals(
                List.of("D_Root", "M_Eye"),
                recovered.path().stream().map(BreadcrumbNode::id).toList());
        assertTrue(resolver.isCachedFor(model));
        assertEquals(2, deformerAllCalls.get());
        assertEquals(1, drawableAllCalls.get());

        // Subsequent resolution uses the cached index.
        resolver.resolve(model, selectionOf("D_Root")).orElseThrow();
        assertEquals(2, deformerAllCalls.get());
        assertEquals(1, drawableAllCalls.get());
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

    public static CubismModel countingModel(
            final AtomicReference<ModelId> modelId,
            final AtomicReference<List<Deformer>> deformers,
            final AtomicReference<List<Drawable>> drawables,
            final AtomicInteger deformerAllCalls,
            final AtomicInteger drawableAllCalls,
            final AtomicBoolean failScan) {
        final Deformers deformersView = new Deformers() {
            @Override
            public List<Deformer> all() {
                deformerAllCalls.incrementAndGet();
                if (failScan.get()) {
                    throw new IllegalStateException("host model temporarily unavailable");
                }
                return deformers.get();
            }

            @Override
            public Deformer find(final DeformerId id) {
                return deformers.get().stream()
                        .filter(d -> d.id().equals(id))
                        .findFirst()
                        .orElseThrow(NoSuchElementException::new);
            }
        };
        final Drawables drawablesView = new Drawables() {
            @Override
            public List<Drawable> all() {
                drawableAllCalls.incrementAndGet();
                if (failScan.get()) {
                    throw new IllegalStateException("host drawables temporarily unavailable");
                }
                return drawables.get();
            }

            @Override
            public Drawable find(final ArtMeshId id) {
                return drawables.get().stream()
                        .filter(d -> d.id().equals(id))
                        .findFirst()
                        .orElseThrow(NoSuchElementException::new);
            }
        };
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> modelId.get();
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

    public static RotationDeformer mutableRotation(
            final String id, final AtomicReference<String> name, final AtomicReference<String> parentId) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name.get();
                    case "parentDeformerId" -> {
                        final String parent = parentId.get();
                        yield parent == null ? Optional.empty() : Optional.of(new DeformerId(parent));
                    }
                    case "parentDeformerIndex" -> -1;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    public static Drawable mutableDrawable(
            final String id, final AtomicReference<String> name, final AtomicReference<String> parentId) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtMeshId(id);
                    case "name" -> name.get();
                    case "parentDeformerId" -> {
                        final String parent = parentId.get();
                        yield parent == null ? Optional.empty() : Optional.of(new DeformerId(parent));
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static WarpDeformer countingWarp(
            final String id, final String name, final String parentId, final AtomicInteger parentCalls) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(), new Class<?>[] {WarpDeformer.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> new DeformerId(id);
                        case "name" -> name;
                        case "parentDeformerId" -> {
                            parentCalls.incrementAndGet();
                            yield parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                        }
                        case "parentDeformerIndex" -> -1;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    private static RotationDeformer countingRotation(
            final String id, final String name, final String parentId, final AtomicInteger parentCalls) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "parentDeformerId" -> {
                        parentCalls.incrementAndGet();
                        yield parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                    }
                    case "parentDeformerIndex" -> -1;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Drawable countingDrawable(
            final String id, final String name, final String parentId, final AtomicInteger parentCalls) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> new ArtMeshId(id);
                        case "name" -> name;
                        case "parentDeformerId" -> {
                            parentCalls.incrementAndGet();
                            yield parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }
}
