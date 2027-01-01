package dev.turboism.plugin.textureatlasstats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityStatus;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.border.CompoundBorder;
import javax.swing.border.LineBorder;
import org.junit.jupiter.api.Test;

class TextureAtlasStatisticsWindowTest {

    @Test
    void rendersBudgetCardsPagesVramColumnAndInteractiveActions() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing window test requires non-headless display (xvfb-run)");

        final PluginLocalization i18n = loadEnglishLocalization();
        final RecordingActions actions = new RecordingActions();
        final AtomicReference<TextureAtlasStatisticsWindow> windowRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final TextureAtlasStatisticsWindow window =
                        TextureAtlasStatisticsWindow.create(i18n, actions, () -> {});
                assertNotNull(window);
                windowRef.set(window);

                final TextureAtlasStatisticsSnapshot snapshot =
                        sampleSnapshot(new TextureAtlasBudgetConfig(16.0, 4, 85.0));
                window.update(snapshot);

                // Top cards reflect exceeded VRAM (20.00 / 16.0 MB -> Over Budget with error foreground)
                assertTrue(window.vramValueLabel().getText().contains("20.00 / 16.0 MB"));
                assertEquals(
                        TurboismThemeTokens.errorForeground(),
                        window.vramValueLabel().getForeground());
                assertTrue(window.pagesBudgetValueLabel().getText().contains("2 / 4"));

                // Pages table has 5 columns including VRAM (MB)
                assertEquals(5, window.pagesTable().getColumnCount());
                assertEquals(
                        "VRAM (MB)", window.pagesTable().getColumnName(TextureAtlasStatisticsTables.PAGE_COL_VRAM));
                assertEquals(
                        16.0,
                        ((Number) window.pagesTable()
                                        .getModel()
                                        .getValueAt(0, TextureAtlasStatisticsTables.PAGE_COL_VRAM))
                                .doubleValue(),
                        1e-6);
                assertEquals(
                        4.0,
                        ((Number) window.pagesTable()
                                        .getModel()
                                        .getValueAt(1, TextureAtlasStatisticsTables.PAGE_COL_VRAM))
                                .doubleValue(),
                        1e-6);

                // Pages table double-click and Switch to Page button invoke selectPage
                assertFalse(window.switchPageButton().isEnabled());
                window.pagesTable().setRowSelectionInterval(1, 1);
                assertTrue(window.switchPageButton().isEnabled());
                window.switchPageButton().doClick();
                assertEquals(List.of(1), actions.selectedPages);

                window.pagesTable()
                        .dispatchEvent(new MouseEvent(
                                window.pagesTable(),
                                MouseEvent.MOUSE_CLICKED,
                                System.currentTimeMillis(),
                                0,
                                10,
                                30,
                                2,
                                false));
                assertEquals(List.of(1, 1), actions.selectedPages);

                // Density table selection enables Go to Page, Focus ArtMesh, 0.5x, 1.0x, 2.0x
                assertFalse(window.goToPageButton().isEnabled());
                assertFalse(window.scaleHalfButton().isEnabled());
                window.densityTable().setRowSelectionInterval(0, 0);
                assertTrue(window.goToPageButton().isEnabled());
                assertTrue(window.focusMeshButton().isEnabled());
                assertTrue(window.scaleHalfButton().isEnabled());
                assertTrue(window.scaleResetButton().isEnabled());
                assertTrue(window.scaleDoubleButton().isEnabled());

                window.goToPageButton().doClick();
                assertEquals(1, actions.selectedPages.get(actions.selectedPages.size() - 1));

                window.focusMeshButton().doClick();
                assertEquals(List.of("m-over"), actions.focusedMeshes);

                actions.onScale = (modelImageId, requestedScale) -> {
                    final double clamped = Math.max(
                            AtlasWindowActions.MIN_SAFE_SCALE,
                            Math.min(AtlasWindowActions.MAX_SAFE_SCALE, requestedScale));
                    final boolean wasClamped = Math.abs(clamped - requestedScale) > 1e-9;
                    window.update(sampleSnapshot(new TextureAtlasBudgetConfig(16.0, 4, 85.0), clamped, true));
                    return AtlasWindowActions.ScaleActionResult.applied(requestedScale, clamped, wasClamped);
                };

                window.scaleHalfButton().doClick();
                window.scaleDoubleButton().doClick();
                window.scaleResetButton().doClick();
                assertEquals(3, actions.scaleCalls.size());
                assertEquals("img-over", actions.scaleCalls.get(0).modelImageId());
                assertEquals(1.0, actions.scaleCalls.get(0).requestedScale(), 1e-6); // 2.0 * 0.5
                assertEquals(2.0, actions.scaleCalls.get(1).requestedScale(), 1e-6); // 1.0 * 2.0 (uses refreshed scale)
                assertEquals(1.0, actions.scaleCalls.get(2).requestedScale(), 1e-6); // reset 1.0
                assertTrue(
                        window.densityStatusLabel().getText().contains("1.00x"),
                        "scale success feedback should be shown: "
                                + window.densityStatusLabel().getText());

