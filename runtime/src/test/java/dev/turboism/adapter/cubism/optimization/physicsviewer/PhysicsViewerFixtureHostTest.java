package dev.turboism.adapter.cubism.optimization.physicsviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drives both woven seams against a compiled mirror of the reviewed host shape.
 *
 * <p>The mirror states the two facts the rewrites must preserve. The render-rate cap limits only the
 * value the viewer hands to the OpenGL panel, and the attribute panel reaches the same row values
 * while repainting once per change instead of once per application.</p>
 */
final class PhysicsViewerFixtureHostTest {

    private static final String PANEL_OWNER = "fixture/Panel";
    private static final String VIEWER_OWNER = "fixture/Viewer";
    private static final String ROW_OWNER = "fixture/ParameterRow";
    private static final String PANE_OWNER = "com/live2d/ui/container/CBorderPane";
    private static final String PANEL_OWNER_ID = "com/live2d/cubism/doc/model/id/CParameterId";
    private static final String GL_PANEL_OWNER = "com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper";
    private static final String MAP_DESCRIPTOR = "(Ljava/util/Map;)V";
    private static final String SYNC_DESCRIPTOR = "()V";
    private static final String FPS_APPLY_METHOD = "push";
    private static final float FIRST_VALUE = 5.0f;
    private static final float SECOND_VALUE = 7.0f;
    private static final float UNRELATED_VALUE = 1.0f;
    private static final int ABOVE_CAP_RATE = 120;
    private static final int BELOW_CAP_RATE = 30;
    private static final int OPERATOR_CAP = 45;

    @TempDir
    Path root;

    private PhysicsViewerBridge bridge;
    private URLClassLoader loader;
    private PhysicsViewerTarget target;

    @BeforeEach
    void setUp() throws Exception {
        target = target();
        loader = wovenLoader();
        bridge = new PhysicsViewerBridge();
        bridge.install();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (bridge != null) {
            bridge.close();
            bridge = null;
        }
        if (loader != null) {
            loader.close();
            loader = null;
        }
        System.clearProperty(PhysicsViewerBridge.GL_FPS_CAP_OVERRIDE_PROPERTY);
        PhysicsViewerBridge.refreshEnabled();
    }

    @Test
    void attributePanelAssignsChangedRowsAndRepaintsOncePerChange() throws Exception {
        final Object row = row();
        final Object panel = panel(row);
        final Object pane = pane(panel);

        apply(panel, Map.of(identifier(row), FIRST_VALUE));
        assertEquals(FIRST_VALUE, value(row));
        assertEquals(1, sets(row));
        assertEquals(1, syncs(panel));
        assertEquals(1, repaints(pane), "one change repaints the panel once");

        apply(panel, Map.of(identifier(row), FIRST_VALUE));
        assertEquals(1, sets(row), "an unchanged value must not be assigned again");
        assertEquals(1, syncs(panel), "an unchanged value must not run the sync hook");
        assertEquals(1, repaints(pane), "an unchanged value must not repaint the panel");

        apply(panel, Map.of(identifier(row), SECOND_VALUE));
        assertEquals(SECOND_VALUE, value(row));
        assertEquals(2, sets(row));
        assertEquals(2, repaints(pane), "a real change repaints the panel");

        apply(panel, Map.of(unrelatedIdentifier(), UNRELATED_VALUE));
        assertEquals(2, repaints(pane), "a map without a listed row changes nothing");
    }

    @Test
    void attributePanelKeepsTheHostNullContractAndFallsBackWhenTheGateIsClosed() throws Exception {
        final Object row = row();
        final Object panel = panel(row);
        final Object pane = pane(panel);

        assertEquals(NullPointerException.class, applyRejection(panel));
        assertEquals(0, repaints(pane), "a refused application must not repaint the panel");

        bridge.close();
        bridge = null;
        apply(panel, Map.of(identifier(row), FIRST_VALUE));
        assertEquals(1, repaints(pane), "the original body repaints unconditionally");
        assertEquals(1, syncs(panel), "the original body runs the sync hook unconditionally");
    }

    @Test
    void viewerCapsTheFramesPerSecondItHandsToTheOpenGlPanel() throws Exception {
        final Object viewer = viewer();

        setRate(viewer, ABOVE_CAP_RATE);
        push(viewer);
        assertEquals(PhysicsViewerBridge.DEFAULT_GL_FPS_CAP, framesPerSecond(viewer));

        setRate(viewer, BELOW_CAP_RATE);
        push(viewer);
        assertEquals(BELOW_CAP_RATE, framesPerSecond(viewer), "a rate below the cap passes through");

        System.setProperty(PhysicsViewerBridge.GL_FPS_CAP_OVERRIDE_PROPERTY, Integer.toString(OPERATOR_CAP));
        PhysicsViewerBridge.refreshEnabled();
        setRate(viewer, ABOVE_CAP_RATE);
        push(viewer);
        assertEquals(OPERATOR_CAP, framesPerSecond(viewer), "the operator override moves the cap");
    }

