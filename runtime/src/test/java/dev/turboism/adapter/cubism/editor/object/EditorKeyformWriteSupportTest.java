package dev.turboism.adapter.cubism.editor.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformWriteSupport.DrawableSingleWriteSession;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformWriteSupport.DrawableSnapshotAdapter;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Color;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class EditorKeyformWriteSupportTest {

    private record FakeAxis(String parameterGuid, float defaultValue, List<Float> keys) {}

    private record FakeCoord(String parameterGuid, float value) {}

    private record FakeCell(String formGuid, List<FakeCoord> coordinates) {}

    private record FakeMorph(String formGuid) {}

    private record FakeForm(
            String formGuid,
            int geometryTag,
            int drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {}

    private record FakeSnapshot(
            String layoutId, List<FakeAxis> axes, List<FakeCell> cells, List<FakeForm> forms, List<FakeMorph> morphs) {}

    public static final class FakeNativeColor {
        float red;
        float green;
        float blue;
        float alpha;

        FakeNativeColor(final Color color) {
            this.red = color.red();
            this.green = color.green();
            this.blue = color.blue();
            this.alpha = color.alpha();
        }

        public void setRed(final float value) {
            this.red = value;
        }

        public void setGreen(final float value) {
            this.green = value;
        }

        public void setBlue(final float value) {
            this.blue = value;
        }

        public void setAlpha(final float value) {
            this.alpha = value;
        }

        Color toColor() {
            return new Color(red, green, blue, alpha);
        }
    }

    public static final class FakeNativeDrawableForm {
        int drawOrder;
        float opacity;
        final FakeNativeColor multiplyColor;
        final FakeNativeColor screenColor;

        FakeNativeDrawableForm(
                final int drawOrder, final float opacity, final Color multiplyColor, final Color screenColor) {
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = new FakeNativeColor(multiplyColor);
            this.screenColor = new FakeNativeColor(screenColor);
        }

        public void setDrawOrder(final int value) {
            this.drawOrder = value;
        }

        public void setOpacity(final float value) {
            this.opacity = value;
        }

        public FakeNativeColor multiplyColor() {
            return multiplyColor;
        }

        public FakeNativeColor screenColor() {
            return screenColor;
        }
    }

    private static final DrawableSnapshotAdapter<FakeSnapshot, FakeForm> ADAPTER = new DrawableSnapshotAdapter<>(
            "Drawable",
            FakeSnapshot::forms,
            FakeForm::formGuid,
            FakeForm::drawOrder,
            FakeForm::opacity,
            FakeForm::multiplyColor,
            FakeForm::screenColor,
            (f, drawOrder) -> new FakeForm(
                    f.formGuid(), f.geometryTag(), drawOrder, f.opacity(), f.multiplyColor(), f.screenColor()),
            (f, opacity) -> new FakeForm(
                    f.formGuid(), f.geometryTag(), f.drawOrder(), opacity, f.multiplyColor(), f.screenColor()),
            (f, color) ->
                    new FakeForm(f.formGuid(), f.geometryTag(), f.drawOrder(), f.opacity(), color, f.screenColor()),
            (f, color) ->
                    new FakeForm(f.formGuid(), f.geometryTag(), f.drawOrder(), f.opacity(), f.multiplyColor(), color),
            (s, forms) -> new FakeSnapshot(s.layoutId(), s.axes(), s.cells(), forms, s.morphs()),
            EditorKeyformWriteSupportTest::axisViews,
            EditorKeyformWriteSupportTest::cellViews,
            EditorKeyformWriteSupportTest::morphFormGuids,
            EditorKeyformWriteSupportTest::sameLayout,
            EditorKeyformWriteSupportTest::stale);

    @Test
    void viewConversionsLayoutGuidOrderAndSessionChecksWorkConsistently() {
        final FakeSnapshot snapshot = baseSnapshot();
        final List<AxisView> axes = axisViews(snapshot);
        final List<CellView> cells = cellViews(snapshot);
        assertEquals(List.of(new AxisView("param-x", 0f, List.of(-1f, 0f, 1f))), axes);
        assertEquals(3, cells.size());
        assertEquals(Set.of("f-morph"), morphFormGuids(snapshot));

        assertTrue(EditorKeyformWriteSupport.sameFormGuidOrder(snapshot.forms(), snapshot.forms(), FakeForm::formGuid));
        final List<FakeForm> reordered = List.of(
                snapshot.forms().get(1),
                snapshot.forms().get(0),
                snapshot.forms().get(2),
                snapshot.forms().get(3));
        assertFalse(EditorKeyformWriteSupport.sameFormGuidOrder(snapshot.forms(), reordered, FakeForm::formGuid));
        assertFalse(EditorKeyformWriteSupport.sameFormGuidOrder(
                snapshot.forms(), snapshot.forms().subList(0, 2), FakeForm::formGuid));

        final Object pinnedSource = new Object();
        final AtomicReference<Object> liveSource = new AtomicReference<>(pinnedSource);
        assertEquals(
                snapshot,
                EditorKeyformWriteSupport.readSnapshot(
                        liveSource::get, pinnedSource, () -> snapshot, EditorKeyformWriteSupportTest::stale));
        liveSource.set(new Object());
        assertThrows(
                IllegalStateException.class,
                () -> EditorKeyformWriteSupport.readSnapshot(
                        liveSource::get, pinnedSource, () -> snapshot, EditorKeyformWriteSupportTest::stale));

        final Selection selection = EditorKeyformSelectionSupport.select(
                axes, cells, morphFormGuids(snapshot), List.of(new CoordinateView("param-x", 1f)), "Drawable", false);
        final Object pinnedForm = new Object();
        final AtomicReference<FakeSnapshot> liveSnapshot = new AtomicReference<>(snapshot);
        final AtomicReference<Object> liveForm = new AtomicReference<>(pinnedForm);
        assertEquals(
                snapshot,
                EditorKeyformWriteSupport.requireCurrentSnapshot(
                        snapshot,
                        liveSnapshot::get,
                        EditorKeyformWriteSupportTest::sameLayout,
                        EditorKeyformWriteSupportTest::axisViews,
                        EditorKeyformWriteSupportTest::cellViews,
                        EditorKeyformWriteSupportTest::morphFormGuids,
                        selection,
                        "Drawable",
                        guid -> liveForm.get(),
                        pinnedForm,
                        EditorKeyformWriteSupportTest::stale));

        // Stale native form identity triggers stale exception.
        liveForm.set(new Object());
        assertThrows(
                IllegalStateException.class,
                () -> EditorKeyformWriteSupport.requireCurrentSnapshot(
                        snapshot,
                        liveSnapshot::get,
                        EditorKeyformWriteSupportTest::sameLayout,
                        EditorKeyformWriteSupportTest::axisViews,
                        EditorKeyformWriteSupportTest::cellViews,
                        EditorKeyformWriteSupportTest::morphFormGuids,
                        selection,
                        "Drawable",
                        guid -> liveForm.get(),
                        pinnedForm,
                        EditorKeyformWriteSupportTest::stale));

        // Stale layout triggers stale exception.
        liveForm.set(pinnedForm);
        liveSnapshot.set(new FakeSnapshot(
                "changed-layout", snapshot.axes(), snapshot.cells(), snapshot.forms(), snapshot.morphs()));
        assertThrows(
                IllegalStateException.class,
                () -> EditorKeyformWriteSupport.requireCurrentSnapshot(
                        snapshot,
                        liveSnapshot::get,
                        EditorKeyformWriteSupportTest::sameLayout,
                        EditorKeyformWriteSupportTest::axisViews,
                        EditorKeyformWriteSupportTest::cellViews,
                        EditorKeyformWriteSupportTest::morphFormGuids,
                        selection,
                        "Drawable",
                        guid -> liveForm.get(),
                        pinnedForm,
                        EditorKeyformWriteSupportTest::stale));

        assertEquals(
                "f-right",
                EditorKeyformWriteSupport.requireFormByGuid(
                                snapshot.forms(), FakeForm::formGuid, "f-right", EditorKeyformWriteSupportTest::stale)
                        .formGuid());
        assertThrows(
                IllegalStateException.class,
                () -> EditorKeyformWriteSupport.requireFormByGuid(
                        snapshot.forms(), FakeForm::formGuid, "missing", EditorKeyformWriteSupportTest::stale));

        assertEquals(
                List.of(new FakeCoord("param-x", 1f)),
                EditorKeyformWriteSupport.readCoordinates("Drawable", () -> {}, selection, FakeCoord::new));
        assertEquals(
                "f-right",
                EditorKeyformWriteSupport.readFormSnapshot(
                                "Drawable",
                                () -> snapshot,
                                s -> EditorKeyformWriteSupport.requireFormByGuid(
                                        s.forms(), FakeForm::formGuid, "f-right", EditorKeyformWriteSupportTest::stale))
                        .formGuid());
        assertFalse(
                EditorKeyformWriteSupport.isDefaultKeyform("Drawable", () -> {}, Optional.of("f-default"), selection));
        assertTrue(EditorKeyformWriteSupport.isDefaultKeyform("Drawable", () -> {}, Optional.of("f-right"), selection));
    }

    @Test
    void drawableSinglePropertyWritesRespectDefaultKeyformPoliciesAndNoOps() {
        final VerifiedMemberResolver resolver = drawableResolver();
        final FakeNativeDrawableForm nativeForm =
                new FakeNativeDrawableForm(500, 0.75f, new Color(1f, 1f, 1f, 1f), new Color(0f, 0f, 0f, 1f));
        final AtomicReference<FakeSnapshot> live = new AtomicReference<>(baseSnapshot());
        final List<String> recordedWrites = new ArrayList<>();
        final AtomicBoolean defaultLocked = new AtomicBoolean(true);

        // Policy A (ArtMesh-style): default keyform write checks lock and succeeds once unlocked.
        final DrawableSingleWriteSession<FakeSnapshot> lockCheckedDefaultSession = new DrawableSingleWriteSession<>(
                resolver,
                nativeForm,
                "f-default",
                () -> {},
                () -> {},
                () -> {},
                () -> {},
                () -> {
                    if (defaultLocked.get()) {
                        throw new UnsupportedOperationException("default keyform is locked");
                    }
                },
                live::get,
                (before, expected, property, label, mutation, restoreOpacity, restoreColor) -> {
                    recordedWrites.add(property + "|" + label + "|" + restoreOpacity + "|" + restoreColor);
                    mutation.run();
                    live.set(expected);
                });

        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorKeyformWriteSupport.setDrawOrder(ADAPTER, lockCheckedDefaultSession, 600));
        assertEquals(500, nativeForm.drawOrder);
        assertTrue(recordedWrites.isEmpty());

        defaultLocked.set(false);
        EditorKeyformWriteSupport.setDrawOrder(ADAPTER, lockCheckedDefaultSession, 600);
        assertEquals(600, nativeForm.drawOrder);
        assertEquals(List.of("drawOrder|Set Drawable keyform draw order|false|false"), recordedWrites);

        // Equal draw order is a no-op.
        EditorKeyformWriteSupport.setDrawOrder(ADAPTER, lockCheckedDefaultSession, 600);
        assertEquals(1, recordedWrites.size());

        // Policy B (ArtPath-style): default keyform write is unconditionally denied.
        final DrawableSingleWriteSession<FakeSnapshot> deniedDefaultSession = new DrawableSingleWriteSession<>(
                resolver,
                nativeForm,
                "f-default",
                () -> {},
                () -> {},
                () -> {},
                () -> {},
                () -> EditorKeyformSelectionSupport.requireNotDefaultForm(
                        Optional.of("f-default"), "f-default", "default keyform denied"),
                live::get,
                (before, expected, property, label, mutation, restoreOpacity, restoreColor) ->
                        recordedWrites.add("unexpected"));

        final UnsupportedOperationException denied = assertThrows(
                UnsupportedOperationException.class,
                () -> EditorKeyformWriteSupport.setOpacity(ADAPTER, deniedDefaultSession, 0.5f));
        assertEquals("default keyform denied", denied.getMessage());
        assertEquals(1, recordedWrites.size());

        // Non-default opacity, multiply color, and screen color writes succeed and validate bounds.
        final DrawableSingleWriteSession<FakeSnapshot> nonDefaultSession = new DrawableSingleWriteSession<>(
                resolver,
                nativeForm,
                "f-right",
                () -> {},
                () -> {},
                () -> {},
                () -> {},
                () -> {},
                live::get,
                (before, expected, property, label, mutation, restoreOpacity, restoreColor) -> {
                    recordedWrites.add(property + "|" + label + "|" + restoreOpacity + "|" + restoreColor);
                    mutation.run();
                    live.set(expected);
                });

        assertThrows(
                IllegalArgumentException.class,
                () -> EditorKeyformWriteSupport.setDrawOrder(ADAPTER, nonDefaultSession, 1001));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorKeyformWriteSupport.setOpacity(ADAPTER, nonDefaultSession, 1.5f));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorKeyformWriteSupport.setMultiplyColor(
                        ADAPTER, nonDefaultSession, new Color(2f, 0f, 0f, 1f)));

        EditorKeyformWriteSupport.setOpacity(ADAPTER, nonDefaultSession, 0.4f);
        assertEquals(0.4f, nativeForm.opacity);
        final Color multiply = new Color(0.2f, 0.3f, 0.4f, 1f);
        EditorKeyformWriteSupport.setMultiplyColor(ADAPTER, nonDefaultSession, multiply);
        assertEquals(multiply, nativeForm.multiplyColor.toColor());
        final Color screen = new Color(0.1f, 0.2f, 0.3f, 1f);
        EditorKeyformWriteSupport.setScreenColor(ADAPTER, nonDefaultSession, screen);
        assertEquals(screen, nativeForm.screenColor.toColor());

        assertEquals(
                List.of(
                        "drawOrder|Set Drawable keyform draw order|false|false",
                        "opacity|Set Drawable keyform opacity|true|false",
                        "multiplyColor|Set Drawable keyform multiply color|false|true",
                        "screenColor|Set Drawable keyform screen color|false|true"),
                recordedWrites);

        // Unknown stored color throws UnsupportedOperationException.
        final List<FakeForm> unknownColorForms = EditorKeyformWriteSupport.replaceForm(
                live.get().forms(),
                FakeForm::formGuid,
                "f-right",
                f -> new FakeForm(
                        f.formGuid(), f.geometryTag(), f.drawOrder(), f.opacity(), Optional.empty(), Optional.empty()));
        live.set(ADAPTER.withForms().apply(live.get(), unknownColorForms));
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorKeyformWriteSupport.setMultiplyColor(ADAPTER, nonDefaultSession, multiply));
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorKeyformWriteSupport.setScreenColor(ADAPTER, nonDefaultSession, screen));
    }

    @Test
    void restoreSnapshotAbortsOnUnprotectedDriftAndSupportsBatchRollback() {
        final VerifiedMemberResolver resolver = drawableResolver();
        final FakeSnapshot before = baseSnapshot();
        final Map<String, FakeNativeDrawableForm> nativeForms = Map.of(
                "f-left",
                        new FakeNativeDrawableForm(
                                100, 0.2f, new Color(0.9f, 0.9f, 0.9f, 1f), new Color(0.1f, 0.1f, 0.1f, 1f)),
                "f-default",
                        new FakeNativeDrawableForm(500, 0.75f, new Color(1f, 1f, 1f, 1f), new Color(0f, 0f, 0f, 1f)),
                "f-right",
                        new FakeNativeDrawableForm(
                                900, 0.1f, new Color(0.2f, 0.2f, 0.2f, 1f), new Color(0.8f, 0.8f, 0.8f, 1f)),
                "f-morph",
                        new FakeNativeDrawableForm(500, 0.75f, new Color(1f, 1f, 1f, 1f), new Color(0f, 0f, 0f, 1f)));

        final EditorKeyformWriter nonParentWriter = (form, property, label, mutation, applied, comp, restored) -> {};
        final EditorKeyformWriter parentOwnerWriter = new EditorKeyformWriter() {
            @Override
            public void write(
                    final Object form,
                    final String property,
                    final String label,
                    final Runnable mutation,
                    final java.util.function.BooleanSupplier applied,
                    final Runnable compensation,
                    final java.util.function.BooleanSupplier restored) {}

            @Override
            public boolean ownsParentRecovery() {
                return true;
            }
        };

        // 1. Unprotected drift on default form aborts recovery when writer does not own parent recovery.
        final List<FakeForm> driftedDefaultForms = EditorKeyformWriteSupport.replaceForm(
                before.forms(),
                FakeForm::formGuid,
                "f-default",
                f -> new FakeForm(f.formGuid(), 99, 777, Optional.of(0.1f), f.multiplyColor(), f.screenColor()));
        final FakeSnapshot driftedDefault = ADAPTER.withForms().apply(before, driftedDefaultForms);
        final AtomicInteger geometryRestores = new AtomicInteger();

        EditorKeyformWriteSupport.restoreDrawableSnapshot(
                nonParentWriter,
                resolver,
                ADAPTER,
                before,
                () -> driftedDefault,
                Optional.of("f-default"),
                Set.of("f-right"),
                nativeForms::get,
                true,
                true,
                (old, current) -> {
                    if (old.geometryTag() != current.geometryTag()) {
                        geometryRestores.incrementAndGet();
                    }
                });
        assertEquals(0, geometryRestores.get());
        assertEquals(900, nativeForms.get("f-right").drawOrder);

        // 2. Stale layout during rollback throws stale exception.
        final FakeSnapshot staleLayout =
                new FakeSnapshot("other-layout", before.axes(), before.cells(), before.forms(), before.morphs());
        assertThrows(
                IllegalStateException.class,
                () -> EditorKeyformWriteSupport.restoreDrawableSnapshot(
                        nonParentWriter,
                        resolver,
                        ADAPTER,
                        before,
                        () -> staleLayout,
                        Optional.of("f-default"),
                        Set.of("f-right"),
                        nativeForms::get,
                        true,
                        true,
                        (old, current) -> {}));

        // 3. Batch rollback restores multiple mutated ordinary forms (geometry + drawOrder + opacity + colors).
        final FakeSnapshot mutatedBatch = new FakeSnapshot(
                before.layoutId(),
                before.axes(),
                before.cells(),
                List.of(
                        new FakeForm(
                                "f-left",
                                11,
                                100,
                                Optional.of(0.2f),
                                Optional.of(new Color(0.9f, 0.9f, 0.9f, 1f)),
                                Optional.of(new Color(0.1f, 0.1f, 0.1f, 1f))),
                        before.forms().get(1),
                        new FakeForm(
                                "f-right",
                                22,
                                900,
                                Optional.of(0.1f),
                                Optional.of(new Color(0.2f, 0.2f, 0.2f, 1f)),
                                Optional.of(new Color(0.8f, 0.8f, 0.8f, 1f))),
                        before.forms().get(3)),
                before.morphs());
        final List<String> restoredGeometryGuids = new ArrayList<>();

        EditorKeyformWriteSupport.restoreDrawableSnapshot(
                nonParentWriter,
                resolver,
                ADAPTER,
                before,
                () -> mutatedBatch,
                Optional.of("f-default"),
                Set.of("f-left", "f-right"),
                nativeForms::get,
                true,
                true,
                (old, current) -> {
                    if (old.geometryTag() != current.geometryTag()) {
                        restoredGeometryGuids.add(old.formGuid());
                    }
                });

        assertEquals(List.of("f-left", "f-right"), restoredGeometryGuids);
        assertEquals(500, nativeForms.get("f-left").drawOrder);
        assertEquals(0.75f, nativeForms.get("f-left").opacity);
        assertEquals(
                new Color(1f, 1f, 1f, 1f),
                nativeForms.get("f-left").multiplyColor.toColor());
        assertEquals(
                new Color(0f, 0f, 0f, 1f), nativeForms.get("f-left").screenColor.toColor());
        assertEquals(500, nativeForms.get("f-right").drawOrder);
        assertEquals(0.75f, nativeForms.get("f-right").opacity);
        assertEquals(
                new Color(1f, 1f, 1f, 1f),
                nativeForms.get("f-right").multiplyColor.toColor());
        assertEquals(
                new Color(0f, 0f, 0f, 1f),
                nativeForms.get("f-right").screenColor.toColor());

        // 4. Writer owning parent recovery does not abort on unprotected drift.
        final List<String> parentRestored = new ArrayList<>();
        EditorKeyformWriteSupport.restoreSnapshot(
                parentOwnerWriter,
                before,
                () -> driftedDefault,
                EditorKeyformWriteSupportTest::sameLayout,
                EditorKeyformWriteSupportTest::cellViews,
                EditorKeyformWriteSupportTest::morphFormGuids,
                Optional.of("f-default"),
                Set.of("f-right"),
                FakeSnapshot::forms,
                FakeForm::formGuid,
                EditorKeyformWriteSupportTest::stale,
                (old, current, restorable) -> {
                    if (!old.equals(current)) {
                        parentRestored.add(old.formGuid());
                    }
                    return true;
                });
        assertEquals(List.of("f-default"), parentRestored);
    }

    private static FakeSnapshot baseSnapshot() {
        final Color white = new Color(1f, 1f, 1f, 1f);
        final Color black = new Color(0f, 0f, 0f, 1f);
        return new FakeSnapshot(
                "layout-1",
                List.of(new FakeAxis("param-x", 0f, List.of(-1f, 0f, 1f))),
                List.of(
                        new FakeCell("f-left", List.of(new FakeCoord("param-x", -1f))),
                        new FakeCell("f-default", List.of(new FakeCoord("param-x", 0f))),
                        new FakeCell("f-right", List.of(new FakeCoord("param-x", 1f)))),
                List.of(
                        new FakeForm("f-left", 1, 500, Optional.of(0.75f), Optional.of(white), Optional.of(black)),
                        new FakeForm("f-default", 2, 500, Optional.of(0.75f), Optional.of(white), Optional.of(black)),
                        new FakeForm("f-right", 3, 500, Optional.of(0.75f), Optional.of(white), Optional.of(black)),
                        new FakeForm("f-morph", 4, 500, Optional.of(0.75f), Optional.of(white), Optional.of(black))),
                List.of(new FakeMorph("f-morph")));
    }

    private static List<AxisView> axisViews(final FakeSnapshot snapshot) {
        return EditorKeyformWriteSupport.axisViews(
                snapshot.axes(), FakeAxis::parameterGuid, FakeAxis::defaultValue, FakeAxis::keys);
    }

    private static List<CellView> cellViews(final FakeSnapshot snapshot) {
        return EditorKeyformWriteSupport.cellViews(
                snapshot.cells(),
                FakeCell::formGuid,
                FakeCell::coordinates,
                FakeCoord::parameterGuid,
                FakeCoord::value);
    }

    private static Set<String> morphFormGuids(final FakeSnapshot snapshot) {
        return EditorKeyformWriteSupport.morphFormGuids(snapshot.morphs(), FakeMorph::formGuid);
    }

    private static boolean sameLayout(final FakeSnapshot before, final FakeSnapshot after) {
        return before.layoutId().equals(after.layoutId())
                && before.axes().equals(after.axes())
                && before.cells().equals(after.cells())
                && before.morphs().equals(after.morphs())
                && EditorKeyformWriteSupport.sameFormGuidOrder(before.forms(), after.forms(), FakeForm::formGuid);
    }

    private static IllegalStateException stale() {
        return new IllegalStateException("fake drawable snapshot is stale");
    }

    private static VerifiedMemberResolver drawableResolver() {
        final List<StaticSelector> selectors = List.of(
                method(
                        "cubism.editor-model.drawable-form.set-draw-order",
                        FakeNativeDrawableForm.class,
                        "setDrawOrder",
                        int.class),
                method(
                        "cubism.editor-model.drawable-form.set-opacity",
                        FakeNativeDrawableForm.class,
                        "setOpacity",
                        float.class),
                method(
                        "cubism.editor-model.drawable-form.multiply-color",
                        FakeNativeDrawableForm.class,
                        "multiplyColor"),
                method("cubism.editor-model.drawable-form.screen-color", FakeNativeDrawableForm.class, "screenColor"),
                method("cubism.editor-model.float-color.set-red", FakeNativeColor.class, "setRed", float.class),
                method("cubism.editor-model.float-color.set-green", FakeNativeColor.class, "setGreen", float.class),
                method("cubism.editor-model.float-color.set-blue", FakeNativeColor.class, "setBlue", float.class),
                method("cubism.editor-model.float-color.set-alpha", FakeNativeColor.class, "setAlpha", float.class));
        return TestVerifiedResolvers.create(
                "5.3.04",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.keyform-write"),
                selectors,
                FakeNativeDrawableForm.class.getClassLoader());
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final Method m = owner.getMethod(name, params);
            return StaticSelector.method(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    org.objectweb.asm.Type.getMethodDescriptor(m),
                    StaticSelector.ACCESS_PUBLIC);
        } catch (NoSuchMethodException ex) {
            throw new AssertionError(ex);
        }
    }
}