                // Budget spinner edit and Reset button trigger callbacks immediately
                window.maxVramSpinner().setValue(64.0);
                assertFalse(actions.budgetUpdates.isEmpty());
                assertEquals(
                        64.0,
                        actions.budgetUpdates
                                .get(actions.budgetUpdates.size() - 1)
                                .maxVramMegabytes(),
                        1e-6);

                window.resetBudgetButton().doClick();
                assertEquals(1, actions.resetCount);
            });
        } finally {
            final TextureAtlasStatisticsWindow window = windowRef.get();
            if (window != null) {
                SwingUtilities.invokeAndWait(window::close);
            }
        }
    }

    @Test
    void disablesActionsFailClosedWhenSessionOrMappingUnavailable() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing window test requires non-headless display (xvfb-run)");

        final PluginLocalization i18n = loadEnglishLocalization();
        final RecordingActions actions = new RecordingActions();
        actions.sessionAvailable = false;
        actions.focusAvailable = false;
        final AtomicReference<TextureAtlasStatisticsWindow> windowRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final TextureAtlasStatisticsWindow window =
                        TextureAtlasStatisticsWindow.create(i18n, actions, () -> {});
                assertNotNull(window);
                windowRef.set(window);

                window.update(sampleSnapshot(TextureAtlasBudgetConfig.DEFAULTS));
                window.densityTable().setRowSelectionInterval(0, 0);
                window.pagesTable().setRowSelectionInterval(0, 0);

                assertFalse(window.goToPageButton().isEnabled());
                assertFalse(window.focusMeshButton().isEnabled());
                assertFalse(window.scaleHalfButton().isEnabled());
                assertFalse(window.scaleResetButton().isEnabled());
                assertFalse(window.scaleDoubleButton().isEnabled());
                assertFalse(window.switchPageButton().isEnabled());
            });
        } finally {
            final TextureAtlasStatisticsWindow window = windowRef.get();
            if (window != null) {
                SwingUtilities.invokeAndWait(window::close);
            }
        }
    }

    @Test
    void keepsVramCardOkWhenOnlyPageCountOrOccupancyAlerts() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing window test requires non-headless display (xvfb-run)");

        final PluginLocalization i18n = loadEnglishLocalization();
        final RecordingActions actions = new RecordingActions();
        final AtomicReference<TextureAtlasStatisticsWindow> windowRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final TextureAtlasStatisticsWindow window =
                        TextureAtlasStatisticsWindow.create(i18n, actions, () -> {});
                assertNotNull(window);
                windowRef.set(window);

                // Page count exceeded (2 / 1) while VRAM (20.00 / 64.0 MB) is OK.
                window.update(sampleSnapshot(new TextureAtlasBudgetConfig(64.0, 1, 85.0)));
                assertTrue(
                        window.vramValueLabel().getText().contains("(OK)"),
                        "VRAM card must show OK when only page count exceeds budget: "
                                + window.vramValueLabel().getText());
                assertEquals(
                        TurboismThemeTokens.successForeground(),
                        window.vramValueLabel().getForeground());
                assertEquals(TurboismThemeTokens.borderColor(), outerBorderColor(window.vramCard()));
                assertEquals(
                        TurboismThemeTokens.errorForeground(),
                        window.pagesBudgetValueLabel().getForeground());

                // Single-page occupancy warning (87.9% >= 85%) while VRAM (4.00 / 64.0 MB) is OK.
                final TextureAtlasEditorPage highOccPage = new TextureAtlasEditorPage(
                        0,
                        "Page 0",
                        1024,
                        1024,
                        true,
                        List.of(new TextureAtlasEditorItem(
                                "img-big", "Big", 0, 960, 960, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 960.0, 960.0)));
                final TextureAtlasStatisticsSnapshot occWarnSnapshot = TextureAtlasStatisticsSnapshot.of(
                        true,
                        1,
                        1,
                        List.of(highOccPage),
                        Optional.of(highOccPage),
                        null,
                        new TextureAtlasBudgetConfig(64.0, 4, 85.0));
                window.update(occWarnSnapshot);
                assertTrue(
                        window.vramValueLabel().getText().contains("(OK)"),
                        "VRAM card must show OK when only page occupancy warns: "
                                + window.vramValueLabel().getText());
                assertEquals(
                        TurboismThemeTokens.successForeground(),
                        window.vramValueLabel().getForeground());
                assertEquals(TurboismThemeTokens.borderColor(), outerBorderColor(window.vramCard()));
                assertEquals(
                        TurboismThemeTokens.warningForeground(),
                        window.pagesBudgetValueLabel().getForeground());
            });
        } finally {
            final TextureAtlasStatisticsWindow window = windowRef.get();
            if (window != null) {
                SwingUtilities.invokeAndWait(window::close);
            }
        }
    }

    @Test
    void separatesStatusRowAtMinimumWidthAndShowsEmptySearchAndTransientScaleFeedback() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing window test requires non-headless display (xvfb-run)");

        final PluginLocalization i18n = loadEnglishLocalization();
        final RecordingActions actions = new RecordingActions();
        final AtomicReference<TextureAtlasStatisticsWindow> windowRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final TextureAtlasStatisticsWindow window =
                        TextureAtlasStatisticsWindow.create(i18n, actions, () -> {});
                assertNotNull(window);
                windowRef.set(window);

                window.dialog().setSize(new Dimension(660, 460));
                window.update(sampleSnapshot(TextureAtlasBudgetConfig.DEFAULTS, 3.0, true));
                window.dialog().doLayout();
                window.dialog().validate();

                // Verify densityStatusLabel sits on a dedicated row below the 5 action buttons.
                final Point buttonLoc = SwingUtilities.convertPoint(
                        window.scaleDoubleButton().getParent(),
                        window.scaleDoubleButton().getLocation(),
                        window.dialog().getContentPane());
                final Point statusLoc = SwingUtilities.convertPoint(
                        window.densityStatusLabel().getParent(),
                        window.densityStatusLabel().getLocation(),
                        window.dialog().getContentPane());
                assertTrue(
                        statusLoc.y >= buttonLoc.y + window.scaleDoubleButton().getHeight(),
                        "densityStatusLabel (y="
                                + statusLoc.y
                                + ") must be positioned below the action buttons row (bottom="
                                + (buttonLoc.y + window.scaleDoubleButton().getHeight())
                                + ")");

                // Empty search result shows dedicated feedback instead of clearing the status label.
                window.searchField().setText("nonexistent-mesh-query");
                assertEquals(0, window.densityTable().getRowCount());
                assertEquals(
                        "No ArtMesh matches the current search filter.",
                        window.densityStatusLabel().getText());

                // Clearing search restores the outlier row.
                window.searchField().setText("");
                assertEquals(1, window.densityTable().getRowCount());
                assertEquals("", window.densityStatusLabel().getText());

                // Async refresh after clamped scale preserves clamped feedback.
                window.densityTable().setRowSelectionInterval(0, 0);
                final AtomicReference<Runnable> deferredRefresh = new AtomicReference<>();
                actions.onScale = (modelImageId, requestedScale) -> {
                    final double clamped = Math.max(
                            AtlasWindowActions.MIN_SAFE_SCALE,
                            Math.min(AtlasWindowActions.MAX_SAFE_SCALE, requestedScale));
                    final boolean wasClamped = Math.abs(clamped - requestedScale) > 1e-9;
                    deferredRefresh.set(
                            () -> window.update(sampleSnapshot(TextureAtlasBudgetConfig.DEFAULTS, clamped, true)));
                    return AtlasWindowActions.ScaleActionResult.applied(requestedScale, clamped, wasClamped);
                };
                window.scaleDoubleButton().doClick(); // 3.0 * 2.0 = 6.0 -> clamped to 4.00x
                assertNotNull(deferredRefresh.get());
                deferredRefresh.get().run();
                assertEquals(
                        "Scale clamped to safe limit (4.00x).",
                        window.densityStatusLabel().getText());

                // Scaling into balanced range while "Imbalanced only" is checked removes row, disables buttons,
                // and keeps scale-applied feedback visible.
                window.densityTable().setRowSelectionInterval(0, 0);
                actions.onScale = (modelImageId, requestedScale) -> {
                    deferredRefresh.set(() ->
                            window.update(sampleSnapshot(TextureAtlasBudgetConfig.DEFAULTS, requestedScale, false)));
                    return AtlasWindowActions.ScaleActionResult.applied(requestedScale, requestedScale, false);
                };
                window.scaleResetButton().doClick();
                deferredRefresh.get().run();
                assertEquals(0, window.densityTable().getRowCount());
                assertFalse(window.goToPageButton().isEnabled());
                assertFalse(window.focusMeshButton().isEnabled());
                assertFalse(window.scaleHalfButton().isEnabled());
                assertFalse(window.scaleResetButton().isEnabled());
                assertFalse(window.scaleDoubleButton().isEnabled());
                assertEquals(
                        "Updated atlas scale to 1.00x.",
                        window.densityStatusLabel().getText());
            });
        } finally {
            final TextureAtlasStatisticsWindow window = windowRef.get();
            if (window != null) {
                SwingUtilities.invokeAndWait(window::close);
            }
        }
    }

    private static java.awt.Color outerBorderColor(final javax.swing.JPanel card) {
        final CompoundBorder compound = (CompoundBorder) card.getBorder();
        final LineBorder line = (LineBorder) compound.getOutsideBorder();
        return line.getLineColor();
    }

    private static TextureAtlasStatisticsSnapshot sampleSnapshot(final TextureAtlasBudgetConfig config) {
        return sampleSnapshot(config, 2.0, true);
    }

    private static TextureAtlasStatisticsSnapshot sampleSnapshot(
            final TextureAtlasBudgetConfig config, final double overScale, final boolean overStillOutlier) {
        final TextureAtlasEditorPage page0 = new TextureAtlasEditorPage(
                0,
                "Page 0",
                2048,
                2048,
                true,
                List.of(new TextureAtlasEditorItem(
                        "img-bal", "Face", 0, 512, 512, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 512.0, 512.0)));
        final double scaledSize = 256.0 * overScale;
        final TextureAtlasEditorPage page1 = new TextureAtlasEditorPage(
                1,
                "Page 1",
                1024,
                1024,
                false,
                List.of(new TextureAtlasEditorItem(
                        "img-over",
                        "Hair Highlight",
                        1,
                        256,
                        256,
                        0.0,
                        0.0,
                        0.0,
                        overScale,
                        0.0,
                        0.0,
                        scaledSize,
                        scaledSize)));
        final ArtMeshTexelDensity over = new ArtMeshTexelDensity(
                "m-over",
                "Hair Highlight",
                "img-over",
                256,
                256,
                overScale,
                4.0,
                4.0 * overScale,
                overStillOutlier ? 1.0 : 0.0,
                overStillOutlier ? TexelDensityStatus.OVER_SAMPLED : TexelDensityStatus.BALANCED,
                12,
                100.0,
                1600.0);
        final ArtMeshTexelDensity bal = new ArtMeshTexelDensity(
                "m-bal",
                "Face",
                "img-bal",
                512,
                512,
                1.0,
                2.0,
                2.0,
                0.0,
                TexelDensityStatus.BALANCED,
                24,
                400.0,
                1600.0);
        final List<ArtMeshTexelDensity> outliers = overStillOutlier ? List.of(over) : List.of();
        final TexelDensitySummary summary = new TexelDensitySummary(
                2.0,
                2,
                2.0,
                2.0,
                4.0 * overScale,
                0,
                overStillOutlier ? 1 : 2,
                overStillOutlier ? 1 : 0,
                outliers,
                List.of(over, bal));
        return TextureAtlasStatisticsSnapshot.of(
                true, 42, 18, List.of(page0, page1), Optional.of(page0), summary, config);
    }

    private static PluginLocalization loadEnglishLocalization() throws Exception {
        final Properties props = new Properties();
        try (InputStream in = TextureAtlasStatisticsWindowTest.class.getResourceAsStream(
                "/META-INF/turboism/i18n/messages_en.properties")) {
            assertNotNull(in, "messages_en.properties must exist on classpath");
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    private record ScaleCall(String modelImageId, double requestedScale) {}

    private static final class RecordingActions implements AtlasWindowActions {
        boolean sessionAvailable = true;
        boolean focusAvailable = true;
        final List<Integer> selectedPages = new ArrayList<>();
        final List<String> focusedMeshes = new ArrayList<>();
        final List<ScaleCall> scaleCalls = new ArrayList<>();
        final List<TextureAtlasBudgetConfig> budgetUpdates = new ArrayList<>();
        java.util.function.BiFunction<String, Double, ScaleActionResult> onScale;
        int resetCount;

        @Override
        public void refresh() {}

        @Override
        public boolean isSessionAvailable() {
            return sessionAvailable;
        }

        @Override
        public boolean isModelFocusAvailable() {
            return focusAvailable;
        }

        @Override
        public boolean selectPage(final int pageIndex) {
            if (!sessionAvailable) {
                return false;
            }
            selectedPages.add(pageIndex);
            return true;
        }

        @Override
        public boolean focusArtMesh(final String artMeshId) {
            if (!focusAvailable) {
                return false;
            }
            focusedMeshes.add(artMeshId);
            return true;
        }

        @Override
        public ScaleActionResult scaleModelImage(final String modelImageId, final double requestedScale) {
            scaleCalls.add(new ScaleCall(modelImageId, requestedScale));
            if (onScale != null) {
                return onScale.apply(modelImageId, requestedScale);
            }
            return ScaleActionResult.applied(requestedScale, requestedScale, false);
        }

        @Override
        public void updateBudget(final TextureAtlasBudgetConfig nextConfig) {
            budgetUpdates.add(nextConfig);
        }

        @Override
        public void resetBudget() {
            resetCount++;
        }
    }
}
