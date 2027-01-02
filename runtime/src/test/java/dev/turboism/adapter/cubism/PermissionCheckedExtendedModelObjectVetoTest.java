package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.descriptor;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.DeformerRename;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.DrawOrderShift;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.test.Stubs;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Verifies that all newly veto-guarded {@code PermissionChecked*} model-object write boundaries
 * suppress {@link CubismOperationEvent} ({@code Before}/{@code On}/{@code After}) when vetoed
 * and publish full three-phase semantic events upon admission.
 */
final class PermissionCheckedExtendedModelObjectVetoTest {

    private static final class VetoedException extends RuntimeException {
        VetoedException(final String message) {
            super(message);
        }
    }

    @Test
    void extendedModelObjectWritesSuppressSemanticEventsOnVetoAndPublishOnAdmission() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final CubismModel delegate = newVetoGuardedModel(veto);
            final CubismModel model = newFacade(delegate, lifecycle).model().active();

            final Drawable drawable = model.drawables().find(new ArtMeshId("MeshV"));
            final WarpDeformer warp = (WarpDeformer) model.deformers().find(new DeformerId("WarpV"));
            final Part part = model.parts().find(new PartId("PartV"));
            final ArtPath artPath = model.artPaths().find(new ArtPathId("ArtPathV"));
            final Alias alias = model.aliases().find(new AliasId("AliasV"));
            final Glue glue = model.glues().find(new GlueId("GlueV"));

            final List<DeformerRename> deformerRenames =
                    List.of(new DeformerRename(new DeformerId("WarpV"), "OldWarp", "NewWarp"));
            final List<ObjectRename> objectRenames =
                    List.of(new ObjectRename(ObjectRename.Kind.PART, "PartV", "OldPart", "NewPart"));
            final List<ClipMaskReplacement> clipMaskChanges = List.of(new ClipMaskReplacement(
                    new ArtMeshId("MeshV"), List.of(), false, List.of(new ArtMeshId("MaskV")), false));
            final List<DrawOrderShift> drawOrderShifts = List.of(DrawOrderShift.absolute(new ArtMeshId("MeshV"), 101));

