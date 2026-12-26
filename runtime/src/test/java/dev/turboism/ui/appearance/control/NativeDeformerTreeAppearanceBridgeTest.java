package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.ui.appearance.control.fixture.HiddenRowFixture;
import java.awt.Color;
import java.awt.Font;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NativeDeformerTreeAppearanceBridgeTest {
    private static final String STYLED_ID = "WarpA";
    private static final String PLAIN_ID = "WarpB";
    private static final long HOST_GENERATION = 41;
    private static final int LABEL_COLOR = 0x336699;
    private static final String PLUGIN_ID = "dev.turboism.test";
    private static final long PLUGIN_GENERATION = 3;
    private static final String OTHER_CONTENT = "other";
    private static final int PAINTED_CELLS = 512;
    private static final String COLD_ID = "WarpCold";

    @Test
    void scopeChangesAndPluginRemovalRestoreDetachedLabels() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, STYLED_ID, PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(LABEL_COLOR));
        NativeDeformerTreeAppearanceBridge.install(
                HOST_GENERATION, selectors(), new DeformerTreeControlAppearanceProvider(coordinator));
        final Row row = new Row(new DeformerSource(STYLED_ID));
        render(() -> {
            final JLabel label = new JLabel();
            final Color original = label.getForeground();
            NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false);
            assertEquals(new Color(LABEL_COLOR), label.getForeground());
            coordinator.reconcile(scope(OTHER_CONTENT, HOST_GENERATION));
            assertEquals(original, label.getForeground());
            NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false);
            assertEquals(original, label.getForeground());
            coordinator.reconcile(scope(HOST_GENERATION));
            NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false);
            assertEquals(new Color(LABEL_COLOR), label.getForeground());
            coordinator.removePlugin(PLUGIN_ID, PLUGIN_GENERATION);
            assertEquals(original, label.getForeground());
        });
    }

    @Test
    void unknownRowsRestoreOnlyTheirRendererWithoutRequestingAnotherPaint() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, STYLED_ID, PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(LABEL_COLOR));
        NativeDeformerTreeAppearanceBridge.install(
                HOST_GENERATION, selectors(), new DeformerTreeControlAppearanceProvider(coordinator));
        final JLabel styled = new JLabel();
        final AtomicInteger paints = new AtomicInteger();
        final JLabel unknown = new JLabel() {
            @Override
            public void repaint() {
                paints.incrementAndGet();
            }
        };
        render(() -> {
            NativeDeformerTreeAppearanceBridge.afterRender(
                    styled, new Row(new DeformerSource(STYLED_ID)), false, false);
            final JPanel container = new JPanel();
            container.add(unknown);
            final int before = paints.get();
            NativeDeformerTreeAppearanceBridge.afterRender(container, new Row(new Object()), false, false);
            assertEquals(new Color(LABEL_COLOR), styled.getForeground());
            NativeDeformerTreeAppearanceBridge.afterRender(
                    container, new Row(new DeformerSource(PLAIN_ID)), false, false);
            assertEquals(before, paints.get());
            final Color nativeColor = unknown.getForeground();
            NativeDeformerTreeAppearanceBridge.afterRender(
                    container, new Row(new DeformerSource(STYLED_ID)), false, false);
            assertEquals(new Color(LABEL_COLOR), unknown.getForeground());
            NativeDeformerTreeAppearanceBridge.afterRender(
                    container, new Row(new IllegalStateException()), false, false);
            assertEquals(nativeColor, unknown.getForeground());
            assertEquals(new Color(LABEL_COLOR), styled.getForeground());
            styled.setForeground(Color.BLUE);
            NativeDeformerTreeAppearanceBridge.afterRender(styled, new Row(new Object()), true, true);
            assertEquals(Color.BLUE, styled.getForeground());
        });
    }

    @Test
    void zeroOverridePaintsResolveNoHostMemberAtAll() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        NativeDeformerTreeAppearanceBridge.install(
                HOST_GENERATION, selectors(), new DeformerTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");
        final Color nativeForeground = label.getForeground();
        final Row row = new Row(new DeformerSource(STYLED_ID));

        final long lookupsBefore = NativeBridgeMemberCache.memberLookupCount();
        render(() -> {
            for (int cell = 0; cell < PAINTED_CELLS; cell++) {
                NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false);
            }
        });

        assertEquals(lookupsBefore, NativeBridgeMemberCache.memberLookupCount());
        assertEquals(nativeForeground, label.getForeground());
    }

    @Test
    void overlayPaintsResolveEachHostMemberOnceAcrossRepeatedCells() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(
                coordinator,
                COLD_ID,
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                color(LABEL_COLOR),
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                scope(HOST_GENERATION));
        NativeDeformerTreeAppearanceBridge.install(
                HOST_GENERATION, coldSelectors(), new DeformerTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");
        final Object row = new ColdRow(new ColdSource(COLD_ID));

        final long lookupsBefore = NativeBridgeMemberCache.memberLookupCount();
        final long resolutionsBefore = NativeBridgeMemberCache.coldResolutionCount();
        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false));
        final long resolutionsAfterFirstCell = NativeBridgeMemberCache.coldResolutionCount();
        assertEquals(new Color(LABEL_COLOR), label.getForeground());
        assertTrue(
                resolutionsAfterFirstCell > resolutionsBefore,
                "the first painted cell must resolve the host members it dispatches through");

        render(() -> {
            for (int cell = 0; cell < PAINTED_CELLS; cell++) {
                NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false);
            }
        });

        assertEquals(new Color(LABEL_COLOR), label.getForeground());
        assertTrue(
                NativeBridgeMemberCache.memberLookupCount() > lookupsBefore,
                "a styled row keeps dispatching through the cached members");
        assertEquals(resolutionsAfterFirstCell, NativeBridgeMemberCache.coldResolutionCount());
    }

    @Test
    void revokingEveryOverrideRestoresAllFiveNativeProperties() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, STYLED_ID, PaletteAppearanceCoordinator.Property.FONT_SIZE, 18.0F);
        register(coordinator, STYLED_ID, PaletteAppearanceCoordinator.Property.BOLD, true);
        register(coordinator, STYLED_ID, PaletteAppearanceCoordinator.Property.ITALIC, true);
        register(
                coordinator,
                STYLED_ID,
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                color(LABEL_COLOR),
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                scope(HOST_GENERATION));
        register(
                coordinator,
                STYLED_ID,
                PaletteAppearanceCoordinator.Property.BACKGROUND_COLOR,
                color(0x997755),
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                scope(HOST_GENERATION));
        NativeDeformerTreeAppearanceBridge.install(
                HOST_GENERATION, selectors(), new DeformerTreeControlAppearanceProvider(coordinator));

        final Color nativeForeground = new Color(0x22, 0x22, 0x22);
        final Color nativeBackground = new Color(0x11, 0x33, 0x55);
        final Font nativeFont = new Font("Dialog", Font.PLAIN, 11);
        final JLabel label = new JLabel("native");
        label.setForeground(nativeForeground);
        label.setBackground(nativeBackground);
        label.setFont(nativeFont);
        label.setOpaque(false);

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(
                label, new Row(new DeformerSource(STYLED_ID)), false, false));
        assertEquals(new Color(0x33, 0x66, 0x99), label.getForeground());
        assertEquals(new Color(0x99, 0x77, 0x55), label.getBackground());
        assertEquals(18.0F, label.getFont().getSize2D());
        assertEquals(Font.BOLD | Font.ITALIC, label.getFont().getStyle());
        assertEquals(true, label.isOpaque());

        render(() -> coordinator.removePlugin(PLUGIN_ID, PLUGIN_GENERATION));

        assertEquals(nativeForeground, label.getForeground());
        assertEquals(nativeBackground, label.getBackground());
        assertEquals(nativeFont, label.getFont());
        assertEquals(false, label.isOpaque());
        assertFalse(
                coordinator.hasActiveOverrides(HOST_GENERATION, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));
    }

    @AfterEach
    void clearBridge() {
        NativeDeformerTreeAppearanceBridge.clearForTesting();
    }

    @Test
    void resolvesOnlyDeformerRowsAndResetsReusedLabelsBeforeOptionalOverlay() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(0x336699));
        final DeformerTreeControlAppearanceProvider provider = new DeformerTreeControlAppearanceProvider(coordinator);
        NativeDeformerTreeAppearanceBridge.install(41, selectors(), provider);

        final JLabel reused = new JLabel("native");
        final Color nativeForeground = new Color(0x22, 0x22, 0x22);
        reused.setForeground(nativeForeground);
        final NativeContainer container = new NativeContainer(nativeForeground);
        container.add(reused);

        render(() -> assertSame(
                container,
                NativeDeformerTreeAppearanceBridge.afterRender(
                        container, new Row(new DeformerSource("WarpA")), false, false)));
        assertEquals(new Color(0x33, 0x66, 0x99), reused.getForeground());

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(
                container, new Row(new DeformerSource("WarpB")), false, false));
        assertEquals(nativeForeground, reused.getForeground());

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(container, new Row(new Object()), false, false));
        assertEquals(nativeForeground, reused.getForeground());
    }

    @Test
    void selectedAndFocusedRowsKeepForegroundOverlayAndNativeBackground() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(0x336699));
        NativeDeformerTreeAppearanceBridge.install(
                41, selectors(), new DeformerTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");
        final Color selectedBackground = new Color(0x44, 0x55, 0x66);
        label.setBackground(selectedBackground);

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(
                label, new Row(new DeformerSource("WarpA")), true, true));

        assertEquals(new Color(0x33, 0x66, 0x99), label.getForeground());
        assertEquals(selectedBackground, label.getBackground());
    }

    @Test
    void uninstallRestoresAllFiveNativePropertiesExactly() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.FONT_SIZE, 18.0F);
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.BOLD, true);
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.ITALIC, true);
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(0x336699));
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.BACKGROUND_COLOR, color(0x997755));
        NativeDeformerTreeAppearanceBridge.install(
                41, selectors(), new DeformerTreeControlAppearanceProvider(coordinator));

        final Color nativeForeground = new Color(0x22, 0x22, 0x22);
        final JLabel label = new JLabel("native");
        final Color nativeBackground = new Color(0x11, 0x33, 0x55);
        final Font nativeFont = new Font("Dialog", Font.PLAIN, 11);
        label.setForeground(nativeForeground);
        label.setBackground(nativeBackground);
        label.setFont(nativeFont);
        label.setOpaque(false);
        final JPanel container = new JPanel();
        container.add(label);

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(
                container, new Row(new DeformerSource("WarpA")), false, false));
        assertEquals(new Color(0x33, 0x66, 0x99), label.getForeground());
        assertEquals(new Color(0x99, 0x77, 0x55), label.getBackground());
        assertEquals("Dialog", label.getFont().getFamily());
        assertEquals(18.0F, label.getFont().getSize2D());
        assertEquals(Font.BOLD | Font.ITALIC, label.getFont().getStyle());
        assertEquals(true, label.isOpaque());

        render(NativeDeformerTreeAppearanceBridge::uninstall);
        assertEquals(nativeForeground, label.getForeground());
        assertEquals(nativeBackground, label.getBackground());
        assertEquals(nativeFont, label.getFont());
        assertEquals(false, label.isOpaque());
    }

    @Test
    void resolvesPublicAccessorDeclaredOnNonPublicRowOwner() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, "WarpA", PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(0x336699));
        final Object row = HiddenRowFixture.row("WarpA");
        NativeDeformerTreeAppearanceBridge.install(
                41,
                new NativeDeformerTreeAppearanceBridge.Selectors(
                        row.getClass().getName().replace('.', '/'),
                        "source",
                        HiddenRowFixture.PublicSource.class.getName().replace('.', '/'),
                        "getId",
                        HiddenRowFixture.PublicSource.class.getName().replace('.', '/'),
                        "getId",
                        "getIdString",
                        row.getClass().getClassLoader()),
                new DeformerTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(label, row, false, false));

        assertEquals(new Color(0x33, 0x66, 0x99), label.getForeground());
    }

    @Test
    void artMeshRowsResolveIdsThroughTheArtMeshBranch() throws Exception {
        final PaletteAppearanceCoordinator coordinator = coordinator();
        register(coordinator, "ArtMeshA", PaletteAppearanceCoordinator.Property.TEXT_COLOR, color(0x66AA33));
        NativeDeformerTreeAppearanceBridge.install(
                41,
                new NativeDeformerTreeAppearanceBridge.Selectors(
                        Row.class.getName().replace('.', '/'),
                        "source",
                        DeformerSource.class.getName().replace('.', '/'),
                        "getId",
                        DrawableSource.class.getName().replace('.', '/'),
                        "getId",
                        "getIdString",
                        Row.class.getClassLoader()),
                new DeformerTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");

        render(() -> NativeDeformerTreeAppearanceBridge.afterRender(
                label, new Row(new DrawableSource("ArtMeshA")), false, false));

        assertEquals(new Color(0x66, 0xAA, 0x33), label.getForeground());
    }

    private static PaletteAppearanceCoordinator coordinator() {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        coordinator.reconcile(scope(41));
        return coordinator;
    }

    private static void register(
            final PaletteAppearanceCoordinator coordinator,
            final String id,
            final PaletteAppearanceCoordinator.Property property,
            final Object value) {
        register(
                coordinator,
                id,
                property,
                value,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                scope(HOST_GENERATION));
    }

    private static void register(
            final PaletteAppearanceCoordinator coordinator,
            final String id,
            final PaletteAppearanceCoordinator.Property property,
            final Object value,
            final PaletteAppearanceCoordinator.Palette palette,
            final PaletteAppearanceCoordinator.Scope scope) {
        coordinator.register(PLUGIN_ID, PLUGIN_GENERATION, scope, palette, id, property, value);
    }

    private static UiColor color(final int rgb) {
        return new UiColor(((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F, 1.0F);
    }

    private static PaletteAppearanceCoordinator.Scope scope(final long hostGeneration) {
        return scope("content", hostGeneration);
    }

    private static PaletteAppearanceCoordinator.Scope scope(final String content, final long hostGeneration) {
        return new PaletteAppearanceCoordinator.Scope(content, 1, "model", 1, hostGeneration, 1);
    }

    private static NativeDeformerTreeAppearanceBridge.Selectors selectors() {
        return new NativeDeformerTreeAppearanceBridge.Selectors(
                Row.class.getName().replace('.', '/'),
                "source",
                DeformerSource.class.getName().replace('.', '/'),
                "getId",
                DrawableSource.class.getName().replace('.', '/'),
                "getId",
                "getIdString",
                Row.class.getClassLoader());
    }

    private static NativeDeformerTreeAppearanceBridge.Selectors coldSelectors() {
        return new NativeDeformerTreeAppearanceBridge.Selectors(
                ColdRow.class.getName().replace('.', '/'),
                "source",
                ColdSource.class.getName().replace('.', '/'),
                "getId",
                ColdSource.class.getName().replace('.', '/'),
                "getId",
                "getIdString",
                ColdRow.class.getClassLoader());
    }

    private static void render(final Runnable action) throws Exception {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable throwable) {
                failure.set(throwable);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    static final class ColdRow {
        private final Object value;

        ColdRow(final Object value) {
            this.value = value;
        }

        public Object source() {
            return value;
        }
    }

    public static final class ColdSource {
        private final ColdId id;

        ColdSource(final String id) {
            this.id = new ColdId(id);
        }

        public ColdId getId() {
            return id;
        }
    }

    record ColdId(String value) {
        public String getIdString() {
            return value;
        }
    }

    static final class Row {
        private final Object value;

        Row(final Object value) {
            this.value = value;
        }

        public Object source() {
            if (value instanceof RuntimeException failure) throw failure;
            return value;
        }
    }

    public static final class DeformerSource {
        private final Id id;

        DeformerSource(final String id) {
            this.id = new Id(id);
        }

        public Id getId() {
            return id;
        }
    }

    public static final class DrawableSource {
        private final Id id;

        DrawableSource(final String id) {
            this.id = new Id(id);
        }

        public Id getId() {
            return id;
        }
    }

    public record Id(String value) {
        public String getIdString() {
            return value;
        }
    }

    private static final class NativeContainer extends JPanel {
        private final Color nativeForeground;

        private NativeContainer(final Color nativeForeground) {
            this.nativeForeground = nativeForeground;
        }

        @Override
        public void setForeground(final Color foreground) {
            super.setForeground(foreground);
            if (getComponentCount() > 0 && getComponent(0) instanceof JLabel label) {
                label.setForeground(foreground == null ? nativeForeground : foreground);
            }
        }
    }
}
