package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.Color;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import javax.swing.JLabel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NativePartTreeAppearanceBridgeTest {
    private static final int PAINTED_CELLS = 512;

    @AfterEach
    void clear() {
        NativePartTreeAppearanceBridge.clearForTesting();
    }

    @Test
    void zeroOverridePaintsResolveNoHostMemberAtAll() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        coordinator.reconcile(scope(7));
        NativePartTreeAppearanceBridge.install(7, selectors(), new PartTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);
        final Node node = new Node(new PartSource("PartA", List.of()));

        final long lookupsBefore = NativeBridgeMemberCache.memberLookupCount();
        render(() -> {
            for (int cell = 0; cell < PAINTED_CELLS; cell++) {
                NativePartTreeAppearanceBridge.afterRender(label, node);
            }
        });

        assertEquals(lookupsBefore, NativeBridgeMemberCache.memberLookupCount());
        assertEquals(Color.BLACK, label.getForeground());
    }

    @Test
    void partRowsAreStyledWithoutReadingTheUnusedChildrenAccessor() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope = scope(7);
        coordinator.reconcile(scope);
        register(coordinator, scope, "PartA", 0x112233);
        NativePartTreeAppearanceBridge.install(
                7, hostileSelectors(), new PartTreeControlAppearanceProvider(coordinator));
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);

        render(() -> NativePartTreeAppearanceBridge.afterRender(label, new Node(new HostileChildrenSource("PartA"))));

        assertEquals(new Color(0x11, 0x22, 0x33), label.getForeground());
    }

    @Test
    void lookAlikeNodesFromAForeignClassLoaderAreIgnored() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope = scope(7);
        coordinator.reconcile(scope);
        register(coordinator, scope, "PartA", 0x112233);
        NativePartTreeAppearanceBridge.install(7, selectors(), new PartTreeControlAppearanceProvider(coordinator));
        final Class<?> foreignNode =
                new IsolatedLoader(Node.class.getName(), readClassBytes()).loadClass(Node.class.getName());
        assertTrue(foreignNode != Node.class);
        final java.lang.reflect.Constructor<?> constructor = foreignNode.getDeclaredConstructor(Object.class);
        assertTrue(constructor.trySetAccessible());
        final Object node = constructor.newInstance(new PartSource("PartA", List.of()));
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);

        render(() -> NativePartTreeAppearanceBridge.afterRender(label, node));
        assertEquals(Color.BLACK, label.getForeground());

        render(() -> NativePartTreeAppearanceBridge.afterRender(label, new Node(new PartSource("PartA", List.of()))));
        assertEquals(new Color(0x11, 0x22, 0x33), label.getForeground());
    }

    @Test
    void partLabelsAndFoldersSharePartPaletteAndRestoreReusedLabel() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope = scope(7);
        coordinator.reconcile(scope);
        register(coordinator, scope, "PartA", 0x112233);
        register(coordinator, scope, "FolderA", 0x445566);
        final PartTreeControlAppearanceProvider provider = new PartTreeControlAppearanceProvider(coordinator);
        NativePartTreeAppearanceBridge.install(7, selectors(), provider);
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);

        render(() -> NativePartTreeAppearanceBridge.afterRender(label, new Node(new PartSource("PartA", List.of()))));
        assertEquals(new Color(0x11, 0x22, 0x33), label.getForeground());
        render(() -> NativePartTreeAppearanceBridge.afterRender(
                label, new Node(new PartSource("FolderA", List.of("child")))));
        assertEquals(new Color(0x44, 0x55, 0x66), label.getForeground());
        render(() -> NativePartTreeAppearanceBridge.afterRender(label, new Node(new OtherSource())));
        assertEquals(Color.BLACK, label.getForeground());
    }

    @Test
    void deformerAndArtMeshRowsResolveDeformerPartPalette() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope = scope(7);
        coordinator.reconcile(scope);
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                color(0x336699));
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                "ArtMeshA",
                PaletteAppearanceCoordinator.Property.BACKGROUND_COLOR,
                color(0x99CC22));
        final PartTreeControlAppearanceProvider provider = new PartTreeControlAppearanceProvider(coordinator);
        NativePartTreeAppearanceBridge.install(7, selectors(), provider);
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);

        render(() -> NativePartTreeAppearanceBridge.afterRender(label, new Node(new DeformerSource("WarpA"))));
        assertEquals(new Color(0x33, 0x66, 0x99), label.getForeground());

        render(() -> NativePartTreeAppearanceBridge.afterRender(label, new Node(new ArtMeshSource("ArtMeshA"))));
        assertEquals(new Color(0x99, 0xCC, 0x22), label.getBackground());
    }

    private static void register(
            final PaletteAppearanceCoordinator coordinator,
            final PaletteAppearanceCoordinator.Scope scope,
            final String id,
            final int rgb) {
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.PART,
                id,
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                color(rgb));
    }

    private static UiColor color(final int rgb) {
        return new UiColor(((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F, 1.0F);
    }

    private static PaletteAppearanceCoordinator.Scope scope(final long hostGeneration) {
        return new PaletteAppearanceCoordinator.Scope("content", 1, "model", 1, hostGeneration, 1);
    }

    private static NativePartTreeAppearanceBridge.Selectors hostileSelectors() {
        return new NativePartTreeAppearanceBridge.Selectors(
                Node.class.getName().replace('.', '/'),
                "source",
                HostileChildrenSource.class.getName().replace('.', '/'),
                DeformerSource.class.getName().replace('.', '/'),
                ArtMeshSource.class.getName().replace('.', '/'),
                "getId",
                "getIdString",
                "getChildren",
                Node.class.getClassLoader());
    }

    private static byte[] readClassBytes() throws Exception {
        try (InputStream stream = NativePartTreeAppearanceBridgeTest.class.getResourceAsStream(
                "NativePartTreeAppearanceBridgeTest$Node.class")) {
            return Objects.requireNonNull(stream, "Node class bytes").readAllBytes();
        }
    }

    private static NativePartTreeAppearanceBridge.Selectors selectors() {
        return new NativePartTreeAppearanceBridge.Selectors(
                Node.class.getName().replace('.', '/'),
                "source",
                PartSource.class.getName().replace('.', '/'),
                DeformerSource.class.getName().replace('.', '/'),
                ArtMeshSource.class.getName().replace('.', '/'),
                "getId",
                "getIdString",
                "getChildren",
                Node.class.getClassLoader());
    }

    private static void render(final Runnable action) throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(action);
    }

    static final class Node {
        private final Object source;

        Node(final Object source) {
            this.source = source;
        }

        public Object source() {
            return source;
        }
    }

    public static final class DeformerSource {
        private final Object id;

        DeformerSource(final String id) {
            this.id = new Id(id);
        }

        public Object getId() {
            return id;
        }

        public List<?> getChildren() {
            return List.of();
        }
    }

    public static final class ArtMeshSource {
        private final Object id;

        ArtMeshSource(final String id) {
            this.id = new Id(id);
        }

        public Object getId() {
            return id;
        }

        public List<?> getChildren() {
            return List.of();
        }
    }

    static final class PartSource {
        private final Object id;
        private final List<?> children;

        PartSource(final String id, final List<?> children) {
            this.id = new Id(id);
            this.children = children;
        }

        public Object getId() {
            return id;
        }

        public List<?> getChildren() {
            return children;
        }
    }

    static final class OtherSource {}

    static final class HostileChildrenSource {
        private final Object id;

        HostileChildrenSource(final String id) {
            this.id = new Id(id);
        }

        public Object getId() {
            return id;
        }

        public Object getChildren() {
            throw new IllegalStateException("folder-ness is not consumed by the provider");
        }
    }

    /** Defines one copy of a test class outside the host loader, to prove the loader check. */
    private static final class IsolatedLoader extends ClassLoader {
        private final String binaryName;
        private final byte[] bytes;

        private IsolatedLoader(final String binaryName, final byte[] bytes) {
            super(ClassLoader.getPlatformClassLoader());
            this.binaryName = Objects.requireNonNull(binaryName, "binaryName");
            this.bytes = Objects.requireNonNull(bytes, "bytes");
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (!name.equals(binaryName)) return super.loadClass(name, resolve);
            synchronized (this) {
                Class<?> defined = findLoadedClass(name);
                if (defined == null) defined = defineClass(name, bytes, 0, bytes.length);
                if (resolve) resolveClass(defined);
                return defined;
            }
        }
    }

    record Id(String value) {
        public String getIdString() {
            return value;
        }
    }
}
