package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.PaletteRowAction;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class PaletteAppearanceCoalescingTest {
    private static final long HOST_GENERATION = 5;
    private static final int BATCH_SIZE = 100;

    @Test
    void edtBatchRegisterAndRevokeAcrossAllPropertiesCoalescesToSingleBroadcastAndRebuild() throws Exception {
        final var coordinator = new PaletteAppearanceCoordinator();
        final var scope = scope("content", HOST_GENERATION);
        coordinator.reconcile(scope);
        final var lockIcon = new ImageIcon(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
        coordinator.bindNativeIconResolver((ref, disabled) -> Optional.of(lockIcon));

        final var notifications = new AtomicInteger();
        final var rebuilds = new AtomicInteger();
        coordinator.bindParameterRowSource(() -> {
            rebuilds.incrementAndGet();
            return List.of();
        });
        final var provider = new ParameterControlAppearanceProvider(HOST_GENERATION, coordinator);
        final var subscription = coordinator.onChange(notifications::incrementAndGet);

        final var label0 = new JLabel("Param0");
        final var nativeForeground = Color.BLACK;
        final var nativeBackground = Color.WHITE;
        final var nativeFont = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        label0.setForeground(nativeForeground);
        label0.setBackground(nativeBackground);
        label0.setFont(nativeFont);
        final var row0 = new JPanel(null);
        row0.setSize(180, 24);
        final var drag0 = new JPanel();
        final var field0 = new JTextField("0");
        row0.add(label0);
        row0.add(drag0);
        row0.add(field0);
        final var controls0 = new ParameterEditorControls(row0, drag0, field0);

        SwingUtilities.invokeAndWait(
                () -> provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "Param0", label0, controls0));

        final var textColor = new UiColor(0x11 / 255.0F, 0x22 / 255.0F, 0x33 / 255.0F, 1.0F);
        final var backgroundColor = new UiColor(0xEE / 255.0F, 0xDD / 255.0F, 0xCC / 255.0F, 1.0F);
        final var lockAction = new PaletteRowAction(
                new UiIconRef(CubismIcon.LOCK), PaletteRowAction.State.LOCKED, "Locked", () -> {}, true);
        final List<Registration> active = new ArrayList<>();

        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < BATCH_SIZE; i++) {
                final String id = "Param" + i;
                final Registration initial = coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                        new UiColor(0.9F, 0.1F, 0.1F, 1.0F));
                initial.close();
                active.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                        textColor));
                active.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.BACKGROUND_COLOR,
                        backgroundColor));
                active.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.FONT_SIZE,
                        16.0F));
                active.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.BOLD,
                        true));
                active.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.ITALIC,
                        true));
                active.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.LEADING_ACTION,
                        lockAction));
            }
            assertEquals(0, notifications.get());
            assertEquals(0, rebuilds.get());
        });

        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(1, notifications.get());
        assertEquals(1, rebuilds.get());
        assertEquals(new Color(0x11, 0x22, 0x33), label0.getForeground());
        assertEquals(new Color(0xEE, 0xDD, 0xCC), label0.getBackground());
        assertEquals(16.0F, label0.getFont().getSize2D(), 0.01F);
        assertTrue(label0.getFont().isBold());
        assertTrue(label0.getFont().isItalic());
        assertEquals(PaletteRowAction.State.LOCKED, label0.getClientProperty(NativeRowActionTracker.MARKER));
        assertFalse(field0.isEnabled());
        assertFalse(drag0.isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            for (final Registration registration : active) {
                registration.close();
            }
            assertEquals(1, notifications.get());
            assertEquals(1, rebuilds.get());
        });

        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(2, notifications.get());
        assertEquals(2, rebuilds.get());
        assertEquals(nativeForeground, label0.getForeground());
        assertEquals(nativeBackground, label0.getBackground());
        assertEquals(nativeFont, label0.getFont());
        assertNull(label0.getIcon());
        assertNull(label0.getClientProperty(NativeRowActionTracker.MARKER));
        assertTrue(field0.isEnabled());
        assertTrue(drag0.isEnabled());

        subscription.close();
        SwingUtilities.invokeAndWait(provider::close);
        coordinator.close();
    }

    @Test
    void reentrantMutationDuringNotificationSchedulesFollowUpEdtBroadcast() throws Exception {
        final var coordinator = new PaletteAppearanceCoordinator();
        final var scope = scope("content", HOST_GENERATION);
        coordinator.reconcile(scope);
        final var provider = new ParameterControlAppearanceProvider(HOST_GENERATION, coordinator);
        final var label = new JLabel("ParamA");
        label.setForeground(Color.BLACK);
        SwingUtilities.invokeAndWait(
                () -> provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "ParamA", label));

        final var notifications = new AtomicInteger();
        final var triggeredReentrant = new AtomicBoolean();
        final var subscription = coordinator.onChange(() -> {
            notifications.incrementAndGet();
            if (triggeredReentrant.compareAndSet(false, true)) {
                coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        "ParamA",
                        PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                        new UiColor(0.0F, 1.0F, 0.0F, 1.0F));
            }
        });

        SwingUtilities.invokeAndWait(() -> coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.PARAMETER,
                "ParamA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(1.0F, 0.0F, 0.0F, 1.0F)));

        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(2, notifications.get());
        assertEquals(Color.GREEN, label.getForeground());

        subscription.close();
        SwingUtilities.invokeAndWait(provider::close);
        coordinator.close();
    }

    @Test
    void backgroundReplayConvergesWithoutQueuingLinearEdtTasksAndRestoresOnScopeSwitchAndClose() throws Exception {
        final var coordinator = new PaletteAppearanceCoordinator();
        final var scope = scope("content", HOST_GENERATION);
        coordinator.reconcile(scope);
        final var lockIcon = new ImageIcon(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
        coordinator.bindNativeIconResolver((ref, disabled) -> Optional.of(lockIcon));

        final var notifications = new AtomicInteger();
        final var rebuilds = new AtomicInteger();
        coordinator.bindParameterRowSource(() -> {
            rebuilds.incrementAndGet();
            return List.of();
        });
        final var provider = new ParameterControlAppearanceProvider(HOST_GENERATION, coordinator);
        final var subscription = coordinator.onChange(notifications::incrementAndGet);

        final var label = new JLabel("Param0");
        final var nativeForeground = Color.BLACK;
        final var nativeBackground = Color.WHITE;
        final var nativeFont = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        label.setForeground(nativeForeground);
        label.setBackground(nativeBackground);
        label.setFont(nativeFont);
        final var row = new JPanel(null);
        row.setSize(180, 24);
        final var drag = new JPanel();
        final var field = new JTextField("0");
        row.add(label);
        row.add(drag);
        row.add(field);
        final var controls = new ParameterEditorControls(row, drag, field);
        SwingUtilities.invokeAndWait(
                () -> provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "Param0", label, controls));

        final List<Registration> previous = new ArrayList<>();
        for (int i = 0; i < BATCH_SIZE; i++) {
            previous.add(coordinator.register(
                    "plugin",
                    1,
                    scope,
                    PaletteAppearanceCoordinator.Palette.PARAMETER,
                    "Param" + i,
                    PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                    new UiColor(0.8F, 0.2F, 0.2F, 1.0F)));
        }
        SwingUtilities.invokeAndWait(() -> {});
        notifications.set(0);
        rebuilds.set(0);

        final var edtEntered = new CountDownLatch(1);
        final var releaseEdt = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            edtEntered.countDown();
            try {
                assertTrue(releaseEdt.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtEntered.await(5, TimeUnit.SECONDS));

        final var finalColor = new UiColor(0x22 / 255.0F, 0x44 / 255.0F, 0x66 / 255.0F, 1.0F);
        final var finalBackground = new UiColor(0xFA / 255.0F, 0xEB / 255.0F, 0xD7 / 255.0F, 1.0F);
        final var lockAction = new PaletteRowAction(
                new UiIconRef(CubismIcon.LOCK), PaletteRowAction.State.LOCKED, "Locked", () -> {}, true);
        final List<Registration> replayed = new ArrayList<>();
        try {
            for (final Registration old : previous) {
                old.close();
            }
            for (int i = 0; i < BATCH_SIZE; i++) {
                final String id = "Param" + i;
                replayed.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                        finalColor));
                replayed.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.BACKGROUND_COLOR,
                        finalBackground));
                replayed.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.BOLD,
                        true));
                replayed.add(coordinator.register(
                        "plugin",
                        1,
                        scope,
                        PaletteAppearanceCoordinator.Palette.PARAMETER,
                        id,
                        PaletteAppearanceCoordinator.Property.LEADING_ACTION,
                        lockAction));
            }
        } finally {
            releaseEdt.countDown();
        }

        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(1, notifications.get());
        assertEquals(1, rebuilds.get());
        assertEquals(new Color(0x22, 0x44, 0x66), label.getForeground());
        assertEquals(new Color(0xFA, 0xEB, 0xD7), label.getBackground());
        assertTrue(label.getFont().isBold());
        assertEquals(PaletteRowAction.State.LOCKED, label.getClientProperty(NativeRowActionTracker.MARKER));
        assertFalse(field.isEnabled());
        assertFalse(drag.isEnabled());

        coordinator.reconcile(scope("other", HOST_GENERATION));
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(nativeForeground, label.getForeground());
        assertEquals(nativeBackground, label.getBackground());
        assertEquals(nativeFont, label.getFont());
        assertNull(label.getIcon());
        assertNull(label.getClientProperty(NativeRowActionTracker.MARKER));
        assertTrue(field.isEnabled());
        assertTrue(drag.isEnabled());

        coordinator.reconcile(scope);
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(new Color(0x22, 0x44, 0x66), label.getForeground());
        assertEquals(PaletteRowAction.State.LOCKED, label.getClientProperty(NativeRowActionTracker.MARKER));
        assertFalse(field.isEnabled());

        coordinator.close();
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(nativeForeground, label.getForeground());
        assertEquals(nativeBackground, label.getBackground());
        assertEquals(nativeFont, label.getFont());
        assertNull(label.getIcon());
        assertNull(label.getClientProperty(NativeRowActionTracker.MARKER));
        assertTrue(field.isEnabled());
        assertTrue(drag.isEnabled());

        subscription.close();
        SwingUtilities.invokeAndWait(provider::close);
    }

    @Test
    void offEdtProviderReapplyAndRestoreCoalesceDuplicateRequests() throws Exception {
        final var coordinator = new PaletteAppearanceCoordinator();
        final var scope = scope("content", HOST_GENERATION);
        coordinator.reconcile(scope);
        final var rebuilds = new AtomicInteger();
        coordinator.bindParameterRowSource(() -> {
            rebuilds.incrementAndGet();
            return List.of();
        });

        final var parameterProvider = new ParameterControlAppearanceProvider(HOST_GENERATION, coordinator);
        final var partProvider = new PartTreeControlAppearanceProvider(coordinator);
        final var deformerTreeProvider = new DeformerTreeControlAppearanceProvider(coordinator);
        final var deformerRowProvider = new DeformerControlRowAppearanceProvider(coordinator);

        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.PART,
                "PartA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(1.0F, 0.0F, 0.0F, 1.0F));
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0.0F, 1.0F, 0.0F, 1.0F));
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0.0F, 0.0F, 1.0F, 1.0F));
        SwingUtilities.invokeAndWait(() -> {});

        final var partLabel = new JLabel("PartA");
        final var deformerTreeLabel = new JLabel("WarpA");
        final var deformerRowLabel = new JLabel("WarpA");
        partLabel.setForeground(Color.BLACK);
        deformerTreeLabel.setForeground(Color.BLACK);
        deformerRowLabel.setForeground(Color.BLACK);

        SwingUtilities.invokeAndWait(() -> {
            partProvider.apply(
                    HOST_GENERATION,
                    "PartA",
                    false,
                    NativePartTreeAppearanceBridge.Selectors.SourceKind.PART,
                    partLabel);
            deformerTreeProvider.apply(HOST_GENERATION, "WarpA", deformerTreeLabel, false, false);
            deformerRowProvider.apply(HOST_GENERATION, "WarpA", deformerRowLabel);
        });
        assertEquals(Color.RED, partLabel.getForeground());
        assertEquals(Color.GREEN, deformerTreeLabel.getForeground());
        assertEquals(Color.BLUE, deformerRowLabel.getForeground());

        rebuilds.set(0);
        final var edtEntered = new CountDownLatch(1);
        final var releaseEdt = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            edtEntered.countDown();
            try {
                assertTrue(releaseEdt.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtEntered.await(5, TimeUnit.SECONDS));

        try {
            for (int i = 0; i < 50; i++) {
                parameterProvider.reapply();
                partProvider.restore();
                deformerTreeProvider.restore();
                deformerRowProvider.restore();
            }
        } finally {
            releaseEdt.countDown();
        }

        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(1, rebuilds.get());
        assertEquals(Color.BLACK, partLabel.getForeground());
        assertEquals(Color.BLACK, deformerTreeLabel.getForeground());
        assertEquals(Color.BLACK, deformerRowLabel.getForeground());

        SwingUtilities.invokeAndWait(() -> {
            parameterProvider.close();
            partProvider.close();
            deformerTreeProvider.close();
            deformerRowProvider.close();
        });
        coordinator.close();
    }

    private static PaletteAppearanceCoordinator.Scope scope(final String contentId, final long hostGeneration) {
        return new PaletteAppearanceCoordinator.Scope(contentId, 1, "model", 1, hostGeneration, 1);
    }
}