            // 1. Vetoed across all 13 newly veto-guarded methods -> 0 CubismOperationEvents.
            assertThrows(VetoedException.class, () -> model.renameDeformers(deformerRenames));
            assertThrows(VetoedException.class, () -> model.renameObjects(objectRenames));
            assertThrows(VetoedException.class, () -> model.replaceArtMeshClipMasks(clipMaskChanges));
            assertThrows(VetoedException.class, () -> model.shiftDrawOrders(drawOrderShifts));
            assertThrows(VetoedException.class, () -> model.deformers().applyToChildren(warp));
            assertThrows(VetoedException.class, () -> drawable.setId("MeshV2"));
            assertThrows(VetoedException.class, () -> drawable.setTargetDeformer(Optional.of(new DeformerId("WarpV"))));
            assertThrows(VetoedException.class, () -> warp.setId(new DeformerId("WarpV2")));
            assertThrows(
                    VetoedException.class, () -> warp.setTargetDeformer(Optional.of(new DeformerId("WarpParent"))));
            assertThrows(VetoedException.class, () -> part.setId(new PartId("PartV2")));
            assertThrows(VetoedException.class, () -> artPath.setId(new ArtPathId("ArtPathV2")));
            assertThrows(VetoedException.class, () -> alias.setId(new AliasId("AliasV2")));
            assertThrows(VetoedException.class, () -> glue.setId(new GlueId("GlueV2")));

            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events), "vetoed writes must publish zero semantic lifecycle events");

            // 2. Admitted across all 13 methods -> full Before/On/After for each.
            veto.set(false);
            runAndAwait(lifecycle, () -> model.renameDeformers(deformerRenames));
            runAndAwait(lifecycle, () -> model.renameObjects(objectRenames));
            runAndAwait(lifecycle, () -> model.replaceArtMeshClipMasks(clipMaskChanges));
            runAndAwait(lifecycle, () -> model.shiftDrawOrders(drawOrderShifts));
            runAndAwait(lifecycle, () -> model.deformers().applyToChildren(warp));
            runAndAwait(lifecycle, () -> drawable.setId("MeshV2"));
            runAndAwait(lifecycle, () -> drawable.setTargetDeformer(Optional.of(new DeformerId("WarpV"))));
            runAndAwait(lifecycle, () -> warp.setId(new DeformerId("WarpV2")));
            runAndAwait(lifecycle, () -> warp.setTargetDeformer(Optional.of(new DeformerId("WarpParent"))));
            runAndAwait(lifecycle, () -> part.setId(new PartId("PartV2")));
            runAndAwait(lifecycle, () -> artPath.setId(new ArtPathId("ArtPathV2")));
            runAndAwait(lifecycle, () -> alias.setId(new AliasId("AliasV2")));
            runAndAwait(lifecycle, () -> glue.setId(new GlueId("GlueV2")));

            assertEquals(13 * 3, events.size(), "each admitted write must emit Before/On/After");
            for (final RecordedEvent event : events) {
                assertEquals(CubismOperationOrigin.TURBOISM_API, event.origin());
            }
        } finally {
            lifecycle.close();
        }
    }

    private static CubismModel newVetoGuardedModel(final AtomicBoolean veto) {
        final Drawable drawable = proxy(Drawable.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new ArtMeshId("MeshV");
            case "setId", "setTargetDeformer" -> {
                requireAdmitted(veto, "drawable." + m.getName());
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final WarpDeformer warp = proxy(WarpDeformer.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new DeformerId("WarpV");
            case "setId", "setTargetDeformer" -> {
                requireAdmitted(veto, "warp." + m.getName());
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final Part part = proxy(Part.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new PartId("PartV");
            case "setId" -> {
                requireAdmitted(veto, "part.setId");
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final ArtPath artPath = proxy(ArtPath.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new ArtPathId("ArtPathV");
            case "setId" -> {
                requireAdmitted(veto, "artPath.setId");
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final Alias alias = proxy(Alias.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new AliasId("AliasV");
            case "setId" -> {
                requireAdmitted(veto, "alias.setId");
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final Glue glue = proxy(Glue.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new GlueId("GlueV");
            case "setId" -> {
                requireAdmitted(veto, "glue.setId");
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final Drawables drawables = proxy(Drawables.class, false, (m, args) -> switch (m.getName()) {
            case "find" -> drawable;
            default -> defaultReturn(m.getReturnType());
        });
        final Deformers deformers = proxy(Deformers.class, false, (m, args) -> switch (m.getName()) {
            case "find" -> warp;
            case "applyToChildren" -> {
                requireAdmitted(veto, "deformers.applyToChildren");
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
        final Parts parts = proxy(Parts.class, false, (m, args) -> switch (m.getName()) {
            case "find" -> part;
            default -> defaultReturn(m.getReturnType());
        });
        final ArtPaths artPaths = proxy(ArtPaths.class, false, (m, args) -> switch (m.getName()) {
            case "find" -> artPath;
            default -> defaultReturn(m.getReturnType());
        });
        final Aliases aliases = proxy(Aliases.class, false, (m, args) -> switch (m.getName()) {
            case "find" -> alias;
            default -> defaultReturn(m.getReturnType());
        });
        final Glues glues = proxy(Glues.class, false, (m, args) -> switch (m.getName()) {
            case "find" -> glue;
            default -> defaultReturn(m.getReturnType());
        });

        return proxy(CubismModel.class, true, (m, args) -> switch (m.getName()) {
            case "id" -> new ModelId("ModelV");
            case "drawables" -> drawables;
            case "deformers" -> deformers;
            case "parts" -> parts;
            case "artPaths" -> artPaths;
            case "aliases" -> aliases;
            case "glues" -> glues;
            case "renameDeformers", "renameObjects", "replaceArtMeshClipMasks", "shiftDrawOrders" -> {
                requireAdmitted(veto, "model." + m.getName());
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                yield null;
            }
            default -> defaultReturn(m.getReturnType());
        });
    }

    private static void requireAdmitted(final AtomicBoolean veto, final String operation) {
        if (veto.get()) {
            throw new VetoedException("BeforeVeto cancelled " + operation);
        }
    }

    @FunctionalInterface
    private interface MethodHandler {
        Object invoke(java.lang.reflect.Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final boolean vetoGuarded, final MethodHandler handler) {
        final Class<?>[] interfaces = vetoGuarded
                ? new Class<?>[] {iface, DeferredSemanticLifecycleScope.VetoGuarded.class}
                : new Class<?>[] {iface};
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), interfaces, (p, m, args) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "equals" -> p == args[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> iface.getSimpleName() + "Proxy";
                    default -> null;
                };
            }
            return handler.invoke(m, args);
        });
    }

    private static Object defaultReturn(final Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == List.class) {
            return List.of();
        }
        if (type == Optional.class) {
            return Optional.empty();
        }
        return null;
    }

    private static EditorObjectLifecycleCoordinator newLifecycle(final List<RecordedEvent> events) {
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.extended"), List.of(recordingHooks(events)), Stubs.noopLogger()));
        return lifecycle;
    }

    private static CubismFacadeImpl newFacade(
            final CubismModel delegate, final EditorObjectLifecycleCoordinator lifecycle) {
        return CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                "plugin.extended",
                                List.of(readPermission(new boolean[] {true}), writePermission(new boolean[] {true})),
                                ignored -> {},
                                FIXED_CLOCK))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> true)
                .build();
    }

    private record RecordedEvent(
            String phase, CubismOperation operation, CubismOperationOrigin origin, String subjectId) {
        String key() {
            return phase + ":" + operation + ":" + subjectId;
        }
    }

    private static SemanticOperationHooks recordingHooks(final List<RecordedEvent> events) {
        return new SemanticOperationHooks() {
            @Override
            public void beforeCubismOperation(final CubismOperationEvent event) {
                events.add(new RecordedEvent(
                        "before",
                        event.operation(),
                        event.origin(),
                        event.subjectId().orElse("")));
            }

            @Override
            public void onCubismOperationConfirmed(final CubismOperationEvent event) {
                events.add(new RecordedEvent(
                        "on",
                        event.operation(),
                        event.origin(),
                        event.subjectId().orElse("")));
            }

            @Override
            public void afterCubismOperation(final CubismOperationEvent event) {
                events.add(new RecordedEvent(
                        "after",
                        event.operation(),
                        event.origin(),
                        event.subjectId().orElse("")));
            }
        };
    }

    private static void runAndAwait(final EditorObjectLifecycleCoordinator lifecycle, final Runnable action) {
        action.run();
        lifecycle.semantic().awaitIdle();
    }

    private static List<String> render(final List<RecordedEvent> events) {
        return events.stream().map(RecordedEvent::key).toList();
    }
}
