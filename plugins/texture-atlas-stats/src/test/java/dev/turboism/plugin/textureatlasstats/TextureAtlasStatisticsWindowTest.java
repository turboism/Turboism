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
import java.awt.GraphicsEnvironment;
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

                window.scaleHalfButton().doClick();
                window.scaleDoubleButton().doClick();
                window.scaleResetButton().doClick();
                assertEquals(3, actions.scaleCalls.size());
                assertEquals("img-over", actions.scaleCalls.get(0).modelImageId());
                assertEquals(1.0, actions.scaleCalls.get(0).requestedScale(), 1e-6); // 2.0 * 0.5
                assertEquals(4.0, actions.scaleCalls.get(1).requestedScale(), 1e-6); // 2.0 * 2.0
                assertEquals(1.0, actions.scaleCalls.get(2).requestedScale(), 1e-6); // reset 1.0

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

    private static TextureAtlasStatisticsSnapshot sampleSnapshot(final TextureAtlasBudgetConfig config) {
        final TextureAtlasEditorPage page0 = new TextureAtlasEditorPage(
                0,
                "Page 0",
                2048,
                2048,
                true,
                List.of(new TextureAtlasEditorItem(
                        "img-bal", "Face", 0, 512, 512, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 512.0, 512.0)));
        final TextureAtlasEditorPage page1 = new TextureAtlasEditorPage(
                1,
                "Page 1",
                1024,
                1024,
                false,
                List.of(new TextureAtlasEditorItem(
                        "img-over", "Hair Highlight", 1, 256, 256, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 512.0, 512.0)));
        final ArtMeshTexelDensity over = new ArtMeshTexelDensity(
                "m-over",
                "Hair Highlight",
                "img-over",
                256,
                256,
                2.0,
                4.0,
                8.0,
                1.0,
                TexelDensityStatus.OVER_SAMPLED,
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
        final TexelDensitySummary summary =
                new TexelDensitySummary(2.0, 2, 2.0, 2.0, 8.0, 0, 1, 1, List.of(over), List.of(over, bal));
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
