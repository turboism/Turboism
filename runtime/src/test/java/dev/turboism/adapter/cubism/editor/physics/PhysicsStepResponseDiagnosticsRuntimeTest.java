package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Graphics2D;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

@SwingUiTest
final class PhysicsStepResponseDiagnosticsRuntimeTest {

    @Test
    void stepHoldScenarioWaveformHoldsOneSecondAndReleasesToThreePointFiveSeconds() {
        final PhysicsSimulatorService.TransientSimulationRequest request =
                PhysicsSimulatorService.TransientSimulationRequest.stepHold(List.of("PhysicsSetting1"), 1);

        assertEquals(
                List.of(PhysicsSimulatorService.TransientSimulationRequest.SCENARIO_STEP_HOLD), request.scenarios());
        assertEquals(60, request.excitationFrames());
        assertEquals(150, request.decayFrames());
        assertFalse(request.applyToLiveOutputs());

        final NativePhysicsTransientSupport.TransientWaveform waveform =
                NativePhysicsTransientSupport.TransientWaveform.parse(
                        request.scenarios().get(0));
        // During the 1.0s hold (frames 0..59), waveform stays at +1.0.
        assertEquals(1.0F, waveform.sample(0, 60), 1.0E-5F);
        assertEquals(1.0F, waveform.sample(30, 60), 1.0E-5F);
        assertEquals(1.0F, waveform.sample(59, 60), 1.0E-5F);
    }

    @Test
    void evaluateChannelComputesUnclampedReachAndNormalizedSampledTrace() {
        final Object fakeOutput = new Object() {
            @SuppressWarnings("unused")
            public float getValueBelowMinimum() {
                return 0.0F;
            }

            @SuppressWarnings("unused")
            public float getValueExceededMaximum() {
                return 1.35F;
            }
        };
        final NativePhysicsTransientSupport.OutputChannelBinding binding =
                new NativePhysicsTransientSupport.OutputChannelBinding(
                        fakeOutput,
                        null,
                        null,
                        "ParamHairFront",
                        1,
                        "ANGLE",
                        100.0F,
                        1.0F,
                        -1.0F,
                        1.0F,
                        0.0F,
                        1.0F,
                        null);
        final float[] trace = new float[210];
        for (int i = 0; i < 60; i++) {
            trace[i] = 1.0F;
        }
        for (int i = 60; i < 210; i++) {
            trace[i] = (float) Math.exp(-(i - 60) / 25.0);
        }
        final PhysicsSimulatorService.TransientSimulationRequest request =
                PhysicsSimulatorService.TransientSimulationRequest.stepHold(List.of("PhysicsSetting1"), 2);
        final PhysicsSimulatorService.TransientChannelMetric metric =
                NativePhysicsTransientSupport.computeTransientChannelMetric(
                        PhysicsSimulatorService.TransientSimulationRequest.SCENARIO_STEP_HOLD,
                        "PhysicsSetting1",
                        binding,
                        0.0F,
                        trace,
                        60,
                        150,
                        request);

        assertEquals(1.0F, metric.peakRatio(), 0.01F);
        assertEquals(1.35F, metric.reach(), 0.01F, "unclamped reach must reflect exceeded maximum");
        assertEquals(105, metric.sampledTrace().size());
        assertEquals(105, metric.normalizedSampledTrace().size());
        assertEquals(1.0F, metric.normalizedSampledTrace().get(0), 0.01F);
        assertTrue(metric.settleSeconds() > 0.5F, "decay trace should report non-zero settle time");
    }

