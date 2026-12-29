package dev.turboism.plugin.modelimport3d;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.modelimport3d.generator.NativeModelImport;
import dev.turboism.plugin.modelimport3d.generator.PreparedImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceVertexAuthoring;
import dev.turboism.plugin.modelimport3d.generator.SurfaceWarpLayerAuthoring;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.AtlasSummary;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.OptimizationSummary;
import dev.turboism.plugin.modelimport3d.model.ModelPreset;
import dev.turboism.plugin.modelimport3d.planner.SurfaceBaseColorPlan;
import dev.turboism.plugin.modelimport3d.ui.ModelImportUi.PrepareProgress;
import dev.turboism.plugin.modelimport3d.ui.ModelImportUi.Ui;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.*;
import dev.turboism.sdk.ui.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ModelImportPluginTest {
    static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    static void edt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    static final class World implements Ui {
        final CompletableFuture<UserFileRequestResult> choose = new CompletableFuture<>();
        final CompletableFuture<UserFileReadResult<byte[]>> read = new CompletableFuture<>();
        final CountDownLatch outcome = new CountDownLatch(1);
        final CountDownLatch progressShown = new CountDownLatch(1);
        final CountDownLatch progressClosed = new CountDownLatch(1);
        final List<String> progressMessages = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger progressFocuses = new AtomicInteger();
        volatile String progressCancelLabel;
        volatile Runnable progressOnCancel;
        volatile boolean progressClosedBeforeConfirm;
        final AtomicInteger reads = new AtomicInteger(), writes = new AtomicInteger(), closed = new AtomicInteger();
        final DisposableScope scope = new DisposableScope();
        dev.turboism.sdk.menu.MenuRegistry.MenuContribution menu;
        ActionRegistry.Action action, presetAction;
        int registeredActions, registeredMenus, fileRequests;
        String document = "original";
        int choice = 0;
        Optional<ModelPreset> selectedPreset = Optional.empty();
        Runnable onPreset = () -> {};
        NativeModelImport.Prepared character;
        float canvasWidth = 1024, canvasHeight = 1024;
        boolean confirm = false;
        boolean stale = false;
        Runnable onConfirm = () -> {}, onAppearance = () -> {};
        String error;
        PluginLocalization localization;
        SurfaceImport.Prepared prepared;
        dev.turboism.plugin.modelimport3d.viewer.ViewerScene importPreview;
        SurfaceWarpLayerAuthoring.Prepared layered;
        SurfaceVertexAuthoring.Prepared vertices;
        int appearances;
        OptimizationSummary optimization;
        int previews;
        Runnable onPreview = () -> {};
        boolean rejectPreview;
        final CubismModel model = proxy(CubismModel.class, (o, m, a) -> {
            if (m.getName().equals("id")) return new ModelId("same-model-id");
            if (m.getName().equals("canvas")) {
                if (stale) throw new IllegalStateException("stale generation");
                return proxy(Canvas.class, (x, n, v) -> n.getName().equals("widthPixels") ? canvasWidth : canvasHeight);
            }
            if (m.getName().equals("textures"))
                return proxy(ModelTextures.class, (tx, txn, txa) -> {
                    if (txn.getName().equals("supportsAppendTextureAtlasPages")) return true;
                    if (txn.getName().equals("textureAtlases")) return List.of();
                    return null;
                });
            if (m.getName().equals("drawables"))
                return proxy(m.getReturnType(), (x, n, v) -> {
                    if (!n.getName().equals("previewSourceTriangulation"))
                        throw new AssertionError("preview must not author " + n);
                    previews++;
                    onPreview.run();
                    var geometry = (dev.turboism.sdk.cubism.model.ArtMeshGeometry) v[0];
                    return new dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation(
                            geometry.positions(), rejectPreview ? List.of() : geometry.triangleIndices());
                });
            throw new AssertionError("unexpected model access " + m);
        });

        Object cubism() {
            return proxy(CubismFacade.class, (o, m, a) -> {
                if (m.getName().equals("activeDocument"))
                    return document == null
                            ? Optional.empty()
                            : Optional.of(new DocumentSnapshot(
                                    document, "model", "model.cmo3", Optional.empty(), Optional.empty()));
                if (m.getName().equals("model")) return proxy(m.getReturnType(), (x, n, v) -> model);
                if (m.getName().equals("authoringTransactions")) {
                    writes.incrementAndGet();
                    throw new AssertionError("write must not begin");
                }
                throw new AssertionError(m);
            });
        }

        final UserFileHandle handle = proxy(UserFileHandle.class, (o, m, a) -> {
            if (m.getName().equals("displayName")) return "Selected model.glb";
            if (m.getName().equals("close")) {
                closed.incrementAndGet();
                return null;
            }
            throw new AssertionError(m);
        });

        PluginContext context() {
            return proxy(PluginContext.class, (o, m, a) -> switch (m.getName()) {
                case "cubism" -> cubism();
                case "disposableScope" -> scope;
                case "actions" ->
                    proxy(m.getReturnType(), (x, n, v) -> {
                        registeredActions++;
                        action = (ActionRegistry.Action) v[1];
                        if (action.id().equals("model-import-3d.import-preset")) presetAction = action;
                        return (Registration) () -> {};
                    });
                case "menus" ->
                    proxy(m.getReturnType(), (x, n, v) -> {
                        registeredMenus++;
                        menu = (dev.turboism.sdk.menu.MenuRegistry.MenuContribution) v[0];
                        return (Registration) () -> {};
                    });
                case "logger" -> proxy(m.getReturnType(), (x, n, v) -> null);
                case "localization" ->
                    localization != null
                            ? localization
                            : proxy(PluginLocalization.class, (x, n, v) -> switch (n.getName()) {
                                case "text" -> v.length > 1 ? v[1] : v[0];
                                case "format" -> {
                                    Object[] args = Arrays.copyOfRange(v, 1, v.length);
                                    yield java.text.MessageFormat.format(String.valueOf(v[0]), args);
                                }
                                default -> "";
                            });
                case "userFiles" ->
                    proxy(UserFileAccessService.class, (x, n, v) -> {
                        if (n.getName().equals("request")) {
                            fileRequests++;
                            return choose;
                        }
                        if (n.getName().equals("readBytes") || n.getName().equals("readBytesBounded")) {
                            reads.incrementAndGet();
                            assertEquals(NativeModelImport.MAX_BYTES, v[1]);
                            return read;
                        }
                        throw new AssertionError(n);
                    });
                default -> throw new AssertionError(m);
            });
        }

        public int appearance() {
            appearances++;
            onAppearance.run();
            return choice;
        }

        @Override
        public PrepareProgress createPrepareProgress(String title, String initialMessage) {
            progressMessages.add(initialMessage);
            return new PrepareProgress() {
                @Override
                public void show(String cancelLabel, Runnable onCancel) {
                    progressCancelLabel = cancelLabel;
                    progressOnCancel = onCancel;
                    progressShown.countDown();
                }

                @Override
                public void setMessage(String message) {
                    progressMessages.add(message);
                }

                @Override
                public void focus() {
                    progressFocuses.incrementAndGet();
                }

                @Override
                public void close() {
                    progressClosed.countDown();
                }
            };
        }

        public Optional<ModelPreset> preset() {
            onPreset.run();
            return selectedPreset;
        }

        public boolean confirmCharacter(NativeModelImport.Prepared p, AtlasSummary atlas) {
            character = p;
            onConfirm.run();
            outcome.countDown();
            return confirm;
        }

        @Override
        public boolean confirmImport(PreparedImport p, AtlasSummary atlas) {
            importPreview = p.previewScene();
            return Ui.super.confirmImport(p, atlas);
        }

        public boolean confirm(SurfaceImport.Prepared p) {
            prepared = p;
            onConfirm.run();
            outcome.countDown();
            return confirm;
        }

        public boolean confirmLayers(SurfaceWarpLayerAuthoring.Prepared p) {
            layered = p;
            onConfirm.run();
            outcome.countDown();
            return confirm;
        }

        public boolean confirmVertices(SurfaceVertexAuthoring.Prepared p) {
            vertices = p;
            onConfirm.run();
            outcome.countDown();
            return confirm;
        }

        public boolean confirmVertices(SurfaceVertexAuthoring.Prepared p, OptimizationSummary summary) {
            optimization = summary;
            return confirmVertices(p);
        }

        public void message(String text, boolean failure) {
            if (failure) error = text;
            outcome.countDown();
        }

        ModelImportPlugin start() throws Exception {
            return start(false);
        }

        ModelImportPlugin start(boolean fromPreset) throws Exception {
            var plugin = new ModelImportPlugin(this);
            plugin.init(context());
            plugin.enable();
            (fromPreset ? presetAction : action).handler().accept(null);
            edt(() -> {});
            return plugin;
        }

        void grant() {
            choose.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        void cube() throws Exception {
            read.complete(new UserFileReadResult<>(
                    Optional.of(ModelImportTestFixtures.readBytes(
                            "build/model-import-3d-inputs/cube-985496727e50/cube.glb")),
                    Optional.empty(),
                    false));
        }

        void done() throws Exception {
            assertTrue(outcome.await(45, TimeUnit.SECONDS));
            edt(() -> {});
            assertEquals(0, writes.get());
        }
    }

    @Test
    void menuPathIncludesActionLeaf() throws Exception {
        var w = new World();
        w.choice = 2;
        w.start();
        assertEquals(
                List.of("Turboism", "3D Model", w.action.label()),
                List.of(w.menu.menuPath().split("/")));
        assertEquals(w.action.id(), w.menu.actionId());
        assertEquals(2, w.registeredActions);
        assertEquals(2, w.registeredMenus);
    }

    @Test
    void presetImportUsesBundledImageWithoutRequestingUserFiles() throws Exception {
        var w = new World();
        w.selectedPreset = Optional.of(ModelPreset.SQUARE);
        w.start(true);
        w.done();
        assertNull(w.error);
        assertNotNull(w.character);
        assertSame(w.character.materials().scene(), w.importPreview);
        assertEquals("Square", w.character.geometry().request().name());
        assertEquals(1, w.character.materials().images().size());
        assertEquals(0, w.appearances);
        assertEquals(0, w.reads.get());
        assertFalse(w.choose.isDone());
        assertEquals(0, w.fileRequests);
    }

    @Test
    void cancelPresetDoesNotReadOrWriteAndReleasesBusyState() throws Exception {
        var w = new World();
        w.start(true);
        w.selectedPreset = Optional.of(ModelPreset.SQUARE);
        w.presetAction.handler().accept(null);
        w.done();
        assertNotNull(w.character);
        assertNull(w.error);
        assertEquals(0, w.reads.get());
    }

    @Test
    void presetImportRefusesWriteAfterDocumentSwitch() throws Exception {
        var w = new World();
        w.selectedPreset = Optional.of(ModelPreset.SQUARE);
        w.onPreset = () -> w.document = "other";
        w.start(true);
        w.done();
        assertTrue(w.error.contains("target document"), w.error);
        assertNull(w.character);
    }

    @Test
    void importsWithoutDocumentAskForModelProject() throws Exception {
        for (boolean fromPreset : List.of(false, true)) {
            var w = new World();
            w.document = null;
            w.start(fromPreset);
            w.done();
            assertEquals("Please open a model project first.", w.error);
            assertEquals(0, w.appearances);
            assertEquals(0, w.reads.get());
            assertFalse(w.choose.isDone());
            assertEquals(0, w.fileRequests);
        }
    }

    @Test
    void nonSquareCanvasCanReachSourceChooser() throws Exception {
        var w = new World();
        w.canvasWidth = 2400;
        w.canvasHeight = 1600;
        w.start();
        assertEquals(1, w.appearances);
        assertNull(w.error);
        w.choose.complete(
                new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty()));
        edt(() -> {});
        assertEquals(0, w.writes.get());
    }

    @Test
    void cancelFileDoesNotReadOrWrite() throws Exception {
        var w = new World();
        w.start();
        w.choose.complete(
                new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty()));
        edt(() -> {});
        assertEquals(0, w.reads.get());
        assertEquals(0, w.writes.get());
        assertNull(w.prepared);
    }

    @Test
    void disableBeforeGrantClosesWithoutReading() throws Exception {
        var w = new World();
        var p = w.start();
        p.disable();
        w.grant();
        edt(() -> {});
        assertEquals(1, w.closed.get());
        assertEquals(0, w.reads.get());
        assertEquals(0, w.writes.get());
    }

    @Test
    void truncatedInputNeverPreparesOrWrites() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        w.read.complete(new UserFileReadResult<>(Optional.of(new byte[0]), Optional.empty(), true));
        w.done();
        assertTrue(w.error.contains("128 MiB"));
        assertEquals(1, w.closed.get());
        assertNull(w.prepared);
    }

    @Test
    void faceColorsUseFullCircleReadLimit() throws Exception {
        var w = new World();
        w.choice = 1;
        w.start();
        w.grant();
        w.read.complete(new UserFileReadResult<>(Optional.of(new byte[0]), Optional.empty(), true));
        w.done();
        assertTrue(w.error.contains("128 MiB"));
        assertEquals(1, w.closed.get());
        assertEquals(0, w.writes.get());
    }

    @Test
    void documentSwitchDuringPreparationRefusesWrite() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        edt(() -> w.document = "other");
        w.cube();
        w.done();
        assertTrue(w.error.contains("target document"), w.error);
        assertNull(w.prepared);
    }

    @Test
    void dynamicErrorUsesLocalizationWhenConfigured() throws Exception {
        var w = new World();
        w.localization = proxy(PluginLocalization.class, (o, m, a) -> switch (m.getName()) {
            case "text" ->
                "error.target-switched".equals(a[0]) ? "Document was switched" : (a.length > 1 ? a[1] : a[0]);
            case "format" -> "formatted";
            default -> "";
        });
        w.start();
        w.grant();
        edt(() -> w.document = "other");
        w.cube();
        w.done();
        assertTrue(w.error.contains("Document was switched"), w.error);
        assertNull(w.prepared);
    }

    @Test
    void underlyingChineseExceptionDisplaysLocalizedGenericFailure() throws Exception {
        var w = new World();
        w.localization = proxy(PluginLocalization.class, (o, m, a) -> switch (m.getName()) {
            case "text" ->
                "error.generic-failure".equals(a[0])
                        ? "Import failed. Please check file."
                        : (a.length > 1 ? a[1] : a[0]);
            case "format" -> "formatted";
            default -> "";
        });
        w.start();
        w.grant();
        w.read.completeExceptionally(new RuntimeException("OBJ 包含不支持的多边形指令"));
        w.done();
        assertFalse(w.error.contains("多边形"), "Raw Chinese internal error must not leak to user");
        assertTrue(w.error.contains("Import failed. Please check file."), w.error);
        assertNull(w.prepared);
    }

    @Test
    void emptyOrNullUnderlyingExceptionDisplaysLocalizedGenericFailure() throws Exception {
        var w = new World();
        w.localization = proxy(PluginLocalization.class, (o, m, a) -> switch (m.getName()) {
            case "text" ->
                "error.generic-failure".equals(a[0])
                        ? "Import failed. Please check file."
                        : (a.length > 1 ? a[1] : a[0]);
            case "format" -> "formatted";
            default -> "";
        });
        w.start();
        w.grant();
        w.read.completeExceptionally(new NullPointerException());
        w.done();
        assertNotNull(w.error);
        assertFalse(w.error.isBlank());
        assertTrue(w.error.contains("Import failed. Please check file."), w.error);
        assertNull(w.prepared);
    }

    @Test
    void staleRetainedModelRefusesWriteEvenWithSameId() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        edt(() -> w.stale = true);
        w.cube();
        w.done();
        assertTrue(w.error.contains("stale generation"), w.error);
    }

    @Test
    void confirmationCannotWriteToChangedDocument() throws Exception {
        var w = new World();
        w.confirm = true;
        w.onConfirm = () -> w.document = "other";
        w.start();
        w.grant();
        w.cube();
        w.done();
        assertTrue(w.error.contains("target document"), w.error);
    }

    @Test
    void faceColorsAndDensePlanReachConfirmationBeforeWrite() throws Exception {
        var w = new World();
        w.choice = 1;
        w.start();
        w.grant();
        w.cube();
        w.done();
        assertNull(w.error);
        assertNull(w.prepared);
        assertNotNull(w.layered);
        assertEquals(180, w.layered.surface().request.yawLimit());
        assertEquals(180, w.layered.surface().request.pitchLimit());
        assertTrue(w.layered.surface().request.roll().isPresent());
        var images = w.layered.surface().images;
        assertEquals(6, images.imageCount());
        assertEquals(6, new java.util.HashSet<>(images.meshImages).size());
        for (int i = 0; i < images.imageCount(); i++) {
            var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(images.png(i)));
            assertEquals(SurfaceBaseColorPlan.FACE_PALETTE.get(i).intValue(), image.getRGB(0, 0));
        }
    }

    @Test
    void appleSourceMaterialReachesLayeredConfirmation() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        byte[] appleGlb = ModelImportTestFixtures.readBytes("artifacts/apple-textured/source-r2/apple-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(appleGlb), Optional.empty(), false));
        w.done();
        assertNull(w.error);
        assertNull(w.prepared);
        assertNotNull(w.layered, w.error);
        assertEquals(98, w.layered.surface().geometry.meshes().size());
        assertTrue(w.layered.surface().request.roll().isPresent());
        assertEquals(180, w.layered.surface().request.yawLimit());
        assertEquals(180, w.layered.surface().request.pitchLimit());
        assertEquals(49, w.layered.surface().yawKeys.size());
        assertEquals(49, w.layered.surface().pitchKeys.size());
        assertEquals(7, w.layered.layerYawKeys().size());
        assertEquals(7, w.layered.layerPitchKeys().size());
        assertEquals(49, w.layered.orders().jointKeys().size());
        var images = w.layered.surface().images;
        assertTrue(images.derived);
        assertEquals(576, images.width);
        assertEquals(70, images.imageCount());
        long slots =
                images.inputs.stream().mapToLong(m -> m.defaultLocal().size()).sum();
        assertEquals(80514, slots);
        assertEquals(
                150784,
                images.inputs.stream()
                        .mapToInt(m -> m.imageGeometry().triangleIndices().size() / 3)
                        .sum());
        assertEquals(
                100258,
                w.layered.surface().geometry.meshes().stream()
                        .mapToLong(m -> m.warpLocal().size())
                        .sum());
        assertTrue(slots * 49 <= SurfaceWarpLayerAuthoring.MAX_REPEATED_LAYER_SLOTS);
        assertTrue(slots * 169 > SurfaceWarpLayerAuthoring.MAX_REPEATED_LAYER_SLOTS);
        assertEquals(
                150784,
                w.layered.surface().geometry.meshes().stream()
                        .mapToInt(m -> m.triangles().size())
                        .sum());
    }

    @Test
    void catBoundedOptimizationReachesDirectVertexConfirmationBeforeWriting() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        byte[] catGlb = ModelImportTestFixtures.readBytes("artifacts/cat-textured/source-r2/cat-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(catGlb), Optional.empty(), false));
        w.done();
        assertNull(w.error);
        assertNull(w.prepared);
        assertNull(w.layered);
        assertNotNull(w.vertices);
        assertEquals(545, w.vertices.geometry().meshes().size());
        assertEquals(545, w.previews);
        assertTrue(w.vertices.images().derived);
        assertEquals(6, w.vertices.images().imageCount());
        assertNotNull(w.optimization);
        assertEquals(70576, w.optimization.sourceTriangles());
        assertTrue(w.optimization.outputTriangles() < w.optimization.sourceTriangles());
        assertEquals(
                w.optimization.outputTriangles(),
                w.vertices.geometry().meshes().stream()
                        .mapToInt(m -> m.triangles().size())
                        .sum());
        assertTrue(w.optimization.combinedErrorBoundPixels() <= 5);
        System.out.println("CAT_UI_SIMPLIFY source=" + w.optimization.sourceTriangles() + " output="
                + w.optimization.outputTriangles() + " slots="
                + w.vertices.geometry().repeatedSlots() + " combinedBoundPixels="
                + w.optimization.combinedErrorBoundPixels());
        assertTrue(w.vertices.request().roll().isPresent());
        assertTrue(w.vertices.interpolationErrorBoundPixels() + w.optimization.geometryErrorPixels() <= 5);
    }

    @Test
    void originalCatZipReachesAutomaticOptimizationBeforeWriting() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        byte[] catZip = ModelImportTestFixtures.readBytes("artifacts/cat-textured/package-source-r1/cat.zip");
        w.read.complete(new UserFileReadResult<>(Optional.of(catZip), Optional.empty(), false));
        w.done();
        assertNull(w.error);
        assertNotNull(w.vertices);
        assertNotNull(w.optimization);
        assertEquals(70576, w.optimization.sourceTriangles());
        assertTrue(w.optimization.outputTriangles() < 70576);
        long slots = 0, forms = 0;
        for (int i = 0; i < w.vertices.sampling().size(); i++) {
            long grid = w.vertices.sampling().get(i).grid();
            forms += grid;
            slots += grid * w.vertices.geometry().meshes().get(i).positions().size();
        }
        assertTrue(
                8 * slots + 80 * forms < 304011176L,
                "automatic plan must reduce Cat form storage vs the admitted legacy plan");
        assertTrue(w.optimization.combinedErrorBoundPixels() <= 5);
    }

    @Test
    void directVertexConfirmationCannotWriteAfterDocumentSwitch() throws Exception {
        var w = new World();
        w.confirm = true;
        w.onConfirm = () -> w.document = "other";
        w.start();
        w.grant();
        byte[] catGlb = ModelImportTestFixtures.readBytes("artifacts/cat-textured/source-r2/cat-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(catGlb), Optional.empty(), false));
        w.done();
        assertNotNull(w.vertices);
        assertTrue(w.error.contains("target document"), w.error);
    }

    @Test
    void nativePreviewDocumentSwitchStopsBeforeConfirmationOrWrites() throws Exception {
        var w = new World();
        w.onPreview = () -> w.document = "other";
        w.start();
        w.grant();
        byte[] catGlb = ModelImportTestFixtures.readBytes("artifacts/cat-textured/source-r2/cat-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(catGlb), Optional.empty(), false));
        w.done();
        assertTrue(w.previews > 0);
        assertNull(w.vertices);
        assertTrue(w.error.contains("target document"), w.error);
        assertEquals(0, w.writes.get());
    }

    @Test
    void singleFaceNativeRefusalStopsBeforeConfirmationOrWrites() throws Exception {
        var w = new World();
        w.rejectPreview = true;
        w.start();
        w.grant();
        byte[] catGlb = ModelImportTestFixtures.readBytes("artifacts/cat-textured/source-r2/cat-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(catGlb), Optional.empty(), false));
        w.done();
        assertTrue(w.previews > 0);
        assertNull(w.vertices);
        assertNotNull(w.error);
        assertEquals(0, w.writes.get());
    }

    @Test
    void layeredConfirmationCannotCommitAfterDocumentSwitch() throws Exception {
        var w = new World();
        w.confirm = true;
        w.onConfirm = () -> w.document = "other";
        w.start();
        w.grant();
        byte[] appleGlb = ModelImportTestFixtures.readBytes("artifacts/apple-textured/source-r2/apple-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(appleGlb), Optional.empty(), false));
        w.done();
        assertNotNull(w.layered, w.error);
        assertTrue(w.error.contains("target document"), w.error);
    }

    @Test
    void nestedAppearanceActionCannotStartSecondImport() throws Exception {
        var w = new World();
        w.choice = 2;
        w.onAppearance = () -> {
            w.onAppearance = () -> {};
            w.action.handler().accept(null);
            var loop =
                    java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            SwingUtilities.invokeLater(loop::exit);
            loop.enter();
        };
        w.start();
        assertEquals(1, w.appearances);
        assertEquals(0, w.reads.get());
        w.action.handler().accept(null);
        edt(() -> {});
        assertEquals(2, w.appearances); // Cancel releases the same generation for a fresh request.
    }

    @Test
    void preparationShowsProgressFocusesOnDuplicateClickAndClosesBeforeConfirm() throws Exception {
        var w = new World();
        w.onConfirm = () -> w.progressClosedBeforeConfirm = w.progressClosed.getCount() == 0;
        w.start();
        w.grant();
        assertTrue(w.progressShown.await(5, TimeUnit.SECONDS), "progress dialog should open after file selection");
        assertNotNull(w.progressCancelLabel);
        assertNotNull(w.progressOnCancel);
        assertFalse(w.progressMessages.isEmpty());

        // Clicking the import menu while busy focuses the active progress dialog instead of starting a second import.
        w.action.handler().accept(null);
        edt(() -> {});
        assertEquals(1, w.appearances);
        assertEquals(1, w.progressFocuses.get());

        byte[] appleGlb = ModelImportTestFixtures.readBytes("artifacts/apple-textured/source-r2/apple-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(appleGlb), Optional.empty(), false));
        w.done();

        assertTrue(w.progressClosedBeforeConfirm, "progress dialog must close before confirmation opens");
        assertTrue(w.progressMessages.size() >= 2, "stage transitions should update progress message");
        assertNull(w.error);
    }

    @Test
    void cancellingPreparationStopsCleanlyAndReleasesBusyEpoch() throws Exception {
        var w = new World();
        w.start();
        w.grant();
        assertTrue(w.progressShown.await(5, TimeUnit.SECONDS), "progress dialog should open after file selection");

        // Trigger cancel on EDT just like clicking the Cancel button in TurboismProgressDialog.
        edt(() -> w.progressOnCancel.run());

        // Complete the pending file read; preparation must stop cleanly without error or confirmation.
        byte[] appleGlb = ModelImportTestFixtures.readBytes("artifacts/apple-textured/source-r2/apple-textured.glb");
        w.read.complete(new UserFileReadResult<>(Optional.of(appleGlb), Optional.empty(), false));

        assertTrue(w.progressClosed.await(5, TimeUnit.SECONDS), "progress dialog must close on cancellation");
        edt(() -> {});
        assertNull(w.error, "cancellation must not show an error dialog");
        assertNull(w.layered, "cancellation must not reach confirmation");
        assertNull(w.prepared, "cancellation must not reach confirmation");
        assertEquals(0, w.writes.get());

        // Verify busyEpoch was released: triggering the import action again runs appearance().
        w.choice = 2; // Cancel appearance dialog immediately.
        w.action.handler().accept(null);
        edt(() -> {});
        assertEquals(2, w.appearances, "busyEpoch must be released after cancellation");
    }
}