    @Test
    void closingTheBridgeRestoresTheUncappedHostRate() throws Exception {
        final Object viewer = viewer();
        bridge.close();
        bridge = null;
        setRate(viewer, ABOVE_CAP_RATE);
        push(viewer);
        assertEquals(ABOVE_CAP_RATE, framesPerSecond(viewer), "a closed bridge must not cap the rate");
    }

    private static Object pane(final Object panel) throws Exception {
        return panel.getClass().getField("pane").get(panel);
    }

    private Object panel(final Object row) throws Exception {
        final Object panel = loader.loadClass("fixture.Panel").getConstructor().newInstance();
        rows(panel).add(row);
        return panel;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> rows(final Object panel) throws Exception {
        return (List<Object>) panel.getClass().getField("rows").get(panel);
    }

    private Object row() throws Exception {
        final Class<?> identifierType = loader.loadClass(PANEL_OWNER_ID.replace('/', '.'));
        final Object identifier = identifierType.getConstructor(String.class).newInstance("ParamA");
        final Class<?> rowType = loader.loadClass(ROW_OWNER.replace('/', '.'));
        return rowType.getConstructor(identifierType, float.class).newInstance(identifier, 0.0f);
    }

    private Object unrelatedIdentifier() throws Exception {
        final Class<?> identifierType = loader.loadClass(PANEL_OWNER_ID.replace('/', '.'));
        return identifierType.getConstructor(String.class).newInstance("ParamUnrelated");
    }

    private static Object identifier(final Object row) throws Exception {
        return row.getClass().getMethod("id").invoke(row);
    }

    private static float value(final Object row) throws Exception {
        return (float) row.getClass().getMethod("value").invoke(row);
    }

    private static int sets(final Object row) throws Exception {
        return row.getClass().getField("sets").getInt(row);
    }

    private static int syncs(final Object panel) throws Exception {
        return panel.getClass().getField("syncs").getInt(panel);
    }

    private static int repaints(final Object pane) throws Exception {
        return pane.getClass().getField("repaints").getInt(pane);
    }

    private static void apply(final Object panel, final Map<Object, Float> values) throws Exception {
        panel.getClass().getMethod("apply", Map.class).invoke(panel, new HashMap<>(values));
    }

    private static Class<?> applyRejection(final Object panel) throws Exception {
        try {
            panel.getClass().getMethod("apply", Map.class).invoke(panel, (Object) null);
            return null;
        } catch (final java.lang.reflect.InvocationTargetException rejected) {
            return rejected.getCause().getClass();
        }
    }

    private Object viewer() throws Exception {
        return loader.loadClass("fixture.Viewer").getConstructor().newInstance();
    }

    private static void setRate(final Object viewer, final int rate) throws Exception {
        viewer.getClass().getField("rate").setInt(viewer, rate);
    }

    private static void push(final Object viewer) throws Exception {
        viewer.getClass().getMethod(FPS_APPLY_METHOD).invoke(viewer);
    }

    private static int framesPerSecond(final Object viewer) throws Exception {
        final Object panel = viewer.getClass().getField("panel").get(viewer);
        return panel.getClass().getField("framesPerSecond").getInt(panel);
    }

    private PhysicsViewerTarget target() {
        return new PhysicsViewerTarget(
                ReviewedHostArtifacts.CUBISM_5_3_04,
                "fixture",
                VIEWER_OWNER,
                FPS_APPLY_METHOD,
                PANEL_OWNER,
                "apply",
                "rows",
                "sync",
                "pane",
                ROW_OWNER,
                "id",
                "value",
                "setValue",
                List.of(PANEL_OWNER, VIEWER_OWNER, ROW_OWNER, PANE_OWNER, PANEL_OWNER_ID, GL_PANEL_OWNER));
    }

    private URLClassLoader wovenLoader() throws Exception {
        final Path classes = compileFixture();
        final Map<String, byte[]> references = new HashMap<>();
        for (final String owner : target.rewrittenOwners()) {
            references.put(owner, Files.readAllBytes(classes.resolve(owner + ".class")));
        }
        final URL location = classes.toUri().toURL();
        final PhysicsViewerTransformer transformer =
                new PhysicsViewerTransformer(getClass().getClassLoader(), classes, references, target);
        final ProtectionDomain domain = new ProtectionDomain(new CodeSource(location, (Certificate[]) null), null);
        final Map<String, byte[]> woven = new HashMap<>();
        try (URLClassLoader plain = new URLClassLoader(new URL[] {location}, ClassLoader.getPlatformClassLoader())) {
            for (final String owner : target.rewrittenOwners()) {
                final byte[] bytes = transformer.transform(
                        null, getClass().getClassLoader(), owner, null, domainOf(plain, owner), references.get(owner));
                assertNotNull(bytes, owner + ": " + transformer.failure());
                woven.put(owner.replace('/', '.'), bytes);
            }
        }
        assertEquals(PhysicsViewerTarget.EXPECTED_TOTAL_SITES, transformer.sites());
        return new WovenLoader(new URL[] {location}, woven, domain);
    }

    private static ProtectionDomain domainOf(final URLClassLoader plain, final String owner) throws Exception {
        return Class.forName(owner.replace('/', '.'), false, plain).getProtectionDomain();
    }

    private Path compileFixture() throws IOException {
        final Path sources = root.resolve("sources");
        final Path classes = root.resolve("classes");
        Files.createDirectories(classes);
        final List<Path> files = new ArrayList<>();
        files.add(write(sources, "fixture/Panel.java", """
                package fixture;

                import java.util.ArrayList;
                import java.util.List;
                import java.util.Map;

                public final class Panel {
                    public final List<ParameterRow> rows = new ArrayList<>();
                    public final com.live2d.ui.container.CBorderPane pane =
                            new com.live2d.ui.container.CBorderPane();
                    public int syncs;

                    public void sync() {
                        syncs++;
                    }

                    public void apply(Map<com.live2d.cubism.doc.model.id.CParameterId, Float> values) {
                        for (ParameterRow row : rows) {
                            com.live2d.cubism.doc.model.id.CParameterId id = row.id();
                            if (values.containsKey(id)) {
                                Float incoming = values.get(id);
                                if (incoming != null) {
                                    row.setValue(incoming.floatValue());
                                }
                            }
                        }
                        sync();
                        pane.repaint();
                    }
                }
                """));
        files.add(write(sources, "fixture/ParameterRow.java", """
                package fixture;

                public final class ParameterRow {
                    private final com.live2d.cubism.doc.model.id.CParameterId id;
                    private float value;
                    public int sets;

                    public ParameterRow(com.live2d.cubism.doc.model.id.CParameterId id, float value) {
                        this.id = id;
                        this.value = value;
                    }

                    public com.live2d.cubism.doc.model.id.CParameterId id() {
                        return id;
                    }

                    public float value() {
                        return value;
                    }

                    public void setValue(float assigned) {
                        value = assigned;
                        sets++;
                    }
                }
                """));
        files.add(write(sources, "fixture/Viewer.java", """
                package fixture;

                public final class Viewer {
                    public final com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper panel =
                            new com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper();
                    public int rate;

                    public void push() {
                        panel.setFps(rate);
                    }
                }
                """));
        files.add(write(sources, "com/live2d/ui/container/CBorderPane.java", """
                package com.live2d.ui.container;

                public class CBorderPane {
                    public int repaints;

                    public void repaint() {
                        repaints++;
                    }
                }
                """));
        files.add(write(sources, "com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper.java", """
                package com.live2d.graphics3d.view.glWrapper;

                public class GLJPanelWrapper {
                    public int framesPerSecond;

                    public void setFps(int frames) {
                        framesPerSecond = frames;
                    }
                }
                """));
        files.add(write(sources, "com/live2d/cubism/doc/model/id/CParameterId.java", """
                package com.live2d.cubism.doc.model.id;

                public final class CParameterId {
                    private final String name;

                    public CParameterId(String name) {
                        this.name = name;
                    }

                    @Override
                    public boolean equals(Object other) {
                        return other instanceof CParameterId id && name.equals(id.name);
                    }

                    @Override
                    public int hashCode() {
                        return name.hashCode();
                    }
                }
                """));
        final List<String> arguments = new ArrayList<>();
        arguments.add("-d");
        arguments.add(classes.toString());
        for (final Path file : files) {
            arguments.add(file.toString());
        }
        final int status = ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new));
        assertEquals(0, status, "fixture host must compile");
        return classes;
    }

    private static Path write(final Path sources, final String name, final String content) throws IOException {
        final Path file = sources.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

    private static final class WovenLoader extends URLClassLoader {

        private final Map<String, byte[]> woven;
        private final ProtectionDomain domain;

        private WovenLoader(final URL[] urls, final Map<String, byte[]> woven, final ProtectionDomain domain) {
            super(urls, ClassLoader.getPlatformClassLoader());
            this.woven = woven;
            this.domain = domain;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = woven.get(name);
            if (bytes == null) {
                return super.findClass(name);
            }
            return defineClass(name, bytes, 0, bytes.length, domain);
        }
    }

    @Test
    void wovenFixtureKeepsTheReviewedOwners() throws Exception {
        assertTrue(target.rewrittenOwners().contains(PANEL_OWNER));
        assertTrue(target.rewrittenOwners().contains(VIEWER_OWNER));
        assertEquals(MAP_DESCRIPTOR, PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR);
        assertEquals(SYNC_DESCRIPTOR, PhysicsViewerTarget.PARAMETER_SYNC_DESCRIPTOR);
        assertNotNull(loader.loadClass("fixture.Panel"));
        assertEquals(0, repaints(pane(panel(row()))), "a freshly loaded panel starts unrepainted");
    }
}