    @Test
    void responseGraphCanvasCachesPathsByRevisionAndDimensionsAndRendersLightAndDarkThemes() throws Exception {
        final HostPanelItem.ResponseGraph graph = buildSampleGraph("PhysicsSetting1:rev-a");
        final PhysicsResponseGraphCanvas canvas = new PhysicsResponseGraphCanvas(graph, false);
        canvas.setSize(320, canvas.getPreferredSize().height);

        renderToImage(canvas, 320, canvas.getPreferredSize().height);
        assertEquals(1, canvas.pathRebuildCount(), "initial paint builds cached paths once");

        // Second paint with identical revision and dimensions reuses cached paths.
        renderToImage(canvas, 320, canvas.getPreferredSize().height);
        assertEquals(1, canvas.pathRebuildCount(), "same revision and size must reuse cached paths");

        // Theme switch does not invalidate geometry cache.
        canvas.setDarkTheme(true);
        renderToImage(canvas, 320, canvas.getPreferredSize().height);
        assertEquals(1, canvas.pathRebuildCount(), "theme toggle must preserve cached geometry paths");

        // Resize invalidates path cache.
        canvas.setSize(360, canvas.getPreferredSize().height);
        renderToImage(canvas, 360, canvas.getPreferredSize().height);
        assertEquals(2, canvas.pathRebuildCount(), "resize must rebuild cached paths");

        if (Boolean.getBoolean("turboism.renderStepResponseScreenshots")) {
            final int width = 340;
            final PhysicsResponseGraphCanvas shotCanvas =
                    new PhysicsResponseGraphCanvas(buildSampleGraph("PhysicsSetting1:screenshot"), false);
            final int height = shotCanvas.getPreferredSize().height;
            shotCanvas.setSize(width, height);

            final BufferedImage light = renderToImage(shotCanvas, width, height);
            ImageIO.write(light, "PNG", new File("/tmp/step-response-light.png"));

            shotCanvas.setDarkTheme(true);
            final BufferedImage dark = renderToImage(shotCanvas, width, height);
            ImageIO.write(dark, "PNG", new File("/tmp/step-response-dark.png"));
        }
    }

    @Test
    void revisionFingerprintChangesWhenGroupEnableOrNameChanges() {
        final Object enabledGroup = new FakeGroup(true);
        final Object disabledGroup = new FakeGroup(false);
        final String fp1 =
                PhysicsSettingsRevisionFingerprint.compute(null, enabledGroup, "G1", "Hair", java.util.Map.of());
        final String fp2 =
                PhysicsSettingsRevisionFingerprint.compute(null, enabledGroup, "G1", "Hair", java.util.Map.of());
        final String fp3 =
                PhysicsSettingsRevisionFingerprint.compute(null, disabledGroup, "G1", "Hair", java.util.Map.of());
        final String fp4 =
                PhysicsSettingsRevisionFingerprint.compute(null, enabledGroup, "G1", "Ribbon", java.util.Map.of());

        assertEquals(fp1, fp2, "identical inputs must yield identical deterministic fingerprint");
        assertNotEquals(fp1, fp3, "toggling enable flag must change fingerprint");
        assertNotEquals(fp1, fp4, "changing group name must change fingerprint");
        assertEquals(16, fp1.length(), "fingerprint must be a 16-char 64-bit hex digest");
    }

    @Test
    void responseGraphCanvasUpdatesInPlaceAndRebuildsPathsOnlyWhenRevisionChanges() {
        final HostPanelItem.ResponseGraph rev1 = buildSampleGraph("PhysicsSetting1:rev-1");
        final HostPanelItem.ResponseGraph rev2 = buildSampleGraph("PhysicsSetting1:rev-2");
        final PhysicsResponseGraphCanvas canvas = new PhysicsResponseGraphCanvas(rev1, false);
        final int height = canvas.getPreferredSize().height;
        canvas.setSize(320, height);

        renderToImage(canvas, 320, height);
        assertEquals(1, canvas.pathRebuildCount());

        // Identical graph and theme short-circuit cleanly.
        assertFalse(canvas.updateGraph(rev1, false));
        renderToImage(canvas, 320, height);
        assertEquals(1, canvas.pathRebuildCount(), "identical graph must not invalidate cached geometry");

        // Updated revision updates graph in-place without recreating canvas.
        assertFalse(canvas.updateGraph(rev2, false), "same series count and height keeps layout size stable");
        assertEquals("PhysicsSetting1:rev-2", canvas.graph().revisionKey());
        renderToImage(canvas, 320, height);
        assertEquals(2, canvas.pathRebuildCount(), "new revision must rebuild geometry paths on next paint");
    }

