package dev.turboism.plugin.protectedexport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightDecision;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightIssue;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightSeverity;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStage;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStageStatus;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStageSummary;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskOutcomeStatus;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.task.TaskSubmissionStatus;
import dev.turboism.sdk.ui.UiScheduler;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ExportPreflightUiTest {

    @Test
    void windowAppliesReportFiltersStagesLocatesObjectAndCapturesScreenshot() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display (Xvfb)");

        final List<RuntimeExportPreflightIssue> located = new ArrayList<>();
        final AtomicBoolean closed = new AtomicBoolean(false);
        final AtomicReference<ExportPreflightWindow> windowRef = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final ExportPreflightWindow window = ExportPreflightWindow.createOrNull(
                    null, options -> {}, () -> {}, located::add, () -> closed.set(true));
            assertNotNull(window);
            windowRef.set(window);

            final RuntimeExportPreflightReport report = sampleReport();
            window.applyReport(report);

            final JFrame frame = window.frame();
            frame.setSize(1040, 700);
            frame.doLayout();
            frame.setVisible(true);

            final JTable table = findFirst(frame.getContentPane(), JTable.class);
            assertNotNull(table);
            assertEquals(4, table.getRowCount());
            assertEquals(0, table.getSelectedRow());

            final JButton locateButton = findButton(frame.getContentPane(), "Locate in Model");
            assertNotNull(locateButton);
            assertTrue(locateButton.isEnabled());
            locateButton.doClick();
            assertEquals(1, located.size());
            assertEquals("ArtMesh_Hair_Front", located.get(0).objectId());

            // Capture screenshot for visual verification.
            final int width = frame.getContentPane().getWidth();
            final int height = frame.getContentPane().getHeight();
            final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g2d = image.createGraphics();
            try {
                frame.getContentPane().paintAll(g2d);
            } finally {
                g2d.dispose();
            }
            try {
                ImageIO.write(image, "png", new File("/tmp/export-preflight-panel.png"));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }

            // Test stage pill filtering: click "physics3" pill -> 1 row.
            final JButton physicsPill = findButtonStartingWith(frame.getContentPane(), "physics3 :");
            assertNotNull(physicsPill);
            physicsPill.doClick();
            assertEquals(1, table.getRowCount());
            assertEquals("PHYSICS_EMPTY_OUTPUTS", table.getValueAt(0, 3));

            window.dispose();
        });
        // Flush EDT so WindowEvent.WINDOW_CLOSED is delivered after dispose().
        SwingUtilities.invokeAndWait(() -> {});

        assertTrue(closed.get());
        assertTrue(new File("/tmp/export-preflight-panel.png").length() > 0);
    }

    @Test
    void pluginRegistersPreflightActionLocatesArtMeshCancelsAndTearsDownUi() {
        final List<ArtMeshId> selectedArtMeshes = new ArrayList<>();
        final AtomicBoolean taskCanceled = new AtomicBoolean(false);
        final AtomicBoolean uiTeardownCalled = new AtomicBoolean(false);
        final AtomicReference<PluginTaskRequest> submittedRequest = new AtomicReference<>();
        final AtomicReference<ActionRegistry.Action> preflightAction = new AtomicReference<>();

        final Drawables drawables = proxy(Drawables.class, (p, m, args) -> {
            if ("select".equals(m.getName())) {
                @SuppressWarnings("unchecked")
                final List<ArtMeshId> ids = (List<ArtMeshId>) args[0];
                selectedArtMeshes.addAll(ids);
                return null;
            }
            return defaultValue(m.getReturnType());
        });
        final CubismModel model = proxy(CubismModel.class, (p, m, args) -> {
            if ("drawables".equals(m.getName())) {
                return drawables;
            }
            return defaultValue(m.getReturnType());
        });
        final CubismModelAccess modelRegistry = proxy(CubismModelAccess.class, (p, m, args) -> {
            if ("active".equals(m.getName())) {
                return model;
            }
            return defaultValue(m.getReturnType());
        });
        final CubismFacade cubism = proxy(CubismFacade.class, (p, m, args) -> {
            if ("model".equals(m.getName())) {
                return modelRegistry;
            }
            return defaultValue(m.getReturnType());
        });

        final CompletableFuture<TaskOutcome> pendingOutcome = new CompletableFuture<>();
        final TaskHandle handle = proxy(TaskHandle.class, (p, m, args) -> switch (m.getName()) {
            case "cancel" -> {
                taskCanceled.set(true);
                pendingOutcome.complete(new TaskOutcome(
                        new TaskId("protected-export.preflight.1"),
                        TaskOutcomeStatus.CANCELED,
                        0,
                        Optional.empty(),
                        Optional.empty()));
                yield true;
            }
            case "completion" -> pendingOutcome;
            default -> defaultValue(m.getReturnType());
        });
        final PluginTaskScheduler tasks = proxy(PluginTaskScheduler.class, (p, m, args) -> switch (m.getName()) {
            case "isAvailable" -> true;
            case "submit" -> {
                final PluginTaskRequest req = (PluginTaskRequest) args[0];
                submittedRequest.set(req);
                yield new TaskSubmission(TaskSubmissionStatus.ACCEPTED, handle, Optional.empty());
            }
            default -> defaultValue(m.getReturnType());
        });
        final UiScheduler uiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                work.run();
                return () -> {};
            }

            @Override
            public boolean runUiTeardown(final Runnable cleanup, final Duration timeout) {
                uiTeardownCalled.set(true);
                cleanup.run();
                return true;
            }
        };

        final ActionRegistry actions = proxy(ActionRegistry.class, (p, m, args) -> {
            if ("register".equals(m.getName())) {
                final String id = (String) args[0];
                final ActionRegistry.Action action = (ActionRegistry.Action) args[1];
                if (ProtectedExportPlugin.EXPORT_PREFLIGHT_ACTION_ID.equals(id)) {
                    preflightAction.set(action);
                }
                return (Registration) () -> {};
            }
            return defaultValue(m.getReturnType());
        });
        final MenuRegistry menus = proxy(MenuRegistry.class, (p, m, args) -> {
            if ("contribute".equals(m.getName())) {
                return (Registration) () -> {};
            }
            return defaultValue(m.getReturnType());
        });
        final ExportSettingsContributionService exportService =
                proxy(ExportSettingsContributionService.class, (p, m, args) -> (Registration) () -> {});
        final PluginServiceDirectory services =
                proxy(PluginServiceDirectory.class, (p, m, args) -> switch (m.getName()) {
                    case "require" -> exportService;
                    case "find" -> Optional.empty();
                    default -> defaultValue(m.getReturnType());
                });
        final PluginLocalization localization = proxy(PluginLocalization.class, (p, m, args) -> {
            if ("text".equals(m.getName())) {
                return (String) args[0];
            }
            return defaultValue(m.getReturnType());
        });
        final PluginLogger logger = proxy(PluginLogger.class, (p, m, args) -> defaultValue(m.getReturnType()));
        final PluginContext context = proxy(PluginContext.class, (p, m, args) -> switch (m.getName()) {
            case "services" -> services;
            case "actions" -> actions;
            case "menus" -> menus;
            case "localization" -> localization;
            case "logger" -> logger;
            case "tasks" -> tasks;
            case "uiScheduler" -> uiScheduler;
            case "cubism" -> cubism;
            default -> defaultValue(m.getReturnType());
        });

        final ProtectedExportPlugin plugin = new ProtectedExportPlugin();
        plugin.init(context);
        plugin.enable();

        assertNotNull(preflightAction.get());
        assertFalse(ExportPreflightWindow.isLocatable(new RuntimeExportPreflightIssue(
                RuntimeExportPreflightStage.MODEL3,
                "m1",
                "model",
                "Model",
                "MODEL_GROUP_MISSING",
                RuntimeExportPreflightSeverity.WARNING,
                "msg",
                "fix",
                List.of())));

        if (!GraphicsEnvironment.isHeadless()) {
            // Invoke action on current thread (uiScheduler runs inline in test).
            preflightAction.get().handler().accept(null);
            assertNotNull(submittedRequest.get());
            assertTrue(submittedRequest.get().id().value().startsWith("protected-export.preflight."));
            assertNotNull(plugin.preflightWindowForTest());

            // Test locate callback directly through window's locate path.
            final RuntimeExportPreflightIssue artMeshIssue = new RuntimeExportPreflightIssue(
                    RuntimeExportPreflightStage.MOC3,
                    "ArtMesh_Hair_Front",
                    "art_mesh",
                    "Hair Front",
                    "CLIP_MASK_LIMIT_EXCEEDED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Too many clip masks",
                    "Reduce clip masks",
                    List.of());
            assertTrue(ExportPreflightWindow.isLocatable(artMeshIssue));
            plugin.locatePreflightIssue(context, getRegistrationToken(plugin), artMeshIssue);
            assertEquals(List.of(new ArtMeshId("ArtMesh_Hair_Front")), selectedArtMeshes);

            // Disabling cancels active preflight task and runs UI teardown.
            plugin.disable();
            assertTrue(taskCanceled.get());
            assertTrue(uiTeardownCalled.get());
        } else {
            plugin.disable();
        }
    }

    private static Object getRegistrationToken(final ProtectedExportPlugin plugin) {
        try {
            final var field = ProtectedExportPlugin.class.getDeclaredField("registrationToken");
            field.setAccessible(true);
            return field.get(plugin);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    private static RuntimeExportPreflightReport sampleReport() {
        final List<RuntimeExportPreflightIssue> issues = List.of(
                new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.MOC3,
                        "ArtMesh_Hair_Front",
                        "art_mesh",
                        "Hair Front",
                        "CLIP_MASK_LIMIT_EXCEEDED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "ArtMesh uses 42 clipping masks, exceeding the Cubism 5.0 runtime limit of 36.",
                        "Reduce clipping mask references on ArtMesh_Hair_Front to 36 or fewer, or target Cubism 5.3.",
                        List.of()),
                new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.TEXTURES,
                        "ArtMesh_Ribbon_Back",
                        "art_mesh",
                        "Ribbon Back",
                        "TEXTURE_ATLAS_UNASSIGNED_DRAWABLE",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Drawable is not assigned to any texture atlas page.",
                        "Open Edit Texture Atlas and place ArtMesh_Ribbon_Back onto an atlas page.",
                        List.of()),
                new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.PHYSICS3,
                        "PhysicsSetting2",
                        "physics_group",
                        "Hair Side Sway",
                        "PHYSICS_EMPTY_OUTPUTS",
                        RuntimeExportPreflightSeverity.WARNING,
                        "Physics group has pendulum chains but zero output parameter bindings.",
                        "Bind at least one output parameter or remove the unused physics group.",
                        List.of()),
                new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.CDI3,
                        "ParamHairFront",
                        "parameter",
                        "Hair Front",
                        "CDI_DUPLICATE_DISPLAY_NAME",
                        RuntimeExportPreflightSeverity.WARNING,
                        "Duplicate display name 'Hair Front' shared by multiple parameters.",
                        "Assign unique display names in Parameter Settings for clearer runtime debugging.",
                        List.of()));

        final List<RuntimeExportPreflightStageSummary> stages = List.of(
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.MOC3,
                        RuntimeExportPreflightStageStatus.BLOCKED,
                        1,
                        0,
                        0,
                        "1 blocking MOC3 constraint violation"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.TEXTURES,
                        RuntimeExportPreflightStageStatus.BLOCKED,
                        1,
                        0,
                        0,
                        "1 drawable missing atlas assignment"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.MOTION3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        0,
                        0,
                        "3 motion scenes validated"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.EXP3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        0,
                        0,
                        "6 expressions validated"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.POSE3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        0,
                        0,
                        "2 pose groups validated"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.USERDATA3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        0,
                        0,
                        "No invalid user data entries"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.FADE,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        0,
                        0,
                        "Fade timings within bounds"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.CDI3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        1,
                        0,
                        "1 display name warning"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.MODEL3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        0,
                        0,
                        "Model3 manifest references consistent"),
                new RuntimeExportPreflightStageSummary(
                        RuntimeExportPreflightStage.PHYSICS3,
                        RuntimeExportPreflightStageStatus.PASSED,
                        0,
                        1,
                        0,
                        "1 physics warning"));

        return new RuntimeExportPreflightReport(
                RuntimeExportPreflightDecision.BLOCKED,
                CubismMocFormat.V5_00_00,
                "snapshot-v42",
                stages,
                issues,
                issues.size(),
                2,
                2,
                false,
                RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS);
    }

    private static <T extends Component> T findFirst(final Container root, final Class<T> type) {
        for (final Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                final T found = findFirst(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JButton findButton(final Container root, final String exactText) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JButton btn && exactText.equals(btn.getText())) {
                return btn;
            }
            if (child instanceof Container container) {
                final JButton found = findButton(container, exactText);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JButton findButtonStartingWith(final Container root, final String prefix) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JButton btn
                    && btn.getText() != null
                    && btn.getText().startsWith(prefix)) {
                return btn;
            }
            if (child instanceof Container container) {
                final JButton found = findButtonStartingWith(container, prefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler);
    }

    private static Object defaultValue(final Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0.0;
        }
        if (type == float.class) {
            return 0.0f;
        }
        return null;
    }
}
