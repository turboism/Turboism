package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.Color;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JLabel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NativeDeformerControlRowAppearanceBridgeTest {
    private static final long HOST_GENERATION = 23;
    private static final int PAINTED_CELLS = 512;
    private static final int LABEL_COLOR = 0x336699;
    private static final String STYLED_ID = "WarpA";

    @AfterEach
    void clearBridge() {
        NativeDeformerControlRowAppearanceBridge.clearForTesting();
    }

    @Test
    void zeroOverridePaintsResolveNoHostMemberAtAll() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        coordinator.reconcile(scope());
        NativeDeformerControlRowAppearanceBridge.install(
                HOST_GENERATION, selectors(), new DeformerControlRowAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");
        final Color nativeForeground = label.getForeground();
        final Renderer renderer = new Renderer(new Row[] {new Row(new Deformer(STYLED_ID))});

        final long lookupsBefore = NativeBridgeMemberCache.memberLookupCount();
        render(() -> {
            for (int cell = 0; cell < PAINTED_CELLS; cell++) {
                NativeDeformerControlRowAppearanceBridge.afterRender(label, renderer, 0);
            }
        });

        assertEquals(lookupsBefore, NativeBridgeMemberCache.memberLookupCount());
        assertEquals(nativeForeground, label.getForeground());
    }

    @Test
    void styledCellsResolveEachHostMemberOnceAndKeepTheOverlay() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        coordinator.reconcile(scope());
        coordinator.register(
                "plugin",
                1,
                scope(),
                PaletteAppearanceCoordinator.Palette.DEFORMER,
                STYLED_ID,
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0x33 / 255.0F, 0x66 / 255.0F, 0x99 / 255.0F, 1.0F));
        NativeDeformerControlRowAppearanceBridge.install(
                HOST_GENERATION, coldSelectors(), new DeformerControlRowAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");
        final ColdRenderer renderer = new ColdRenderer(new ColdRow[] {new ColdRow(new ColdDeformer(STYLED_ID))});

        final long resolutionsBefore = NativeBridgeMemberCache.coldResolutionCount();
        render(() -> NativeDeformerControlRowAppearanceBridge.afterRender(label, renderer, 0));
        final long resolutionsAfterFirstCell = NativeBridgeMemberCache.coldResolutionCount();
        assertEquals(new Color(LABEL_COLOR), label.getForeground());
        assertTrue(
                resolutionsAfterFirstCell > resolutionsBefore,
                "the first painted cell must resolve the host members it dispatches through");

        render(() -> {
            for (int cell = 0; cell < PAINTED_CELLS; cell++) {
                NativeDeformerControlRowAppearanceBridge.afterRender(label, renderer, 0);
            }
        });

        assertEquals(new Color(LABEL_COLOR), label.getForeground());
        assertEquals(resolutionsAfterFirstCell, NativeBridgeMemberCache.coldResolutionCount());
    }

    @Test
    void revokingTheOverrideRestoresTheNativeRowAndStopsResolving() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        coordinator.reconcile(scope());
        final var registration = coordinator.register(
                "plugin",
                1,
                scope(),
                PaletteAppearanceCoordinator.Palette.DEFORMER,
                STYLED_ID,
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0x33 / 255.0F, 0x66 / 255.0F, 0x99 / 255.0F, 1.0F));
        NativeDeformerControlRowAppearanceBridge.install(
                HOST_GENERATION, selectors(), new DeformerControlRowAppearanceProvider(coordinator));
        final JLabel label = new JLabel("native");
        final Color nativeForeground = new Color(0x22, 0x22, 0x22);
        label.setForeground(nativeForeground);
        final Renderer renderer = new Renderer(new Row[] {new Row(new Deformer(STYLED_ID))});

        render(() -> NativeDeformerControlRowAppearanceBridge.afterRender(label, renderer, 0));
        assertEquals(new Color(LABEL_COLOR), label.getForeground());

        render(registration::close);
        // The coordinator's change notification restores on the event dispatch thread, not inline.
        render(() -> {});
        assertEquals(nativeForeground, label.getForeground());
        assertFalse(coordinator.hasActiveOverrides(HOST_GENERATION, PaletteAppearanceCoordinator.Palette.DEFORMER));

        final long lookupsBefore = NativeBridgeMemberCache.memberLookupCount();
        render(() -> NativeDeformerControlRowAppearanceBridge.afterRender(label, renderer, 0));
        assertEquals(nativeForeground, label.getForeground());
        assertEquals(lookupsBefore, NativeBridgeMemberCache.memberLookupCount());
    }

    private static PaletteAppearanceCoordinator.Scope scope() {
        return new PaletteAppearanceCoordinator.Scope("content", 1, "model", 1, HOST_GENERATION, 1);
    }

    private static NativeDeformerControlRowAppearanceBridge.Selectors selectors() {
        return new NativeDeformerControlRowAppearanceBridge.Selectors(
                Renderer.class.getName().replace('.', '/'),
                "outer",
                Outer.class.getName().replace('.', '/'),
                "tree",
                Tree.class.getName().replace('.', '/'),
                "getPathForRow",
                Row.class.getName().replace('.', '/'),
                "source",
                Deformer.class.getName().replace('.', '/'),
                "getId",
                "getIdString",
                Renderer.class.getClassLoader());
    }

    private static NativeDeformerControlRowAppearanceBridge.Selectors coldSelectors() {
        return new NativeDeformerControlRowAppearanceBridge.Selectors(
                ColdRenderer.class.getName().replace('.', '/'),
                "outer",
                ColdOuter.class.getName().replace('.', '/'),
                "tree",
                ColdTree.class.getName().replace('.', '/'),
                "getPathForRow",
                ColdRow.class.getName().replace('.', '/'),
                "source",
                ColdDeformer.class.getName().replace('.', '/'),
                "getId",
                "getIdString",
                ColdRenderer.class.getClassLoader());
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

    static final class Renderer {
        private final Outer outer;

        Renderer(final Row[] rows) {
            this.outer = new Outer(new Tree(rows));
        }
    }

    public static final class Outer {
        private final Tree tree;

        Outer(final Tree tree) {
            this.tree = tree;
        }

        public static Tree tree(final Outer outer) {
            return outer.tree;
        }
    }

    public static final class Tree {
        private final Row[] rows;

        Tree(final Row[] rows) {
            this.rows = rows;
        }

        public Path getPathForRow(final int row) {
            return new Path(rows[row]);
        }
    }

    public static final class Path {
        private final Object component;

        Path(final Object component) {
            this.component = component;
        }

        public Object getLastPathComponent() {
            return component;
        }
    }

    static final class Row {
        private final Object value;

        Row(final Object value) {
            this.value = value;
        }

        public Object source() {
            return value;
        }
    }

    public static final class Deformer {
        private final Id id;

        Deformer(final String id) {
            this.id = new Id(id);
        }

        public Id getId() {
            return id;
        }
    }

    record Id(String value) {
        public String getIdString() {
            return value;
        }
    }

    static final class ColdRenderer {
        private final ColdOuter outer;

        ColdRenderer(final ColdRow[] rows) {
            this.outer = new ColdOuter(new ColdTree(rows));
        }
    }

    public static final class ColdOuter {
        private final ColdTree tree;

        ColdOuter(final ColdTree tree) {
            this.tree = tree;
        }

        public static ColdTree tree(final ColdOuter outer) {
            return outer.tree;
        }
    }

    public static final class ColdTree {
        private final ColdRow[] rows;

        ColdTree(final ColdRow[] rows) {
            this.rows = rows;
        }

        public ColdPath getPathForRow(final int row) {
            return new ColdPath(rows[row]);
        }
    }

    public static final class ColdPath {
        private final Object component;

        ColdPath(final Object component) {
            this.component = component;
        }

        public Object getLastPathComponent() {
            return component;
        }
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

    public static final class ColdDeformer {
        private final ColdId id;

        ColdDeformer(final String id) {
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
}