    @Test
    void responseGraphCanvasResolvesPerLegendRowTooltipsAndFallsBackToGraphTooltip() {
        final HostPanelItem.ResponseGraph graph = buildSampleGraph("PhysicsSetting1:tooltip-test");
        final PhysicsResponseGraphCanvas canvas = new PhysicsResponseGraphCanvas(graph, false);

        // Before layout (height == 0), getToolTipText safely falls back to graph tooltip.
        assertEquals(
                graph.tooltip(),
                canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 20, 120, 0, false)));
        assertEquals(graph.tooltip(), canvas.getToolTipText(null));

        final int height = canvas.getPreferredSize().height;
        canvas.setSize(320, height);
        final int legendStartY = canvas.legendStartY(height);

        // Hovering inside the plot area returns the overall graph tooltip.
        assertEquals(
                graph.tooltip(),
                canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, 24, 0, false)));

        // Hovering legend row 0 returns ParamHairFront summary tooltip.
        assertEquals(
                "ParamHairFront: 82%, 1.35s",
                canvas.getToolTipText(
                        new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, legendStartY + 4, 0, false)));

        // Hovering legend row 1 returns ParamHairSide summary tooltip.
        assertEquals(
                "ParamHairSide: 124% clip, 2.18s",
                canvas.getToolTipText(
                        new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, legendStartY + 22, 0, false)));

        // Hovering below the last legend row falls back to the overall graph tooltip.
        assertEquals(
                graph.tooltip(),
                canvas.getToolTipText(
                        new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, legendStartY + 50, 0, false)));

        // When graph tooltip is null and a series has a blank tooltip, row 0 returns null while row 1 returns its
        // tooltip.
        final HostPanelItem.ResponseGraph seriesOnlyGraph = HostPanelItem.responseGraph(
                "PhysicsSetting1:series-only",
                3.5F,
                1.0F,
                1.0F,
                List.of(1.0F, 0.0F),
                List.of(
                        new HostPanelItem.ResponseSeries("ParamA", List.of(0.0F, 0.5F), 50.0F, false, "1.00s", "   "),
                        new HostPanelItem.ResponseSeries(
                                "ParamB", List.of(0.0F, 0.8F), 80.0F, false, "1.20s", "ParamB detail")),
                112,
                null);
        canvas.updateGraph(seriesOnlyGraph, false);
        assertEquals(
                null,
                canvas.getToolTipText(
                        new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, legendStartY + 4, 0, false)));
        assertEquals(
                "ParamB detail",
                canvas.getToolTipText(
                        new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, legendStartY + 22, 0, false)));
        assertEquals(
                null, canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0L, 0, 40, 24, 0, false)));
    }

    @Test
    void continuousMouseDraggedSkipsFullRefreshAndFlushesOnceOnMouseReleased() throws Exception {
        final AtomicInteger fullRefreshCount = new AtomicInteger();
        final AtomicInteger dragRowSyncCount = new AtomicInteger();
        final JPanel panel = new JPanel();
        final Object fakeWidget = new Object() {
            @SuppressWarnings("unused")
            public JPanel getJComponent() {
                return panel;
            }
        };
        final NativePhysicsParameterSurfaceSupport.PanelEventBridge bridge =
                new NativePhysicsParameterSurfaceSupport.PanelEventBridge(
                        () -> false,
                        () -> false,
                        () -> true,
                        fullRefreshCount::incrementAndGet,
                        dragRowSyncCount::incrementAndGet,
                        () -> {});
        final JFrame frame = new JFrame("drag-convergence-test");
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.getContentPane().add(panel);
                frame.pack();
                bridge.installOnEdt(fakeWidget, null, fakeWidget);
            });
            SwingUtilities.invokeAndWait(() -> {});
            fullRefreshCount.set(0);
            dragRowSyncCount.set(0);

            // Dispatch a burst of 20 MOUSE_DRAGGED events.
            SwingUtilities.invokeAndWait(() -> {
                for (int i = 0; i < 20; i++) {
                    final MouseEvent drag = new MouseEvent(
                            panel,
                            MouseEvent.MOUSE_DRAGGED,
                            System.currentTimeMillis(),
                            0,
                            10 + i,
                            10,
                            0,
                            false,
                            MouseEvent.BUTTON1);
                    for (final AWTEventListener listener :
                            Toolkit.getDefaultToolkit().getAWTEventListeners()) {
                        listener.eventDispatched(drag);
                    }
                }
            });
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(0, fullRefreshCount.get(), "continuous MOUSE_DRAGGED must not trigger full refresh");
            assertEquals(
                    1,
                    dragRowSyncCount.get(),
                    "burst of MOUSE_DRAGGED events must coalesce to one lightweight row sync");

            // Dispatch MOUSE_RELEASED -> triggers one coalesced full refresh.
            SwingUtilities.invokeAndWait(() -> {
                final MouseEvent release = new MouseEvent(
                        panel,
                        MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        30,
                        10,
                        1,
                        false,
                        MouseEvent.BUTTON1);
                for (final AWTEventListener listener :
                        Toolkit.getDefaultToolkit().getAWTEventListeners()) {
                    listener.eventDispatched(release);
                }
            });
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(
                    1, fullRefreshCount.get(), "MOUSE_RELEASED must trigger one full refresh for diagnostics sync");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                bridge.detachOnEdt();
                frame.dispose();
            });
        }
    }

    private static final class FakeGroup {
        private final boolean enabled;

        private FakeGroup(final boolean enabled) {
            this.enabled = enabled;
        }

        @SuppressWarnings("unused")
        public boolean getEnable() {
            return enabled;
        }
    }

    private static BufferedImage renderToImage(final PhysicsResponseGraphCanvas canvas, final int w, final int h) {
        final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = img.createGraphics();
        try {
            canvas.paint(g2);
        } finally {
            g2.dispose();
        }
        return img;
    }

    private static HostPanelItem.ResponseGraph buildSampleGraph(final String revisionKey) {
        final int total = 210;
        final List<Float> input = new ArrayList<>(total);
        final List<Float> hairFront = new ArrayList<>(total);
        final List<Float> hairSide = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            final float t = i / 60.0F;
            final float in = i < 60 ? 1.0F : 0.0F;
            input.add(in);
            // Underdamped channel that stays within ±1.0 (~82% peak).
            final float y1 = i < 60
                    ? (float) (0.76 * (1.0 - Math.exp(-3.2 * t) * Math.cos(8.5 * t)))
                    : (float) (0.76 * Math.exp(-2.4 * (t - 1.0)) * Math.cos(8.5 * (t - 1.0)));
            hairFront.add(y1);
            // Overdriven channel that clips above 1.0 (~124% reach, clamped visually at ±1.0).
            final float raw2 = i < 60
                    ? (float) (1.10 * (1.0 - Math.exp(-2.2 * t) * Math.cos(10.0 * t)))
                    : (float) (1.05 * Math.exp(-1.7 * (t - 1.0)) * Math.cos(10.0 * (t - 1.0)));
            hairSide.add(Math.max(-1.0F, Math.min(1.0F, raw2)));
        }
        return HostPanelItem.responseGraph(
                revisionKey,
                3.5F,
                1.0F,
                1.0F,
                input,
                List.of(
                        new HostPanelItem.ResponseSeries(
                                "ParamHairFront", hairFront, 82.0F, false, "1.35s", "ParamHairFront: 82%, 1.35s"),
                        new HostPanelItem.ResponseSeries(
                                "ParamHairSide", hairSide, 124.0F, true, "2.18s", "ParamHairSide: 124% clip, 2.18s")),
                112,
                "60Hz step-hold (1.0s) and release (3.5s) response");
    }
}
