package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartStructureSelectorContract;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import org.junit.jupiter.api.Test;

class EditorPartStructureAccessTest {

    @Test
    void addsCopiesAndDeletesPartsThroughNativeUndo() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");
        final var parts = access.active().parts();

        final Part created = parts.add("NewPart");
        assertEquals(new PartId("NewPart"), created.id());
        assertEquals(2, fixture.root.children.size());
        assertEquals("NewPart", fixture.root.children.get(1).id.value);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertEquals(1, fixture.source.updateCount);
        assertTrue(fixture.editMode.edits.get(0).captured);
        assertEquals(500, fixture.root.children.get(1).defaultOrder);

        final Part copied = parts.copy(new PartId("PartChild"));
        assertEquals(3, fixture.root.children.size());
        assertEquals(2, fixture.editMode.edits.size());
        assertEquals("PartChild_1", copied.id().value());

        parts.remove(new PartId("NewPart"));
        assertEquals(2, fixture.root.children.size());
        assertEquals(3, fixture.editMode.edits.size());
        assertEquals(1, fixture.handler.lastRemoved.size());
        assertEquals("NewPart", fixture.handler.lastRemoved.get(0).id.value);

        parts.add("NewPart");
        assertThrows(IllegalArgumentException.class, () -> parts.add("NewPart"));
    }

    @Test
    void missingCapabilityFailsClosedBeforeAnyWrite() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.active().parts().add("NewPart"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.active().parts().copy(new PartId("PartChild")));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.active().parts().remove(new PartId("PartChild")));
        assertEquals(0, fixture.editMode.edits.size());
        assertTrue(!fixture.document.dirty);
    }

    @Test
    void absentPartFailsClosed() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");
        final var parts = access.active().parts();
        assertThrows(java.util.NoSuchElementException.class, () -> parts.copy(new PartId("Missing")));
        assertThrows(java.util.NoSuchElementException.class, () -> parts.remove(new PartId("Missing")));
        assertThrows(java.util.NoSuchElementException.class, () -> parts.add("NewPart", new PartId("Missing")));
        assertEquals(0, fixture.editMode.edits.size());
    }

    @Test
    void publishesLifecycleEventsForPartsAddAndPartsCopyWithResolvedPayload() throws Exception {
        final Fixture fixture = new Fixture();
        final PartSource parentPart = new PartSource("ParentPart", fixture.source);
        parentPart.parent = fixture.root;
        fixture.root.children.add(parentPart);
        fixture.source.sources.add(parentPart);
        fixture.source.model.parts.add(new PartView("ParentPart", parentPart));
        final PartSource nested = new PartSource("NestedPart", fixture.source);
        nested.localName = "Nested Display";
        nested.parent = parentPart;
        parentPart.children.add(nested);
        fixture.source.sources.add(nested);
        fixture.source.model.parts.add(new PartView("NestedPart", nested));
        Host.install(fixture);

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner =
                    broker.admit("test.production-entrypoints.lifecycle");
            owner.activate();
            final dev.turboism.core.event.PluginEventBus bus = new dev.turboism.core.event.PluginEventBus(
                    broker, owner.key(), dev.turboism.permissions.PermissionChecker.allowAll());

            final java.util.List<dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent> modelRecorded =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.atomic.AtomicBoolean vetoModel =
                    new java.util.concurrent.atomic.AtomicBoolean(true);
            final java.util.concurrent.CountDownLatch modelAfterLatch = new java.util.concurrent.CountDownLatch(2);

            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                modelRecorded.add(e);
                if (vetoModel.get()) {
                    e.cancel("model-veto-" + e.operation());
                }
            });
            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Before.class, modelRecorded::add);
            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.On.class, modelRecorded::add);
            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After.class, e -> {
                modelRecorded.add(e);
                modelAfterLatch.countDown();
            });

            final var modelEvents = new dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents();
            modelEvents.attachEventBroker(broker);

            final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");
            access.bindModelObjectLifecycleEvents(modelEvents);
            final var model = access.active();
            final var parts = model.parts();

            // Canonical model identity matches EditorModelGeneration (session-a:<modelId>:<gen>).
            assertTrue(access.currentModelIdentity().startsWith("session-a:"));

            // 1. Veto blocks Parts.add and Parts.copy before host writes.
            assertThrows(
                    dev.turboism.sdk.cubism.model.ModelObjectOperationException.class,
                    () -> parts.add(new PartId("VetoedPart"), new PartId("ParentPart")));
            assertThrows(
                    dev.turboism.sdk.cubism.model.ModelObjectOperationException.class,
                    () -> parts.copy(new PartId("NestedPart")));
            assertEquals(0, fixture.editMode.edits.size(), "vetoed writes must not open host edits");
            assertEquals(2, modelRecorded.size());
            assertTrue(modelRecorded.stream()
                    .allMatch(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));
            final var copyVeto =
                    (dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto) modelRecorded.get(1);
            assertEquals(
                    java.util.Optional.of(new dev.turboism.sdk.cubism.model.ModelObjectReference(
                            dev.turboism.sdk.cubism.model.ModelObjectKind.PART, "ParentPart")),
                    copyVeto.parent(),
                    "Parts.copy must publish the source part's parent reference");
            assertEquals(
                    java.util.Optional.of("Nested Display"),
                    copyVeto.requestedName(),
                    "Parts.copy must publish the source part's display name");

            // 2. Allowed Parts.add and Parts.copy emit full 4-phase lifecycle with resolved payloads.
            modelRecorded.clear();
            vetoModel.set(false);
            final Part added = parts.add(new PartId("AddedChild"), new PartId("ParentPart"));
            assertEquals(new PartId("AddedChild"), added.id());
            final Part copied = parts.copy(new PartId("NestedPart"));
            assertTrue(copied.id().value().startsWith("NestedPart_"));
            assertTrue(modelAfterLatch.await(5, java.util.concurrent.TimeUnit.SECONDS));
            final var ons = modelRecorded.stream()
                    .filter(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.On.class::isInstance)
                    .map(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.On.class::cast)
                    .toList();
            assertEquals(2, ons.size());
            assertEquals(
                    java.util.Optional.of(new dev.turboism.sdk.cubism.model.ModelObjectReference(
                            dev.turboism.sdk.cubism.model.ModelObjectKind.PART, "AddedChild")),
                    ons.get(0).target());
            assertEquals(
                    java.util.Optional.of(new dev.turboism.sdk.cubism.model.ModelObjectReference(
                            dev.turboism.sdk.cubism.model.ModelObjectKind.PART, "ParentPart")),
                    ons.get(0).parent());
            assertEquals(
                    java.util.Optional.of(new dev.turboism.sdk.cubism.model.ModelObjectReference(
                            dev.turboism.sdk.cubism.model.ModelObjectKind.PART,
                            copied.id().value())),
                    ons.get(1).target());
            assertEquals(
                    java.util.Optional.of(new dev.turboism.sdk.cubism.model.ModelObjectReference(
                            dev.turboism.sdk.cubism.model.ModelObjectKind.PART, "ParentPart")),
                    ons.get(1).parent());
        } finally {
            scheduler.shutdown();
        }
    }

    private static VerifiedMemberResolver resolver(final boolean includeCapability) {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                includeCapability
                        ? java.util.Set.of(
                                "cubism.editor-model.read",
                                "cubism.editor-history.read",
                                EditorPartStructureSelectorContract.CAPABILITY_ID,
                                dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract.CAPABILITY_ID,
                                dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract.CAPABILITY_ID)
                        : java.util.Set.of("cubism.editor-model.read", "cubism.editor-history.read"),
                hierarchySelectors(),
                Host.class.getClassLoader());
    }

    private static final class Fixture {
        final ModelSource source;
        final PartSource childSource = new PartSource("PartChild");
        final Document document;
        final EditMode editMode;
        final CompletePack pack;
        final PartHandler partHandler;
        final ModelHandler handler;
        final PartSource root;

        Fixture() {
            source = new ModelSource();
            root = new PartSource("ROOT", source);
            source.root = root;
            source.rootPart = root;
            handler = source.handler;
            partHandler = root.handler;
            source.sources.add(childSource);
            childSource.parent = root;
            root.children.add(childSource);
            source.model.parts.add(new PartView("PartChild", childSource));
            document = new Document(source);
            editMode = document.editMode;
            pack = document.pack;
        }
    }
}
