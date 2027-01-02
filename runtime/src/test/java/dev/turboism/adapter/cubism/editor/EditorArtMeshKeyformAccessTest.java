package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorArtMeshAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorArtMeshKeyformAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtMeshKeyformSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtMeshKeyform;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class EditorArtMeshKeyformAccessTest {
    private static final String M = "cubism.editor-model.";
    private static final ArtMeshId ID = new ArtMeshId("ArtMeshTest");
    private static final List<Point2> POSITIONS =
            List.of(new Point2(20, 30), new Point2(40, 30), new Point2(40, 50), new Point2(20, 50));

    @Test
    void locatesByGuidNotSameParameterIdOrInputOrderAndEnforcesDefaultKeyformLock() {
        final var fixture = new Fixture();
        final var target = fixture.open(List.of(new Coordinate("y", 1), new Coordinate("x", 1)));
        assertEquals("f8", target.snapshot().formGuid());
        assertEquals(tuple(1, 1), target.coordinates());
        assertFalse(target.defaultKeyform());
        final var base = fixture.open(tuple(0, 0));
        assertTrue(base.defaultKeyform());
        assertEquals("f4", base.snapshot().formGuid());
        fixture.modelSource.locked = true;
        final var lockedPos = assertThrows(IllegalStateException.class, () -> base.setPositions(POSITIONS));
        assertEquals("Default keyform is locked", lockedPos.getMessage());
        final var lockedOrder = assertThrows(
                IllegalStateException.class,
                () -> base.setDrawOrder(base.snapshot().drawOrder()));
        assertEquals("Default keyform is locked", lockedOrder.getMessage());
        final var lockedOpacity = assertThrows(IllegalStateException.class, () -> base.setOpacity(0.5F));
        assertEquals("Default keyform is locked", lockedOpacity.getMessage());
        assertEquals(0, fixture.writes.get());

        // Unlocked default keyform writes succeed.
        fixture.modelSource.locked = false;
        base.setPositions(POSITIONS);
        assertEquals(POSITIONS, base.snapshot().positions());
        base.setDrawOrder(650);
        assertEquals(650, base.snapshot().drawOrder());
        base.setOpacity(0.4F);
        assertEquals(java.util.Optional.of(0.4F), base.snapshot().opacity());
        assertEquals(3, fixture.writes.get());
    }

    @Test
    void defaultKeyformLockFailsClosedWhenModelSourceNullOrLockUnreadable() {
        final var nullSource = new Fixture();
        nullSource.currentModelSource = null;
        final var nullBase = nullSource.open(tuple(0, 0));
        assertEquals(
                "Default keyform is locked",
                assertThrows(IllegalStateException.class, () -> nullBase.setPositions(POSITIONS))
                        .getMessage());
        assertEquals(0, nullSource.writes.get());

        final var missingSelector = new Fixture();
        missingSelector.resolver = resolver("5.3.02", M + "model-source.default-keyform-locked", false);
        final var missingBase = missingSelector.open(tuple(0, 0));
        assertEquals(
                "Default keyform is locked",
                assertThrows(IllegalStateException.class, () -> missingBase.setPositions(POSITIONS))
                        .getMessage());
        assertEquals(0, missingSelector.writes.get());

        final var throwingLock = new Fixture();
        throwingLock.modelSource.throwOnRead = true;
        final var throwingBase = throwingLock.open(tuple(0, 0));
        assertEquals(
                "Default keyform is locked",
                assertThrows(IllegalStateException.class, () -> throwingBase.setPositions(POSITIONS))
                        .getMessage());
        assertEquals(0, throwingLock.writes.get());
    }

    @Test
    void allowsNonDefaultAxisOmittingDefaultKeyForSingleHandleAndBatch() {
        final var fixture = new Fixture();
        // Change axis x to 2-key [-1, 1] with defaultValue = 0 (omitted from keys).
        fixture.source.grid.bindings.get(0).keys.clear();
        fixture.source.grid.bindings.get(0).keys.addAll(List.of(-1F, 1F));
        fixture.source.grid.bindings.get(0).parameter.defaultValue = 0F;
        fixture.source.grid.rows.remove("f3");
        fixture.source.grid.rows.remove("f4");
        fixture.source.grid.rows.remove("f5");
        final var handle = fixture.open(tuple(1, 1));
        assertFalse(handle.defaultKeyform());
        handle.setPositions(POSITIONS);
        assertEquals(POSITIONS, handle.snapshot().positions());
        assertEquals(1, fixture.writes.get());
        // Morph-domain validation must still strictly require the exact default key and cell.
        final var nonDefaultSnapshot = fixture.read();
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorArtMeshKeyformAccess.selectMorphDomainBase(nonDefaultSnapshot));
    }

    @Test
    void singleHandleSetOpacityValidatesBoundsNoopsAndRollsBack() {
        final var fixture = new Fixture();
        final var target = fixture.open(tuple(1, 1));
        final var before = fixture.read();
        target.setOpacity(0.25F);
        assertEquals(java.util.Optional.of(0.25F), target.snapshot().opacity());
        assertEquals(1, fixture.writes.get());
        // No-op on equal opacity.
        target.setOpacity(0.25F);
        assertEquals(1, fixture.writes.get());
        for (final float invalid : List.of(-0.01F, 1.01F, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException.class, () -> target.setOpacity(invalid));
        }
        // Rollback restores previous opacity.
        fixture.failAfterMutation = true;
        assertThrows(IllegalStateException.class, () -> target.setOpacity(0.9F));
        assertEquals(java.util.Optional.of(0.25F), fixture.read().forms().get(8).opacity());
        // Missing opacity write selector refuses with UnsupportedOperationException.
        fixture.failAfterMutation = false;
        fixture.resolver = resolver("5.3.02", M + "drawable-form.set-opacity", false);
        assertThrows(
                UnsupportedOperationException.class,
                () -> fixture.open(tuple(1, 1)).setOpacity(0.5F));
        assertNotEquals(before, fixture.read());
    }

    @Test
    void sharedOrdinaryFormBatchSucceedsWhenAllSiblingsEnumeratedWithIdenticalPayloads() {
        final var fixture = new Fixture();
        // Share f8 across cells (1, 0) and (1, 1) by moving f7's cell row into f8.
        fixture.source
                .grid
                .rows
                .get("f8")
                .add(fixture.source.grid.rows.remove("f7").get(0));
        final var before = fixture.read();
        final var c1 = new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(tuple(1, 1), "f8", POSITIONS);
        final var c2 = new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(tuple(1, 0), "f8", POSITIONS);
        // Partial sibling subset is rejected.
        assertThrows(IllegalArgumentException.class, () -> fixture.writeBatch(before, List.of(c1)));
        // Conflicting sibling payloads are rejected.
        final var conflicting = new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(
                tuple(1, 0), "f8", List.of(new Point2(1, 2), new Point2(3, 4), new Point2(5, 6), new Point2(7, 8)));
        assertThrows(IllegalArgumentException.class, () -> fixture.writeBatch(before, List.of(c1, conflicting)));
        // Full sibling enumeration with identical payloads succeeds.
        fixture.writeBatch(before, List.of(c1, c2));
        assertEquals(POSITIONS, fixture.read().forms().get(8).positions());
        assertEquals(1, fixture.writes.get());

        // Rollback on admitted shared form restores cleanly.
        final var afterSuccess = fixture.read();
        final var other = List.of(new Point2(9, 8), new Point2(7, 6), new Point2(5, 4), new Point2(3, 2));
        fixture.failAfterMutation = true;
        assertThrows(
                IllegalStateException.class,
                () -> fixture.writeBatch(
                        afterSuccess,
                        List.of(
                                new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(tuple(1, 1), "f8", other),
                                new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(tuple(1, 0), "f8", other))));
        assertEquals(afterSuccess, fixture.read());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.0.06", "5.1.03", "5.2.00", "5.2.03", "5.3.00", "5.3.04"})
    void opensAndWritesStoredKeyformsOnEveryReviewedGeneration(final String version) {
        final var fixture = new Fixture();
        fixture.resolver = resolver(version, "", false);
        final var target = fixture.open(List.of(new Coordinate("y", 1), new Coordinate("x", 1)));
        target.setPositions(POSITIONS);
        assertEquals(POSITIONS, target.snapshot().positions());
        assertEquals(1, fixture.writes.get());
    }

    @Test
    void writesOnlySelectedPositionsAndNoopNeverInvokesWriter() {
        final var fixture = new Fixture();
        final var target = fixture.open(tuple(1, 1));
        final var before = fixture.read();
        final var oldValue = target.snapshot();
        final var input = new ArrayList<>(POSITIONS);
        target.setPositions(input);
        input.clear();
        assertEquals(POSITIONS, target.snapshot().positions());
        assertEquals(1, fixture.writes.get());
        assertNotEquals(POSITIONS, oldValue.positions());
        assertThrows(
                UnsupportedOperationException.class,
                () -> target.snapshot().positions().clear());
        assertThrows(
                UnsupportedOperationException.class, () -> target.coordinates().clear());
        final var after = fixture.read();
        assertEquals(before.sourceGeometry(), after.sourceGeometry());
        assertEquals(before.axes(), after.axes());
        assertEquals(before.cells(), after.cells());
        assertEquals(before.morphKeys(), after.morphKeys());
        for (int i = 0; i < before.forms().size(); i++) {
            final var old = before.forms().get(i);
            final var now = after.forms().get(i);
            assertEquals(old.drawOrder(), now.drawOrder());
            if (!old.formGuid().equals("f8")) assertEquals(old, now);
        }
        target.setPositions(POSITIONS);
        assertEquals(1, fixture.writes.get());
    }

    @Test
    void ordinaryWritesPreserveStoredOpacityAndRejectOpacityOnlyStaleness() {
        var fixture = new Fixture();
        fixture.source.forms.get(8).storedOpacity = .25F;
        var target = fixture.open(tuple(1, 1));
        assertEquals(java.util.Optional.of(.25F), target.snapshot().opacity());
        target.setPositions(POSITIONS);
        target = fixture.open(tuple(1, 1));
        target.setDrawOrder(650);
        assertEquals(java.util.Optional.of(.25F), fixture.read().forms().get(8).opacity());
        var stale = fixture.read();
        fixture.source.forms.get(8).storedOpacity = .75F;
        int writes = fixture.writes.get();
        assertThrows(
                IllegalStateException.class,
                () -> EditorArtMeshKeyformAccess.writeBatch(
                        fixture.resolver,
                        ID,
                        () -> fixture.source,
                        stale,
                        List.of(new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(
                                tuple(1, 1), "f8", POSITIONS)),
                        () -> {},
                        (form, property, label, mutation, applied, compensation, restored) ->
                                fail("No writer on stale snapshot")));
        assertEquals(writes, fixture.writes.get());
        assertEquals(.75F, fixture.source.forms.get(8).storedOpacity);
    }

    @Test
    void invalidTuplesAndTopologyFailBeforeMutation() {
        final var fixture = new Fixture();
        for (final var input : List.of(
                List.<Coordinate>of(),
                List.of(new Coordinate("x", 1)),
                List.of(new Coordinate("x", 1), new Coordinate("x", 0)),
                List.of(new Coordinate("x", 1), new Coordinate("foreign", 1)),
                tuple(.5F, 1),
                tuple(-0.0F, 1),
                List.of(new Coordinate("x", 1), new Coordinate("y", 1), new Coordinate("z", 1)))) {
            assertThrows(IllegalArgumentException.class, () -> fixture.open(input));
        }
        assertThrows(IllegalArgumentException.class, () -> new Coordinate("x", Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Point2(Float.POSITIVE_INFINITY, 0));
        final var target = fixture.open(tuple(1, 1));
        assertThrows(IllegalArgumentException.class, () -> target.setPositions(List.of(new Point2(0, 0))));
        assertThrows(NullPointerException.class, () -> target.setPositions(java.util.Arrays.asList((Point2) null)));
        assertEquals(0, fixture.writes.get());
    }

    @Test
    void refusesDuplicateKeysDuplicateCellsSharedSingleHandleAndMorphAlias() {
        final List<Consumer<Source>> invalid = List.of(
                s -> s.grid.bindings.get(0).keys.add(1F),
                s -> s.grid.rows.get("f8").add(s.grid.rows.get("f8").get(0)),
                s -> s.grid.rows.get("f8").add(s.grid.rows.remove("f7").get(0)),
                s -> s.targets.targets.add(new Target(new Guid("f8"), null)),
                s -> s.targets.targets.add(new Target(new Guid("f8"), 0F)));
        for (final var corrupt : invalid) {
            final var fixture = new Fixture();
            corrupt.accept(fixture.source);
            assertThrows(IllegalArgumentException.class, () -> fixture.open(tuple(1, 1)));
            assertEquals(0, fixture.writes.get());
        }
        final var missing = new Fixture();
        missing.source.grid.rows.remove("f8");
        assertThrows(NoSuchElementException.class, () -> missing.open(tuple(1, 1)));
    }

    @Test
    void everyReadAndWriteRejectsReplacedFormEvenWithSameGuid() {
        final var fixture = new Fixture();
        final var target = fixture.open(tuple(1, 1));
        fixture.source.forms.set(8, new StoredForm("f8", 8));
        assertThrows(IllegalStateException.class, target::snapshot);
        assertThrows(IllegalStateException.class, target::coordinates);
        assertThrows(IllegalStateException.class, target::defaultKeyform);
        assertThrows(IllegalStateException.class, () -> target.setPositions(POSITIONS));
        assertThrows(IllegalStateException.class, () -> target.setDrawOrder(600));
        assertEquals(0, fixture.writes.get());
        assertEquals("f8", fixture.open(tuple(1, 1)).snapshot().formGuid());
    }

    @Test
    void refusesChangedSourceOrLayoutAndNeverRebindsToAnotherSource() {
        final List<Consumer<Fixture>> changes = List.of(
                f -> f.source.positions[0] += 1,
                f -> f.source.indices[0] = 1,
                f -> f.source.grid.bindings.get(0).parameter.defaultValue = -1,
                f -> f.source.grid.rows.remove("f7"),
                f -> f.source.targets.targets.add(new Target(new Guid("f8"), 1F)),
                f -> f.currentSource = new Source());
        for (final var change : changes) {
            final var fixture = new Fixture();
            final var target = fixture.open(tuple(1, 1));
            change.accept(fixture);
            assertThrows(IllegalStateException.class, target::snapshot);
            assertThrows(IllegalStateException.class, () -> target.setPositions(POSITIONS));
            assertThrows(IllegalStateException.class, () -> target.setDrawOrder(600));
            assertEquals(0, fixture.writes.get());
        }
    }

    @Test
    void missingWriteCapabilityAliasAndTransactionRefuseBeforeWriter() {
        for (final String alias : EditorArtMeshKeyformSelectorContract.REQUIRED_ALIASES) {
            final var fixture = new Fixture();
            fixture.resolver = resolver("5.3.02", alias, false);
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> fixture.open(tuple(1, 1)).setPositions(POSITIONS));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> fixture.open(tuple(1, 1)).setDrawOrder(600));
            assertEquals(0, fixture.writes.get());
        }
        final var capability = new Fixture();
        capability.resolver = resolver("5.3.02", "", true);
        assertThrows(
                UnsupportedOperationException.class,
                () -> capability.open(tuple(1, 1)).setPositions(POSITIONS));
        assertThrows(
                UnsupportedOperationException.class,
                () -> capability.open(tuple(1, 1)).setDrawOrder(600));
        final var transaction = new Fixture();
        transaction.requireTransaction = () -> {
            throw new UnsupportedOperationException("no coordinator");
        };
        assertThrows(
                UnsupportedOperationException.class,
                () -> transaction.open(tuple(1, 1)).setPositions(POSITIONS));
        assertThrows(
                UnsupportedOperationException.class,
                () -> transaction.open(tuple(1, 1)).setDrawOrder(600));
        assertEquals(0, transaction.writes.get());
        for (final String version : List.of("5.4.00")) {
            final var fixture = new Fixture();
            fixture.resolver = resolver(version, "", false);
            assertThrows(UnsupportedOperationException.class, () -> fixture.open(tuple(1, 1)));
        }
    }

    @Test
    void compensationReadsFreshFormAfterAbortReplacementNotDetachedPointer() {
        final var fixture = new Fixture();
        final var before = fixture.read();
        final var target = fixture.open(tuple(1, 1));
        final var detached = fixture.source.forms.get(8);
        fixture.afterMutation = () -> {
            final var replacement = new StoredForm("f8", 8);
            replacement.positions[0] = 900;
            fixture.source.forms.set(8, replacement);
        };
        fixture.failAfterMutation = true;
        assertThrows(IllegalStateException.class, () -> target.setPositions(POSITIONS));
        assertEquals(before, fixture.read());
        assertEquals(POSITIONS.get(0).x(), detached.positions[0]);
        assertThrows(IllegalStateException.class, target::snapshot);
    }

    @Test
    void postconditionDetectsUnrelatedFormCorruptionRatherThanReportingSuccess() {
        final var fixture = new Fixture();
        fixture.afterMutation = () -> fixture.source.forms.get(4).positions[0] = 999;
        final var failure = assertThrows(
                IllegalStateException.class, () -> fixture.open(tuple(1, 1)).setPositions(POSITIONS));
        assertEquals("recovery failed", failure.getMessage());
        assertEquals(999, fixture.source.forms.get(4).positions[0]);
    }

    @Test
    void orderWritesOnlySelectedFieldAndAcceptsBothInclusiveBoundsWithoutClamping() {
        final var fixture = new Fixture();
        final var target = fixture.open(tuple(1, 1));
        final var before = fixture.read();
        for (final int order : List.of(0, 1000)) {
            target.setDrawOrder(order);
            final var forms = before.forms().stream()
                    .map(form -> form.formGuid().equals("f8")
                            ? new ArtMeshAuthoringSnapshot.Form(
                                    form.formGuid(), form.positions(), order, form.opacity())
                            : form)
                    .toList();
            assertEquals(
                    new ArtMeshAuthoringSnapshot(
                            before.artMeshId(),
                            before.sourceGuid(),
                            before.sourceGeometry(),
                            before.axes(),
                            before.cells(),
                            forms,
                            before.morphKeys()),
                    fixture.read());
            final int writes = fixture.writes.get();
            target.setDrawOrder(order);
            assertEquals(writes, fixture.writes.get());
        }
        assertEquals(List.of("drawOrder", "drawOrder"), fixture.properties);
        final var unchanged = fixture.read();
        for (final int invalid : List.of(-1, 1001, Integer.MIN_VALUE, Integer.MAX_VALUE)) {
            assertThrows(IllegalArgumentException.class, () -> target.setDrawOrder(invalid));
        }
        assertEquals(unchanged, fixture.read());
        assertEquals(2, fixture.writes.get());
    }

    @Test
    void orderCompensationUsesFreshMembersAndRestoresBothSnapshotFields() {
        final var fixture = new Fixture();
        final var before = fixture.read();
        final var target = fixture.open(tuple(1, 1));
        final var detached = fixture.source.forms.get(8);
        fixture.afterMutation = () -> {
            final var replacement = new StoredForm("f8", 8);
            replacement.positions[0] = 900;
            replacement.order = 777;
            fixture.source.forms.set(8, replacement);
        };
        fixture.failAfterMutation = true;
        assertThrows(IllegalStateException.class, () -> target.setDrawOrder(600));
        assertEquals(before, fixture.read());
        assertEquals(600, detached.order);
        assertThrows(IllegalStateException.class, () -> target.setDrawOrder(500));
    }

    @Test
    void compensationNeverRepairsProtectedDefaultSharedMorphOrNonGridForms() {
        final List<Consumer<Source>> protect = List.of(
                s -> {},
                s -> s.grid.rows.get("f3").add(s.grid.rows.remove("f2").get(0)),
                s -> s.targets.targets.add(new Target(new Guid("f3"), null)),
                s -> s.targets.targets.add(new Target(new Guid("f3"), 0F)),
                s -> s.grid.rows.remove("f3"));
        for (int i = 0; i < protect.size(); i++) {
            final var fixture = new Fixture();
            protect.get(i).accept(fixture.source);
            final var protectedForm = fixture.source.forms.get(i == 0 ? 4 : 3);
            fixture.afterMutation = () -> protectedForm.order = 999;
            final var failure = assertThrows(
                    IllegalStateException.class, () -> fixture.open(tuple(1, 1)).setDrawOrder(600));
            assertEquals("recovery failed", failure.getMessage());
            assertEquals(999, protectedForm.order);
        }
    }

    @Test
    void collateralSourceGeometryNeverGetsSilentlyRepairedDuringOrderCompensation() {
        final var fixture = new Fixture();
        fixture.afterMutation = () -> fixture.source.positions[0] = 999;
        assertThrows(
                IllegalStateException.class, () -> fixture.open(tuple(1, 1)).setDrawOrder(600));
        assertEquals(999, fixture.source.positions[0]);
    }

    @Test
    void batchKeyformWritesEmitRegisteredVocabularyProperties() {
        final var fixture = new Fixture();
        final var vocabulary = dev.turboism.sdk.cubism.history.HistoryVocabulary.standard();
        final var before = fixture.read();
        fixture.writeBatch(
                before,
                List.of(new dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions(tuple(1, 1), "f8", POSITIONS)));
        assertEquals(List.of("keyformPositionsBatch"), fixture.properties);
        assertTrue(vocabulary.properties().containsKey("keyformPositionsBatch"));

        final var afterPositions = fixture.read();
        EditorArtMeshKeyformAccess.writeOrders(
                fixture.resolver,
                ID,
                () -> fixture.currentSource,
                fixture.currentModelSource,
                afterPositions,
                List.of(new dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder(tuple(1, 1), "f8", 650)),
                fixture.requireTransaction,
                (form, property, label, mutation, applied, compensation, restored) -> {
                    fixture.writes.incrementAndGet();
                    fixture.properties.add(property);
                    mutation.run();
                });
        assertEquals(List.of("keyformPositionsBatch", "keyformDrawOrdersBatch"), fixture.properties);
        assertTrue(vocabulary.properties().containsKey("keyformDrawOrdersBatch"));
    }

    private static List<Coordinate> tuple(final float x, final float y) {
        return List.of(new Coordinate("x", x), new Coordinate("y", y));
    }

    public static final class ModelSource {
        public boolean locked;
        public boolean throwOnRead;

        public boolean isDefaultKeyformLocked() {
            if (throwOnRead) throw new IllegalStateException("lock read failed");
            return locked;
        }
    }

    private static VerifiedMemberResolver resolver(
            final String version, final String missing, final boolean denyWrite) {
        final var capabilities = new HashSet<>(EditorArtMeshAuthoringReadSelectorContract.CAPABILITY_IDS);
        capabilities.add(
                dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID);
        if (!denyWrite) capabilities.add(EditorArtMeshKeyformSelectorContract.CAPABILITY_ID);
        final var selectors = new ArrayList<>(EditorArtMeshAuthoringReadAccessTest.selectors());
        selectors.add(method(M + "art-mesh-form.set-positions", StoredForm.class, "setPositions", float[].class));
        selectors.add(method(M + "drawable-form.set-draw-order", StoredForm.class, "setDrawOrder", int.class));
        selectors.add(method(M + "drawable-form.opacity", StoredForm.class, "opacity"));
        selectors.add(method(M + "drawable-form.set-opacity", StoredForm.class, "setOpacity", float.class));
        selectors.add(method(M + "model-source.default-keyform-locked", ModelSource.class, "isDefaultKeyformLocked"));
        // These unused aliases grant only this fake resolver, not production transaction-wiring evidence.
        for (final String alias : EditorArtMeshKeyformSelectorContract.REQUIRED_ALIASES) {
            if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                selectors.add(method(alias, Source.class, "guid"));
            }
        }
        return TestVerifiedResolvers.create(
                version,
                EditorArtMeshAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors.stream().filter(s -> !s.alias().equals(missing)).toList(),
                Source.class.getClassLoader());
    }

    private static final class Fixture {
        final Source source = new Source();
        Source currentSource = source;
        final ModelSource modelSource = new ModelSource();
        Object currentModelSource = modelSource;
        VerifiedMemberResolver resolver = resolver("5.3.02", "", false);
        final AtomicInteger writes = new AtomicInteger();
        final List<String> properties = new ArrayList<>();
        Runnable requireTransaction = () -> {};
        Runnable afterMutation = () -> {};
        boolean failAfterMutation;

        Fixture() {
            source.targets.targets.clear();
            source.forms.removeIf(f -> f.guid.text().startsWith("m"));
            final var last = source.grid.rows.get("f0").remove(1);
            source.grid.rows.put("f8", new ArrayList<>(List.of(last)));
            source.forms.add(new StoredForm("f8", 8));
        }

        ArtMeshAuthoringSnapshot read() {
            return EditorHostThread.dispatch(
                    "test stored read", () -> new EditorArtMeshAuthoringReadAccess(resolver).read(ID, source));
        }

        ArtMeshKeyform open(final List<Coordinate> coordinates) {
            return EditorArtMeshKeyformAccess.open(
                    resolver,
                    ID,
                    () -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        return currentSource;
                    },
                    currentModelSource,
                    coordinates,
                    requireTransaction,
                    (form, property, label, mutation, applied, compensation, restored) -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        writes.incrementAndGet();
                        properties.add(property);
                        try {
                            mutation.run();
                            afterMutation.run();
                            if (failAfterMutation || !applied.getAsBoolean())
                                throw new IllegalStateException("mutation failed");
                        } catch (RuntimeException error) {
                            if (!restored.getAsBoolean()) compensation.run();
                            if (!restored.getAsBoolean()) throw new IllegalStateException("recovery failed", error);
                            throw error;
                        }
                    });
        }

        void writeBatch(
                final ArtMeshAuthoringSnapshot before,
                final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions> edits) {
            EditorArtMeshKeyformAccess.writeBatch(
                    resolver,
                    ID,
                    () -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        return currentSource;
                    },
                    currentModelSource,
                    before,
                    edits,
                    requireTransaction,
                    (form, property, label, mutation, applied, compensation, restored) -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        writes.incrementAndGet();
                        properties.add(property);
                        try {
                            mutation.run();
                            afterMutation.run();
                            if (failAfterMutation || !applied.getAsBoolean())
                                throw new IllegalStateException("mutation failed");
                        } catch (RuntimeException error) {
                            if (!restored.getAsBoolean()) compensation.run();
                            if (!restored.getAsBoolean()) throw new IllegalStateException("recovery failed", error);
                            throw error;
                        }
                    });
        }
    }
}
