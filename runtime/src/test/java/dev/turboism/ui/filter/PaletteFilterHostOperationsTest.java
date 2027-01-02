package dev.turboism.ui.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerificationRecords;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.test.concurrent.Await;
import dev.turboism.test.ui.SwingUiTest;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;
import dev.turboism.ui.appearance.control.ParameterControlAppearanceProvider;
import dev.turboism.ui.toolbar.PaletteToolbarContributionDescriptor;
import dev.turboism.ui.toolbar.PaletteToolbarHostOperations;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.junit.jupiter.api.Test;

/** Focused tests for the palette filter host operations: pure logic and Swing attachment. */
@SwingUiTest
class PaletteFilterHostOperationsTest {

    @Test
    void toolbarUsesNativeEnabledAndDisabledIconsAndReleasesDisconnectedOwner() {
        onEdt(() -> {
            final var host = new PaletteFilterHostOperations();
            final var reference =
                    new dev.turboism.sdk.ui.resource.UiIconRef(dev.turboism.sdk.ui.resource.CubismIcon.LOCK);
            final var normal = new javax.swing.ImageIcon(
                    new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB));
            final var disabled = new javax.swing.ImageIcon(
                    new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB));
            host.bindNativeIconResolver((requested, isDisabled) -> {
                assertEquals(reference, requested);
                return java.util.Optional.of(isDisabled ? disabled : normal);
            });
            final var descriptor = new PaletteToolbarContributionDescriptor(
                    "test.plugin", "lock", "toggle", "Lock", "", "PARAMETER", "end", 1, reference);
            final var presses = new java.util.concurrent.atomic.AtomicInteger();
            final var contribution =
                    new PaletteToolbarHostOperations.ButtonContribution(descriptor, presses::incrementAndGet);
            final JButton button = PaletteToolbarSupport.createToolbarButton(host, contribution);
            assertSame(normal, button.getIcon());
            assertSame(disabled, button.getDisabledIcon());
            button.doClick();
            assertEquals(1, presses.get());
            host.clearNativeIconResolver();
            final JButton unavailable = PaletteToolbarSupport.createToolbarButton(host, contribution);
            assertNull(unavailable.getIcon());
            assertEquals("Lock", unavailable.getText());
        });
    }

    // ------------------------------------------------------------- filter box

    @Test
    void filterBoxRendersPlaceholderFieldAndClearButton() {
        final AtomicReference<String> lastText = new AtomicReference<>();
        final FilterBox box = onEdt(() -> PaletteToolbarSupport.createFilterBox("输入关键词过滤", "", lastText::set));

        assertNotNull(box.panel);
        assertNotNull(box.field);
        assertNotNull(box.clearButton);
        assertEquals("turboismPaletteFilterPanel", box.panel.getName());
        assertEquals("turboismPaletteFilterField", box.field.getName());
        assertEquals("turboismPaletteFilterClearButton", box.clearButton.getName());
        assertEquals("×", box.clearButton.getText());
    }

    @Test
    void filterBoxPropagatesTextChangesAndClearResetsField() throws Exception {
        final AtomicReference<String> lastText = new AtomicReference<>();
        final FilterBox box = onEdt(() -> PaletteToolbarSupport.createFilterBox("placeholder", "", lastText::set));

        onEdt(() -> {
            assertFalse(box.clearButton.isVisible(), "clear button must stay hidden when input is empty");
            box.panel.setSize(180, PaletteToolbarSupport.FILTER_PANEL_HEIGHT);
            box.panel.doLayout();
            final Container overlay = box.clearButton.getParent();
            overlay.doLayout();
            assertFalse(
                    ((JComponent) overlay).isOptimizedDrawingEnabled(),
                    "overlapping overlay must disable optimized drawing");
            assertEquals(PaletteToolbarSupport.CLEAR_BUTTON_WIDTH, box.clearButton.getWidth());
            assertEquals(overlay.getHeight(), box.clearButton.getHeight());
            assertEquals(overlay.getWidth(), box.clearButton.getX() + box.clearButton.getWidth());
            final int hitX = box.clearButton.getX() + box.clearButton.getWidth() / 2;
            final int hitY = box.clearButton.getHeight() / 2;
            assertTrue(box.field.contains(hitX, hitY), "empty field must accept pointer hits across its full width");
        });

        onEdt(() -> box.field.setText("eye"));
        assertEquals("eye", lastText.get());
        assertTrue(onEdt(box.clearButton::isVisible), "clear button must appear when input has text");
        onEdt(() -> {
            final Container overlay = box.clearButton.getParent();
            final int hitX = box.clearButton.getX() + box.clearButton.getWidth() / 2;
            final int hitY = box.clearButton.getHeight() / 2;
            assertFalse(
                    box.field.contains(hitX, hitY),
                    "field must yield hit-testing and cursor dispatch over visible clear button");
            assertSame(box.clearButton, SwingUtilities.getDeepestComponentAt(overlay, hitX, hitY));
        });

        onEdt(() -> {
            final AtomicInteger visibilityEvents = new AtomicInteger();
            box.clearButton.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentHidden(final java.awt.event.ComponentEvent event) {
                    visibilityEvents.incrementAndGet();
                }

                @Override
                public void componentShown(final java.awt.event.ComponentEvent event) {
                    visibilityEvents.incrementAndGet();
                }
            });
            box.setTransientRenderText("");
            assertTrue(
                    box.clearButton.isVisible(),
                    "empty passive mirror must suppress clear button painting without toggling component visibility");
            assertEquals(
                    0, visibilityEvents.get(), "passive mirror override must not fire component visibility events");
            final var hiddenMirror = paintPanel(box.panel);
            box.setTransientRenderText(null);
            final var liveShown = paintPanel(box.panel);
            assertTrue(
                    countDifferingPixels(hiddenMirror, liveShown, box.clearButton.getBounds()) > 0,
                    "empty passive mirror must omit clear glyph while live view paints it");
            assertTrue(box.clearButton.isVisible(), "restoring live view must keep clear button visible");
            assertEquals(0, visibilityEvents.get(), "restoring live view must not toggle clear button visibility");
        });

        onEdt(() -> box.clearButton.doClick());
        assertEquals("", box.field.getText());
        assertEquals("", lastText.get());
        assertFalse(onEdt(box.clearButton::isVisible), "clear button must hide again once cleared");

        onEdt(() -> {
            final var liveEmpty = paintPanel(box.panel);
            box.setTransientRenderText("eye");
            assertFalse(
                    box.clearButton.isVisible(),
                    "non-empty passive mirror must paint clear glyph without mutating live button visibility");
            final var nonEmptyMirror = paintPanel(box.panel);
            box.setTransientRenderText(null);
            assertTrue(
                    countDifferingPixels(liveEmpty, nonEmptyMirror, box.clearButton.getBounds()) > 0,
                    "non-empty passive mirror must paint clear glyph even when live field is empty");
        });
    }

    private static java.awt.image.BufferedImage paintPanel(final JPanel panel) {
        final var image = new java.awt.image.BufferedImage(
                Math.max(1, panel.getWidth()),
                Math.max(1, panel.getHeight()),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        final var graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int countDifferingPixels(
            final java.awt.image.BufferedImage first,
            final java.awt.image.BufferedImage second,
            final java.awt.Rectangle bounds) {
        int differing = 0;
        final int maxX = Math.min(Math.min(first.getWidth(), second.getWidth()), bounds.x + bounds.width);
        final int maxY = Math.min(Math.min(first.getHeight(), second.getHeight()), bounds.y + bounds.height);
        for (int y = Math.max(0, bounds.y); y < maxY; y++) {
            for (int x = Math.max(0, bounds.x); x < maxX; x++) {
                if (first.getRGB(x, y) != second.getRGB(x, y)) {
                    differing++;
                }
            }
        }
        return differing;
    }

    @Test
    void paletteToolbarSupportResolvesThemeTokensAndUpdatesOnLiveLookAndFeelChange() {
        assertEquals(TurboismThemeTokens.textMuted(false), PaletteToolbarSupport.placeholderColor(false));
        assertEquals(TurboismThemeTokens.textMuted(true), PaletteToolbarSupport.placeholderColor(true));
        assertEquals(TurboismThemeTokens.textPrimary(false), PaletteToolbarSupport.clearButtonColor(false));
        assertEquals(TurboismThemeTokens.textPrimary(true), PaletteToolbarSupport.clearButtonColor(true));
        assertTrue(TurboismThemeTokens.isDark(PaletteToolbarSupport.clearButtonColor(false)));
        assertFalse(TurboismThemeTokens.isDark(PaletteToolbarSupport.clearButtonColor(true)));

        final LookAndFeel previous = UIManager.getLookAndFeel();
        final int baselineListeners = UIManager.getPropertyChangeListeners().length;
        try {
            onEdt(() -> setLookAndFeel(themedLookAndFeel("ToolbarLight", new Color(0xFFFFFF))));
            final FilterBox box = onEdt(() -> {
                final FilterBox created = PaletteToolbarSupport.createFilterBox("Filter", "", ignored -> {});
                created.clearButton.addNotify();
                return created;
            });
            assertEquals(TurboismThemeTokens.textPrimary(false), box.clearButton.getForeground());

            onEdt(() -> setLookAndFeel(themedLookAndFeel("ToolbarDark", new Color(0x202020))));
            onEdt(() -> {});
            assertEquals(TurboismThemeTokens.textPrimary(true), box.clearButton.getForeground());
            assertFalse(TurboismThemeTokens.isDark(box.clearButton.getForeground()));

            onEdt(() -> box.clearButton.removeNotify());
            assertEquals(baselineListeners, UIManager.getPropertyChangeListeners().length);
        } finally {
            onEdt(() -> {
                if (previous != null) {
                    setLookAndFeel(previous);
                }
            });
        }
    }

    @Test
    void paletteLogFilterResolvesThemeTokensAndUpdatesOnLiveLookAndFeelChange() {
        assertEquals(
                TurboismThemeTokens.successForeground(false),
                PaletteLogFilter.logLevelColor(LogLevel.INFO, true, false));
        assertEquals(
                TurboismThemeTokens.warningForeground(false),
                PaletteLogFilter.logLevelColor(LogLevel.WARN, true, false));
        assertEquals(
                TurboismThemeTokens.errorForeground(false),
                PaletteLogFilter.logLevelColor(LogLevel.ERROR, true, false));
        assertEquals(TurboismThemeTokens.textMuted(false), PaletteLogFilter.logLevelColor(LogLevel.INFO, false, false));

        assertEquals(
                TurboismThemeTokens.successForeground(true), PaletteLogFilter.logLevelColor(LogLevel.INFO, true, true));
        assertEquals(
                TurboismThemeTokens.warningForeground(true), PaletteLogFilter.logLevelColor(LogLevel.WARN, true, true));
        assertEquals(
                TurboismThemeTokens.errorForeground(true), PaletteLogFilter.logLevelColor(LogLevel.ERROR, true, true));
        assertEquals(TurboismThemeTokens.textMuted(true), PaletteLogFilter.logLevelColor(LogLevel.INFO, false, true));

        assertTrue(TurboismThemeTokens.isDark(PaletteLogFilter.logLevelColor(LogLevel.INFO, true, false)));
        assertFalse(TurboismThemeTokens.isDark(PaletteLogFilter.logLevelColor(LogLevel.INFO, true, true)));
        assertTrue(TurboismThemeTokens.isDark(PaletteLogFilter.logLevelColor(LogLevel.ERROR, true, false)));
        assertFalse(TurboismThemeTokens.isDark(PaletteLogFilter.logLevelColor(LogLevel.ERROR, true, true)));

        final LookAndFeel previous = UIManager.getLookAndFeel();
        final int baselineListeners = UIManager.getPropertyChangeListeners().length;
        try {
            onEdt(() -> setLookAndFeel(themedLookAndFeel("LogLight", new Color(0xFFFFFF))));
            final boolean[] active = {true};
            final JButton infoButton = onEdt(() -> {
                final JButton button =
                        PaletteLogFilter.createLogLevelButton("info", LogLevel.INFO, () -> active[0], () -> {});
                button.addNotify();
                return button;
            });
            assertEquals(TurboismThemeTokens.successForeground(false), infoButton.getForeground());

            onEdt(() -> setLookAndFeel(themedLookAndFeel("LogDark", new Color(0x202020))));
            onEdt(() -> {});
            assertEquals(TurboismThemeTokens.successForeground(true), infoButton.getForeground());

            active[0] = false;
            onEdt(() -> setLookAndFeel(themedLookAndFeel("LogDarkInactive", new Color(0x202020))));
            onEdt(() -> {});
            assertEquals(TurboismThemeTokens.textMuted(true), infoButton.getForeground());

            onEdt(infoButton::removeNotify);
            assertEquals(baselineListeners, UIManager.getPropertyChangeListeners().length);
        } finally {
            onEdt(() -> {
                if (previous != null) {
                    setLookAndFeel(previous);
                }
            });
        }
    }

    private static void setLookAndFeel(final LookAndFeel lookAndFeel) {
        try {
            UIManager.setLookAndFeel(lookAndFeel);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static LookAndFeel themedLookAndFeel(final String id, final Color panelBackground) {
        return new MetalLookAndFeel() {
            @Override
            public String getID() {
                return id;
            }

            @Override
            public String getName() {
                return id;
            }

            @Override
            protected void initComponentDefaults(final UIDefaults table) {
                super.initComponentDefaults(table);
                table.put("Panel.background", new ColorUIResource(panelBackground));
            }
        };
    }

    @Test
    void frameworkPlacementStacksFilterAboveNativeToolbarWithoutOverlapAndRestoresHostToolbar() {
        onEdt(() -> {
            final JPanel parent = new JPanel(new BorderLayout());
            final JPanel nativeToolbar = new JPanel();
            nativeToolbar.setPreferredSize(new Dimension(220, 26));
            nativeToolbar.add(new JButton("native"));
            parent.add(nativeToolbar, BorderLayout.NORTH);
            final JPanel filter = new JPanel();
            filter.setPreferredSize(new Dimension(140, 30));

            final ToolbarPlacement placement = PaletteToolbarSupport.attachToolbarContribution(nativeToolbar, filter);
            // Narrower than filter + nativeToolbar combined widths to verify stacked rows never overlap.
            parent.setSize(180, 100);
            parent.doLayout();
            nativeToolbar.getParent().doLayout();

            assertEquals(0, filter.getX());
            assertEquals(0, filter.getY());
            assertEquals(180, filter.getWidth());
            assertEquals(30, filter.getHeight());
            assertEquals(0, nativeToolbar.getX());
            assertEquals(30, nativeToolbar.getY());
            assertEquals(180, nativeToolbar.getWidth());
            assertEquals(26, nativeToolbar.getHeight());
            assertFalse(filter.getBounds().intersects(nativeToolbar.getBounds()));

            placement.detach();
            assertSame(parent, nativeToolbar.getParent());
            assertEquals(0, parent.getComponentZOrder(nativeToolbar));
            assertNull(filter.getParent());
        });
    }

    // --------------------------------------------------------- pure matching

    @Test
    void filterLogTextKeepsOnlyMatchingLinesAndPreservesOthersWhenKeywordEmpty() {
        final String raw = "INFO loaded\nWARN missing texture\nERROR failed";
        assertEquals("WARN missing texture", PaletteLogFilter.filterLogText(raw, "missing", true, true, true));
        assertEquals(raw, PaletteLogFilter.filterLogText(raw, "", true, true, true));
        assertEquals(raw, PaletteLogFilter.filterLogText(raw.replace("\n", "\r\n"), "", true, true, true));
        assertEquals("", PaletteLogFilter.filterLogText(null, "x", true, true, true));
        assertEquals("", PaletteLogFilter.filterLogText("", "x", true, true, true));
        assertEquals("", PaletteLogFilter.filterLogText(raw, "nonexistent", true, true, true));
    }

    @Test
    void filterLogTextHonoursLevelVisibility() {
        final String raw = "INFO loaded\nWARN missing texture\nERROR failed";
        assertEquals("WARN missing texture", PaletteLogFilter.filterLogText(raw, "", false, true, false));
        assertEquals("ERROR failed", PaletteLogFilter.filterLogText(raw, "", false, false, true));
        assertEquals("", PaletteLogFilter.filterLogText(raw, "", false, false, false));
    }

    // ---------------------------------------------------------- log attach

    @Test
    void reconciliationDoesNotWritePaletteAttachmentEvidenceFile() throws Exception {
        final Path home = Files.createTempDirectory("turboism-palette-filter-");
        final String originalHome = System.getProperty("turboism.home");
        System.setProperty("turboism.home", home.toString());
        try {
            final PaletteFilterHostOperations host = new PaletteFilterHostOperations(kind -> null);
            host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
            SwingUtilities.invokeAndWait(() -> {});
            assertFalse(Files.exists(home.resolve("logs/runtime/palette-filter-attach.tsv")));
        } finally {
            if (originalHome == null) {
                System.clearProperty("turboism.home");
            } else {
                System.setProperty("turboism.home", originalHome);
            }
        }
    }

    @Test
    void logPaletteAttachWrapsScrollPaneAndFiltersLines() throws Exception {
        final JTextPane source = new JTextPane();
        source.setEditable(false);
        source.setText("INFO alpha\nWARN beta");
        final JScrollPane scroll = new JScrollPane(source);
        final JPanel parent = new JPanel(new BorderLayout());
        parent.add(scroll, BorderLayout.CENTER);

        final JComponent paletteRoot = new JPanel(new BorderLayout());
        paletteRoot.add(parent, BorderLayout.CENTER);

        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.LOG ? paletteRoot : null);
        final dev.turboism.sdk.runtime.CubismLogService logService =
                dev.turboism.sdk.runtime.CubismLogService.unavailable();
        host.bindCubismLogService(logService);
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
        SwingUtilities.invokeAndWait(() -> {});

        // Pre-render design: the native pane keeps rendering; its Document is filtered.
        assertEquals("INFO alpha\nWARN beta", source.getText());

        final JTextField field = findFilterField(paletteRoot);
        assertNotNull(field, "filter field must be installed");
        onEdt(() -> field.setText("alpha"));
        assertEquals("INFO alpha", source.getText());
        assertEquals("alpha", logService.filter().keyword());

        onEdt(() -> field.setText(""));
        assertEquals("INFO alpha\nWARN beta", source.getText());

        onEdt(() -> field.setText("beta"));
        host.onPaletteFilterVisibilityChanged("probe", List.of());
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(dev.turboism.sdk.runtime.CubismLogService.LogFilter.all(), logService.filter());
        assertEquals("INFO alpha\nWARN beta", source.getText());
    }

    @Test
    void logPaletteKeepsSharedPopupDocumentSynchronizedUnfilteredFilteredAndOnClear() throws Exception {
        final JTextPane docked = new JTextPane();
        docked.setEditable(false);
        docked.setText("INFO startup");
        final JTextPane popup = new JTextPane();
        popup.setEditable(false);
        // Cubism's CEPaletteCtrl_Log binds the double-click popup pane to the docked pane's Document.
        popup.setDocument(docked.getDocument());

        final JScrollPane scroll = new JScrollPane(docked);
        final JPanel parent = new JPanel(new BorderLayout());
        parent.add(scroll, BorderLayout.CENTER);
        final JPanel paletteRoot = new JPanel(new BorderLayout());
        paletteRoot.add(parent, BorderLayout.CENTER);

        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.LOG ? paletteRoot : null);
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
        SwingUtilities.invokeAndWait(() -> {});

        // Unfiltered default keeps the shared document installed so late logs reach the double-click popup.
        assertSame(popup.getDocument(), docked.getDocument());
        onEdt(() -> appendStyled(docked, "\n[INFO] [runtime] Turboism started"));
        assertEquals("INFO startup\n[INFO] [runtime] Turboism started", docked.getText());
        assertEquals("INFO startup\n[INFO] [runtime] Turboism started", popup.getText());

        // Filtering isolates docked view while mirroring new appends to the shared popup document.
        final JTextField field = findFilterField(paletteRoot);
        assertNotNull(field);
        onEdt(() -> field.setText("ERROR"));
        assertEquals("", docked.getText());
        onEdt(() -> appendStyled(docked, "[INFO] background noise"));
        onEdt(() -> appendStyled(docked, "[ERROR] boom"));
        assertEquals("[ERROR] boom", docked.getText());
        assertEquals(
                "INFO startup\n[INFO] [runtime] Turboism started\n[INFO] background noise\n[ERROR] boom",
                popup.getText());

        // Clearing the filter restores the shared document with all logs appended while filtered intact.
        onEdt(() -> field.setText(""));
        assertSame(popup.getDocument(), docked.getDocument());
        assertEquals(
                "INFO startup\n[INFO] [runtime] Turboism started\n[INFO] background noise\n[ERROR] boom",
                docked.getText());

        // Clearing via Cubism's native clear button (setText("")) while filtered clears the popup document too.
        onEdt(() -> field.setText("ERROR"));
        onEdt(() -> docked.setText(""));
        assertEquals("", docked.getText());
        assertEquals("", popup.getText());
    }

    private static void appendStyled(final JTextPane pane, final String text) {
        try {
            final var doc = pane.getStyledDocument();
            doc.insertString(doc.getLength(), text, null);
        } catch (javax.swing.text.BadLocationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static String textOf(final JTextPane pane) {
        return onEdt(() -> pane.getText());
    }

    private static int caretOf(final JTextPane pane) {
        return onEdt(() -> pane.getCaretPosition());
    }

    @Test
    void logFilterIncrementalMirroredAndDirectSourceAppendsInheritMultilineLevelsWithoutRebuild() throws Exception {
        final var charsReadFromSource = new java.util.concurrent.atomic.AtomicLong();
        final var sourceDoc = new javax.swing.text.DefaultStyledDocument() {
            @Override
            public String getText(final int offset, final int length) throws javax.swing.text.BadLocationException {
                charsReadFromSource.addAndGet(length);
                return super.getText(offset, length);
            }
        };
        final JTextPane pane = onEdt(() -> {
            final JTextPane created = new JTextPane(sourceDoc);
            created.setEditable(false);
            return created;
        });
        final PaletteFilterState state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.LOG);
        state.sourceTextPane = pane;
        state.sourceDoc = sourceDoc;
        state.showInfo = false;
        state.showWarn = false;
        state.showError = true;

        onEdt(() -> PaletteLogFilter.installFilteredDocument(state));
        assertNotNull(state.filteredDoc);
        assertSame(state.filteredDoc, pane.getDocument());

        final var filteredRemoveEvents = new java.util.concurrent.atomic.AtomicInteger();
        final var filteredInsertEvents = new java.util.concurrent.atomic.AtomicInteger();
        onEdt(() -> state.filteredDoc.addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                filteredInsertEvents.incrementAndGet();
            }

            @Override
            public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                filteredRemoveEvents.incrementAndGet();
            }

            @Override
            public void changedUpdate(final javax.swing.event.DocumentEvent event) {}
        }));

        // Reset read counter after initial install.
        charsReadFromSource.set(0);

        // Path 1: high-frequency appends via MirroredFilteredDocument.insertString with multiline ERROR stack traces.
        onEdt(() -> {
            for (int i = 0; i < 100; i++) {
                appendStyled(pane, "[INFO] noise line " + i);
                appendStyled(pane, "[ERROR] failure " + i + "\n\tat dev.turboism.Sample.run(Sample.java:" + i + ")");
                appendStyled(pane, "\tat dev.turboism.Caller.call(Caller.java:" + i + ")");
            }
        });
        assertEquals(0, filteredRemoveEvents.get(), "mirrored appends must never clear/rebuild filteredDoc");
        assertEquals(0, charsReadFromSource.get(), "mirrored appends must not read back sourceDoc");

        // Path 2: high-frequency direct appends to sourceDoc (coalesced through sourceDocumentListener).
        for (int i = 100; i < 200; i++) {
            final int idx = i;
            onEdt(() -> {
                try {
                    sourceDoc.insertString(
                            sourceDoc.getLength(),
                            "\n[WARN] ignored warn " + idx
                                    + "\n[ERROR] direct " + idx
                                    + "\n\tat dev.turboism.Direct.exec(Direct.java:" + idx + ")",
                            null);
                } catch (javax.swing.text.BadLocationException failure) {
                    throw new AssertionError(failure);
                }
            });
            flushEdt();
        }
        assertEquals(0, filteredRemoveEvents.get(), "tail sourceDoc appends must use incremental appendInternal");
        assertTrue(filteredInsertEvents.get() >= 200, "incremental appends must emit insert events");

        final int totalSourceLen = sourceDoc.getLength();
        assertTrue(
                charsReadFromSource.get() <= totalSourceLen,
                "incremental reads must stay O(delta), read=" + charsReadFromSource.get() + " total=" + totalSourceLen);

        // No-op refresh must short-circuit in O(1) without reading sourceDoc.
        final long readsBeforeNoOp = charsReadFromSource.get();
        onEdt(() -> {
            PaletteLogFilter.refreshFilteredLogText(state);
            PaletteLogFilter.refreshFilteredLogText(state);
        });
        assertEquals(readsBeforeNoOp, charsReadFromSource.get(), "no-op refresh must read 0 chars");

        final String rawAll = onEdt(() -> {
            try {
                return sourceDoc.getText(0, sourceDoc.getLength());
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        assertEquals(
                PaletteLogFilter.filterLogText(rawAll, "", false, false, true),
                textOf(pane),
                "incremental filtered output must match full filterLogText output including inherited stack frames");
    }

    @Test
    void logFilterFallsBackToFullRebuildOnSameLineContinuationAndSplitCrlf() throws Exception {
        final var sourceDoc = new javax.swing.text.DefaultStyledDocument();
        final JTextPane pane = onEdt(() -> {
            final JTextPane created = new JTextPane(sourceDoc);
            created.setEditable(false);
            return created;
        });
        final PaletteFilterState state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.LOG);
        state.sourceTextPane = pane;
        state.sourceDoc = sourceDoc;
        state.filterText = "needle";

        onEdt(() -> {
            try {
                sourceDoc.insertString(0, "INFO first_half", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
            PaletteLogFilter.installFilteredDocument(state);
        });
        assertEquals("", textOf(pane));

        // Same-line continuation without line break makes the existing line match "needle".
        onEdt(() -> {
            try {
                sourceDoc.insertString(sourceDoc.getLength(), "_needle_second_half", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        assertEquals("INFO first_half_needle_second_half", textOf(pane));

        // Switch to level-only filter to test trailing newline followed by hidden line and split CRLF.
        onEdt(() -> {
            state.filterText = "";
            state.showInfo = false;
            state.showWarn = true;
            state.showError = true;
            try {
                sourceDoc.remove(0, sourceDoc.getLength());
                sourceDoc.insertString(0, "WARN keep\n", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
            PaletteLogFilter.refreshFilteredLogText(state);
        });
        assertEquals(PaletteLogFilter.filterLogText("WARN keep\n", "", false, true, true), textOf(pane));

        // Appending a hidden INFO line after a trailing newline must match full filterLogText.
        onEdt(() -> {
            try {
                sourceDoc.insertString(sourceDoc.getLength(), "INFO hidden\n", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        final String afterHidden = "WARN keep\nINFO hidden\n";
        assertEquals(PaletteLogFilter.filterLogText(afterHidden, "", false, true, true), textOf(pane));

        // Split CRLF across two appends ("\r" then "\nWARN next").
        onEdt(() -> {
            try {
                sourceDoc.insertString(sourceDoc.getLength(), "WARN a\r", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        onEdt(() -> {
            try {
                sourceDoc.insertString(sourceDoc.getLength(), "\nWARN b", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        final String rawSplitCrlf = onEdt(() -> {
            try {
                return sourceDoc.getText(0, sourceDoc.getLength());
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        assertEquals(PaletteLogFilter.filterLogText(rawSplitCrlf, "", false, true, true), textOf(pane));
    }

    @Test
    void logFilterHandlesSourceDocPartialRemoveMidInsertFullClearAndAttributeOnlyUpdates() throws Exception {
        final var charsReadFromSource = new java.util.concurrent.atomic.AtomicLong();
        final var sourceDoc = new javax.swing.text.DefaultStyledDocument() {
            @Override
            public String getText(final int offset, final int length) throws javax.swing.text.BadLocationException {
                charsReadFromSource.addAndGet(length);
                return super.getText(offset, length);
            }
        };
        final JTextPane pane = onEdt(() -> {
            final JTextPane created = new JTextPane(sourceDoc);
            created.setEditable(false);
            return created;
        });
        final PaletteFilterState state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.LOG);
        state.sourceTextPane = pane;
        state.sourceDoc = sourceDoc;
        state.showInfo = false;
        state.showWarn = true;
        state.showError = true;

        onEdt(() -> {
            try {
                sourceDoc.insertString(0, "INFO one\nWARN two\nERROR three", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
            PaletteLogFilter.installFilteredDocument(state);
        });
        assertEquals("WARN two\nERROR three", textOf(pane));

        // Attribute-only changedUpdate must not schedule a rebuild or read sourceDoc.
        charsReadFromSource.set(0);
        onEdt(() -> {
            final var attrs = new javax.swing.text.SimpleAttributeSet();
            javax.swing.text.StyleConstants.setBold(attrs, true);
            sourceDoc.setCharacterAttributes(0, 4, attrs, false);
        });
        flushEdt();
        assertEquals(0, charsReadFromSource.get(), "changedUpdate must not trigger document reads or rebuild");

        // Mid-offset insert (< syncedSourceLength) must mark fullRebuildRequired and update view.
        onEdt(() -> {
            try {
                sourceDoc.insertString(0, "WARN inserted\n", null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        assertEquals("WARN inserted\nWARN two\nERROR three", textOf(pane));

        // Partial remove on sourceDoc must rebuild filtered view accurately.
        onEdt(() -> {
            try {
                sourceDoc.remove(0, "WARN inserted\n".length());
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        assertEquals("WARN two\nERROR three", textOf(pane));

        // Partial remove on MirroredFilteredDocument marks fullRebuildRequired.
        onEdt(() -> {
            try {
                pane.getDocument().remove(0, 4);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        assertTrue(state.fullRebuildRequired, "partial remove on filteredDoc must request full rebuild");
        onEdt(() -> PaletteLogFilter.refreshFilteredLogText(state));
        assertEquals("WARN two\nERROR three", textOf(pane));
        assertFalse(state.fullRebuildRequired);

        // Full clear on sourceDoc clears filteredDoc in O(1) and resets sync metadata.
        charsReadFromSource.set(0);
        onEdt(() -> {
            try {
                sourceDoc.remove(0, sourceDoc.getLength());
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        flushEdt();
        assertEquals("", textOf(pane));
        assertEquals(0, state.syncedSourceLength);
        assertEquals(LogLevel.INFO, state.lastSourceLevel);
        assertEquals(0, charsReadFromSource.get(), "full clear fast path must not read sourceDoc");
    }

    @Test
    void logFilterFollowsTailCaretOnlyWhenAtTailAndKeepsPopupSyncedAcrossCriteriaSwitches() throws Exception {
        final JTextPane docked = new JTextPane();
        docked.setEditable(false);
        final StringBuilder initial = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                initial.append('\n');
            }
            initial.append("WARN entry number ").append(i).append(" padding text");
        }
        docked.setText(initial.toString());
        final JTextPane popup = new JTextPane();
        popup.setEditable(false);
        popup.setDocument(docked.getDocument());

        final JScrollPane scroll = new JScrollPane(docked);
        final JPanel parent = new JPanel(new BorderLayout());
        parent.add(scroll, BorderLayout.CENTER);
        final JPanel paletteRoot = new JPanel(new BorderLayout());
        paletteRoot.add(parent, BorderLayout.CENTER);

        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.LOG ? paletteRoot : null);
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
        flushEdt();

        final JTextField field = findFilterField(paletteRoot);
        assertNotNull(field);
        onEdt(() -> field.setText("WARN"));

        // Caret at tail follows incremental direct appends to sourceDoc (via popup's shared Document).
        onEdt(() -> docked.setCaretPosition(docked.getDocument().getLength()));
        onEdt(() -> appendStyled(popup, "\nWARN tail_follow_1"));
        flushEdt();
        assertEquals(docked.getDocument().getLength(), caretOf(docked));
        assertTrue(textOf(docked).endsWith("WARN tail_follow_1"));

        // Moving caret back to top disables follow-tail so new appends do not jump the viewport caret.
        onEdt(() -> docked.setCaretPosition(0));
        onEdt(() -> appendStyled(popup, "\nWARN tail_follow_2"));
        flushEdt();
        assertEquals(0, caretOf(docked));
        assertTrue(textOf(docked).endsWith("WARN tail_follow_2"));

        // Switching filter criteria rebuilds and clearing restores shared document with all lines intact.
        onEdt(() -> field.setText("tail_follow_2"));
        assertEquals("WARN tail_follow_2", textOf(docked));
        onEdt(() -> field.setText(""));
        assertSame(popup.getDocument(), docked.getDocument());
        assertTrue(textOf(docked).contains("WARN tail_follow_1"));
        assertTrue(textOf(docked).contains("WARN tail_follow_2"));
    }

    @Test
    void logSurfaceKeepsFilterAndToolbarLifecycleIndependent() throws Exception {
        final JTextPane source = new JTextPane();
        source.setEditable(false);
        source.setText("INFO alpha\nWARN beta");
        final JScrollPane scroll = new JScrollPane(source);
        final JPanel parent = new JPanel(new BorderLayout());
        parent.add(scroll, BorderLayout.CENTER);
        final JPanel paletteRoot = new JPanel(new BorderLayout());
        paletteRoot.add(parent, BorderLayout.CENTER);
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.LOG ? paletteRoot : null);
        final PaletteToolbarContributionDescriptor descriptor = new PaletteToolbarContributionDescriptor(
                "plugin-a", "inspect", "action.inspect", "Inspect", "icons/inspect.png", "LOG", "start", 0);
        host.onPaletteFilterVisibilityChanged("plugin-filter", List.of(contribution("log", "LOG")));
        SwingUtilities.invokeAndWait(() -> {});
        host.setContributions(List.of(new PaletteToolbarHostOperations.ButtonContribution(descriptor, () -> {})));
        SwingUtilities.invokeAndWait(() -> {});

        final JTextField field = findFilterField(paletteRoot);
        assertNotNull(field, host.attachStatus().toString());
        assertEquals(1, countNamed(paletteRoot, "turboismPaletteToolbarButton"));
        onEdt(() -> field.setText("alpha"));

        host.clearContributions();
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(0, countNamed(paletteRoot, "turboismPaletteToolbarButton"));
        assertEquals("alpha", findFilterField(paletteRoot).getText());

        host.setContributions(List.of(new PaletteToolbarHostOperations.ButtonContribution(descriptor, () -> {})));
        host.onPaletteFilterVisibilityChanged("plugin-filter", List.of());
        SwingUtilities.invokeAndWait(() -> {});
        host.reconcileNow();
        SwingUtilities.invokeAndWait(() -> {});
        assertNull(findFilterField(paletteRoot));
        assertEquals(1, countNamed(paletteRoot, "turboismPaletteToolbarButton"));

        host.onPaletteFilterVisibilityChanged("plugin-filter", List.of(contribution("log", "LOG")));
        SwingUtilities.invokeAndWait(() -> {});
        assertNotNull(findFilterField(paletteRoot));
        assertEquals(1, countNamed(paletteRoot, "turboismPaletteToolbarButton"));
    }

    @Test
    void connectDiscoversAPaletteRootFromHostStructureEvents() throws Exception {
        final AtomicReference<JComponent> current = new AtomicReference<>();
        final AtomicReference<JComponent> hostWindow = new AtomicReference<>();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(kind -> current.get());
        try {
            onEdt(() -> {
                final JPanel window = new JPanel(new BorderLayout());
                window.add(new JPanel(), BorderLayout.CENTER);
                hostWindow.set(window);
            });
            host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
            host.connect(getClass().getClassLoader());
            flushEdt();
            assertEquals(
                    "root-not-found",
                    host.attachStatus().get(PaletteFilterHostOperations.PaletteKind.LOG),
                    "no palette exists yet");

            // The palette appears later: only a host container event can announce it.
            final JPanel paletteRoot = logPaletteRoot();
            onEdt(() -> {
                current.set(paletteRoot);
                hostWindow.get().add(paletteRoot, BorderLayout.EAST);
            });
            flushEdt();
            assertNotNull(findFilterField(paletteRoot), host.attachStatus().toString());
        } finally {
            host.close();
        }
    }

    @Test
    void closedHostIgnoresLaterStructureEvents() throws Exception {
        final JPanel paletteRoot = logPaletteRoot();
        final AtomicReference<JComponent> hostWindow = new AtomicReference<>();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(kind -> paletteRoot);
        try {
            onEdt(() -> {
                final JPanel window = new JPanel(new BorderLayout());
                window.add(paletteRoot, BorderLayout.WEST);
                hostWindow.set(window);
            });
            host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
            host.connect(getClass().getClassLoader());
            flushEdt();
            assertNotNull(findFilterField(paletteRoot), host.attachStatus().toString());

            host.close();
            flushEdt();
            onEdt(() -> hostWindow.get().add(new JPanel(), BorderLayout.SOUTH));
            flushEdt();
            assertNull(findFilterField(paletteRoot), "a closed host must not react to host structure events");
        } finally {
            host.close();
        }
    }

    @Test
    void transientContainerEventsAndNonCubismWindowsQueueZeroReconciles() throws Exception {
        final javax.swing.JFrame cubismFrame = onEdt(() -> visibleCubismFrame("CubismMain"));
        final javax.swing.JFrame otherFrame = onEdt(() -> {
            final javax.swing.JFrame frame = new javax.swing.JFrame("Other");
            frame.setSize(200, 150);
            frame.setVisible(true);
            return frame;
        });
        final javax.swing.JWindow popupWindow = onEdt(() -> {
            final javax.swing.JWindow window = new javax.swing.JWindow();
            window.setSize(80, 40);
            window.setVisible(true);
            return window;
        });
        final javax.swing.CellRendererPane rendererPane = new javax.swing.CellRendererPane();
        final javax.swing.JComboBox<Object> comboBox = new javax.swing.JComboBox<>(new Object[] {"A", "B"});
        final JTable table = new JTable();
        onEdt(() -> {
            final JPanel content = (JPanel) cubismFrame.getContentPane();
            content.add(rendererPane);
            content.add(comboBox);
            content.add(table);
            cubismFrame.validate();
        });
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations();
        try {
            host.onPaletteFilterVisibilityChanged(
                    "probe",
                    List.of(
                            contribution("param", "PARAMETER"),
                            contribution("def", "DEFORMER"),
                            contribution("scene", "SCENE"),
                            contribution("log", "LOG")));
            host.connect(getClass().getClassLoader());
            flushEdt();

            final long baselineReconciles = host.reconcileCount();
            final long baselineScans = host.windowFallbackScanCount();

            onEdt(() -> {
                final javax.swing.JLayeredPane layeredPane = cubismFrame.getLayeredPane();
                final javax.swing.JToolTip toolTip = new javax.swing.JToolTip();
                final javax.swing.JPopupMenu popupMenu = new javax.swing.JPopupMenu();
                final javax.swing.plaf.basic.BasicComboPopup comboPopup =
                        new javax.swing.plaf.basic.BasicComboPopup(comboBox);

                final var tooltipEvent = new java.awt.event.ContainerEvent(
                        layeredPane, java.awt.event.ContainerEvent.COMPONENT_ADDED, toolTip);
                final var popupEvent = new java.awt.event.ContainerEvent(
                        layeredPane, java.awt.event.ContainerEvent.COMPONENT_ADDED, popupMenu);
                final var popupItemEvent = new java.awt.event.ContainerEvent(
                        popupMenu, java.awt.event.ContainerEvent.COMPONENT_ADDED, new javax.swing.JMenuItem("Copy"));
                final var rendererEvent = new java.awt.event.ContainerEvent(
                        rendererPane, java.awt.event.ContainerEvent.COMPONENT_ADDED, new JPanel());
                final var comboPopupEvent = new java.awt.event.ContainerEvent(
                        layeredPane, java.awt.event.ContainerEvent.COMPONENT_ADDED, comboPopup);
                final var comboChildEvent = new java.awt.event.ContainerEvent(
                        comboBox, java.awt.event.ContainerEvent.COMPONENT_ADDED, new JTextField());
                final var tableEditorEvent = new java.awt.event.ContainerEvent(
                        table, java.awt.event.ContainerEvent.COMPONENT_ADDED, new JTextField());
                final var nonCubismEvent = new java.awt.event.ContainerEvent(
                        otherFrame.getContentPane(), java.awt.event.ContainerEvent.COMPONENT_ADDED, new JPanel());
                final var detachedEvent = new java.awt.event.ContainerEvent(
                        new JPanel(), java.awt.event.ContainerEvent.COMPONENT_ADDED, new JPanel());
                final var nonCubismWindowOpened =
                        new java.awt.event.WindowEvent(popupWindow, java.awt.event.WindowEvent.WINDOW_OPENED);

                assertFalse(host.isStructuralDemand(tooltipEvent), "JToolTip must be ignored");
                assertFalse(host.isStructuralDemand(popupEvent), "JPopupMenu must be ignored");
                assertFalse(host.isStructuralDemand(popupItemEvent), "JPopupMenu child must be ignored");
                assertFalse(host.isStructuralDemand(rendererEvent), "CellRendererPane must be ignored");
                assertFalse(host.isStructuralDemand(comboPopupEvent), "ComboPopup must be ignored");
                assertFalse(host.isStructuralDemand(comboChildEvent), "JComboBox child must be ignored");
                assertFalse(host.isStructuralDemand(tableEditorEvent), "JTable cell editor must be ignored");
                assertFalse(host.isStructuralDemand(nonCubismEvent), "non-Cubism window must be ignored");
                assertFalse(host.isStructuralDemand(detachedEvent), "detached container must be ignored");
                assertFalse(host.isStructuralDemand(nonCubismWindowOpened), "non-Cubism WINDOW_OPENED must be ignored");

                host.onStructureEvent(tooltipEvent);
                host.onStructureEvent(popupEvent);
                host.onStructureEvent(popupItemEvent);
                host.onStructureEvent(rendererEvent);
                host.onStructureEvent(comboPopupEvent);
                host.onStructureEvent(comboChildEvent);
                host.onStructureEvent(tableEditorEvent);
                host.onStructureEvent(nonCubismEvent);
                host.onStructureEvent(detachedEvent);
                host.onStructureEvent(nonCubismWindowOpened);
            });
            flushEdt();

            assertEquals(baselineReconciles, host.reconcileCount(), "transient events must queue zero reconciles");
            assertEquals(
                    baselineScans,
                    host.windowFallbackScanCount(),
                    "transient events must trigger zero Window.getWindows() fallback scans");
        } finally {
            host.close();
            onEdt(() -> {
                popupWindow.dispose();
                otherFrame.dispose();
                cubismFrame.dispose();
            });
        }
    }

    @Test
    void threeBoundPalettesWithOneClosedSkipFallbackScansAndRedundantAttaches() throws Exception {
        final javax.swing.JFrame cubismFrame = onEdt(() -> visibleCubismFrame("CubismWorkspace"));
        final java.util.Map<PaletteFilterHostOperations.PaletteKind, JComponent> roots =
                new java.util.EnumMap<>(PaletteFilterHostOperations.PaletteKind.class);

        final JPanel dockHost = new JPanel(new BorderLayout());
        final JPanel parameterHost = new JPanel(new BorderLayout());
        final JPanel parameterContent = new JPanel();
        final JPanel parameterToolbar = new JPanel();
        for (String command : List.of(
                "CMD_PARAMETER_PALETTE_ADD_NEW_PARAMETER",
                "CMD_PARAMETER_PALETTE_NEW_FOLDER",
                "CMD_PARAMETER_PALETTE_DELETE_OBJECT")) {
            final JButton button = new JButton();
            button.setActionCommand(command);
            parameterToolbar.add(button);
        }
        parameterHost.add(parameterToolbar, BorderLayout.NORTH);
        parameterHost.add(parameterContent, BorderLayout.CENTER);

        final JPanel deformerHost = new JPanel(new BorderLayout());
        final JPanel deformerToolbar = new JPanel();
        deformerToolbar.add(new JButton("native"));
        final JTable deformerTable = new JTable();
        deformerHost.add(deformerToolbar, BorderLayout.NORTH);
        deformerHost.add(new JScrollPane(deformerTable), BorderLayout.CENTER);

        final JPanel sceneHost = new JPanel(new BorderLayout());
        final JPanel sceneToolbar = new JPanel();
        sceneToolbar.add(new JButton("native"));
        final JTable sceneTable = new JTable();
        sceneHost.add(sceneToolbar, BorderLayout.NORTH);
        sceneHost.add(new JScrollPane(sceneTable), BorderLayout.CENTER);

        onEdt(() -> {
            dockHost.add(parameterHost, BorderLayout.WEST);
            dockHost.add(deformerHost, BorderLayout.CENTER);
            dockHost.add(sceneHost, BorderLayout.EAST);
            cubismFrame.getContentPane().add(dockHost, BorderLayout.CENTER);
            cubismFrame.validate();
        });

        roots.put(PaletteFilterHostOperations.PaletteKind.PARAMETER, parameterContent);
        roots.put(PaletteFilterHostOperations.PaletteKind.DEFORMER, deformerHost);
        roots.put(PaletteFilterHostOperations.PaletteKind.SCENE, sceneHost);
        // LOG intentionally closed initially (absent from roots).

        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(roots::get);
        try {
            final List<PaletteToolbarHostOperations.ButtonContribution> buttons = java.util.Arrays.stream(
                            PaletteFilterHostOperations.PaletteKind.values())
                    .map(kind -> new PaletteToolbarHostOperations.ButtonContribution(
                            new PaletteToolbarContributionDescriptor(
                                    "plugin-a",
                                    kind.name().toLowerCase(),
                                    "action." + kind.name().toLowerCase(),
                                    kind.name(),
                                    "icons/test.png",
                                    kind.name(),
                                    "start",
                                    kind.ordinal()),
                            () -> {}))
                    .toList();
            host.setContributions(buttons);
            host.connect(getClass().getClassLoader());
            flushEdt();

            assertEquals(1, countNamed(parameterHost, "turboismPaletteToolbarButton"));
            assertEquals(1, countNamed(deformerHost, "turboismPaletteToolbarButton"));
            assertEquals(1, countNamed(sceneHost, "turboismPaletteToolbarButton"));

            final long baselineReconciles = host.reconcileCount();
            final long baselineScans = host.windowFallbackScanCount();
            final long paramAttaches = host.attachCount(PaletteFilterHostOperations.PaletteKind.PARAMETER);
            final long deformerAttaches = host.attachCount(PaletteFilterHostOperations.PaletteKind.DEFORMER);
            final long sceneAttaches = host.attachCount(PaletteFilterHostOperations.PaletteKind.SCENE);
            final long logAttaches = host.attachCount(PaletteFilterHostOperations.PaletteKind.LOG);

            // Unrelated mutations inside already-bound palettes and transient UI must queue zero reconciles.
            onEdt(() -> {
                parameterContent.add(new JPanel());
                sceneTable.add(new JTextField());
                final JPanel temp = new JPanel();
                host.onStructureEvent(new java.awt.event.ContainerEvent(
                        dockHost, java.awt.event.ContainerEvent.COMPONENT_REMOVED, temp));
            });
            flushEdt();

            assertEquals(baselineReconciles, host.reconcileCount(), "unrelated mutations must queue zero reconciles");
            assertEquals(baselineScans, host.windowFallbackScanCount(), "closed palette must not scan windows");
            assertEquals(paramAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.PARAMETER));
            assertEquals(deformerAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.DEFORMER));
            assertEquals(sceneAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.SCENE));
            assertEquals(logAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.LOG));

            // Explicit reconcileNow must skip already-bound current palettes with unchanged contributions.
            host.reconcileNow();
            flushEdt();
            assertEquals(paramAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.PARAMETER));
            assertEquals(deformerAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.DEFORMER));
            assertEquals(sceneAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.SCENE));

            // Reopening the previously closed LOG palette on the dock host attaches ONLY LOG immediately.
            final JPanel logRoot = logPaletteRoot();
            onEdt(() -> {
                roots.put(PaletteFilterHostOperations.PaletteKind.LOG, logRoot);
                dockHost.add(logRoot, BorderLayout.SOUTH);
                cubismFrame.validate();
            });
            flushEdt();

            assertEquals(1, countNamed(logRoot, "turboismPaletteToolbarButton"));
            assertEquals(logAttaches + 1, host.attachCount(PaletteFilterHostOperations.PaletteKind.LOG));
            assertEquals(paramAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.PARAMETER));
            assertEquals(deformerAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.DEFORMER));
            assertEquals(sceneAttaches, host.attachCount(PaletteFilterHostOperations.PaletteKind.SCENE));
        } finally {
            host.close();
            onEdt(cubismFrame::dispose);
        }
    }

    @Test
    void openingNewCubismWindowAndUpdatingContributionsAttachTargetPaletteOnly() throws Exception {
        final javax.swing.JFrame firstFrame = onEdt(() -> visibleCubismFrame("CubismMain"));
        final javax.swing.JFrame secondFrame = onEdt(() -> {
            final javax.swing.JFrame frame = new javax.swing.JFrame("CubismUndocked");
            frame.getRootPane().putClientProperty("turboism.verticalToolbar.flyoutWindow", Boolean.TRUE);
            frame.setSize(320, 200);
            return frame;
        });
        final JPanel logRoot = logPaletteRoot();
        final AtomicReference<JComponent> logHolder = new AtomicReference<>();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.LOG ? logHolder.get() : null);
        try {
            host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("log", "LOG")));
            host.connect(getClass().getClassLoader());
            flushEdt();
            assertEquals("root-not-found", host.attachStatus().get(PaletteFilterHostOperations.PaletteKind.LOG));

            // Opening a new Cubism window discovers and attaches the LOG palette on the next EDT pass.
            onEdt(() -> {
                secondFrame.getContentPane().add(logRoot, BorderLayout.CENTER);
                logHolder.set(logRoot);
                secondFrame.setVisible(true);
            });
            flushEdt();

            final JTextField field = findFilterField(logRoot);
            assertNotNull(field, host.attachStatus().toString());
            onEdt(() -> field.setText("alpha"));

            // Re-docking LOG from secondFrame to firstFrame preserves filter text and re-attaches.
            onEdt(() -> {
                secondFrame.getContentPane().remove(logRoot);
                firstFrame.getContentPane().add(logRoot, BorderLayout.CENTER);
                firstFrame.validate();
            });
            flushEdt();

            final JTextField redockedField = findFilterField(logRoot);
            assertNotNull(redockedField, "LOG filter field must remain attached after re-dock");
            assertEquals("alpha", redockedField.getText(), "filter text must survive re-dock");
        } finally {
            host.close();
            onEdt(() -> {
                secondFrame.dispose();
                firstFrame.dispose();
            });
        }
    }

    private static javax.swing.JFrame visibleCubismFrame(final String title) {
        final javax.swing.JFrame frame = new javax.swing.JFrame(title);
        frame.getRootPane().putClientProperty("turboism.verticalToolbar.flyoutWindow", Boolean.TRUE);
        frame.setLayout(new BorderLayout());
        frame.setSize(640, 480);
        frame.setVisible(true);
        return frame;
    }

    private static JPanel logPaletteRoot() {
        final JTextPane source = new JTextPane();
        source.setEditable(false);
        source.setText("INFO alpha\nWARN beta");
        final JPanel parent = new JPanel(new BorderLayout());
        parent.add(new JScrollPane(source), BorderLayout.CENTER);
        final JPanel paletteRoot = new JPanel(new BorderLayout());
        paletteRoot.add(parent, BorderLayout.CENTER);
        return paletteRoot;
    }

    /** Drains queued EDT work, including the AWT events a host mutation posts. */
    private static void flushEdt() throws Exception {
        for (int pass = 0; pass < 4; pass++) {
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    @Test
    void toolbarOnlySurfaceCoversAllFourExistingPaletteIds() throws Exception {
        final java.util.Map<PaletteFilterHostOperations.PaletteKind, JComponent> roots =
                new java.util.EnumMap<>(PaletteFilterHostOperations.PaletteKind.class);

        final JPanel parameterHost = new JPanel(new BorderLayout());
        final JPanel parameterContent = new JPanel();
        final JPanel parameterToolbar = new JPanel();
        for (String command : List.of(
                "CMD_PARAMETER_PALETTE_ADD_NEW_PARAMETER",
                "CMD_PARAMETER_PALETTE_NEW_FOLDER",
                "CMD_PARAMETER_PALETTE_DELETE_OBJECT")) {
            final JButton button = new JButton();
            button.setActionCommand(command);
            parameterToolbar.add(button);
        }
        parameterHost.add(parameterToolbar, BorderLayout.NORTH);
        parameterHost.add(parameterContent, BorderLayout.CENTER);
        roots.put(PaletteFilterHostOperations.PaletteKind.PARAMETER, parameterContent);

        for (PaletteFilterHostOperations.PaletteKind kind : List.of(
                PaletteFilterHostOperations.PaletteKind.DEFORMER, PaletteFilterHostOperations.PaletteKind.SCENE)) {
            final JPanel hostPanel = new JPanel(new BorderLayout());
            final JPanel nativeToolbar = new JPanel();
            nativeToolbar.add(new JButton("native"));
            hostPanel.add(nativeToolbar, BorderLayout.NORTH);
            hostPanel.add(new JScrollPane(new JTable()), BorderLayout.CENTER);
            roots.put(kind, hostPanel);
        }

        final JTextPane logText = new JTextPane();
        logText.setEditable(false);
        final JPanel logRoot = new JPanel(new BorderLayout());
        logRoot.add(new JScrollPane(logText), BorderLayout.CENTER);
        roots.put(PaletteFilterHostOperations.PaletteKind.LOG, logRoot);

        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(roots::get);
        final List<PaletteToolbarHostOperations.ButtonContribution> buttons = java.util.Arrays.stream(
                        PaletteFilterHostOperations.PaletteKind.values())
                .map(kind -> new PaletteToolbarHostOperations.ButtonContribution(
                        new PaletteToolbarContributionDescriptor(
                                "plugin-a",
                                kind.name().toLowerCase(),
                                "action." + kind.name().toLowerCase(),
                                kind.name(),
                                "icons/test.png",
                                kind.name(),
                                "start",
                                kind.ordinal()),
                        () -> {}))
                .toList();
        host.setContributions(buttons);
        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(1, countNamed(parameterHost, "turboismPaletteToolbarButton"));
        assertEquals(
                1,
                countNamed(
                        roots.get(PaletteFilterHostOperations.PaletteKind.DEFORMER), "turboismPaletteToolbarButton"));
        assertEquals(
                1,
                countNamed(roots.get(PaletteFilterHostOperations.PaletteKind.SCENE), "turboismPaletteToolbarButton"));
        assertEquals(1, countNamed(logRoot, "turboismPaletteToolbarButton"));
    }

    private static int countNamed(final Component root, final String name) {
        int count = name.equals(root.getName()) ? 1 : 0;
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) count += countNamed(child, name);
        }
        return count;
    }

    private static JTextField findFilterField(final Component root) {
        if (root instanceof JTextField field && "turboismPaletteFilterField".equals(field.getName())) {
            return field;
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                final JTextField found = findFilterField(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JTextPane findFilteredPane(final Component root) {
        if (root instanceof JTextPane pane
                && Boolean.TRUE.equals(pane.getClientProperty("turboism.paletteFilter.filteredTextPane"))) {
            return pane;
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                final JTextPane found = findFilteredPane(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------- tree filtering

    @Test
    void filteredTreeModelKeepsMatchingNodesAndTheirAncestors() {
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        final javax.swing.tree.DefaultMutableTreeNode folderA = new javax.swing.tree.DefaultMutableTreeNode("Folder A");
        final javax.swing.tree.DefaultMutableTreeNode child1 =
                new javax.swing.tree.DefaultMutableTreeNode("ParamAngleX");
        final javax.swing.tree.DefaultMutableTreeNode child2 = new javax.swing.tree.DefaultMutableTreeNode("ParamLip");
        final javax.swing.tree.DefaultMutableTreeNode folderB = new javax.swing.tree.DefaultMutableTreeNode("Folder B");
        final javax.swing.tree.DefaultMutableTreeNode child3 = new javax.swing.tree.DefaultMutableTreeNode("ParamEye");
        root.add(folderA);
        folderA.add(child1);
        folderA.add(child2);
        root.add(folderB);
        folderB.add(child3);
        final javax.swing.tree.DefaultTreeModel delegate = new javax.swing.tree.DefaultTreeModel(root);

        final FilteredTreeModel filtered = new FilteredTreeModel(delegate, "angle", String::valueOf);

        // root visible (always), folderA visible (descendant matches), child1 visible, child2 hidden
        assertEquals(1, filtered.getChildCount(root));
        assertEquals(folderA, filtered.getChild(root, 0));
        assertEquals(1, filtered.getChildCount(folderA));
        assertEquals(child1, filtered.getChild(folderA, 0));
    }

    @Test
    void filteredTreeModelEmptyKeywordShowsEverything() {
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        root.add(new javax.swing.tree.DefaultMutableTreeNode("Alpha"));
        root.add(new javax.swing.tree.DefaultMutableTreeNode("Beta"));
        final javax.swing.tree.DefaultTreeModel delegate = new javax.swing.tree.DefaultTreeModel(root);
        final FilteredTreeModel filtered = new FilteredTreeModel(delegate, "", String::valueOf);
        assertEquals(2, filtered.getChildCount(root));
    }

    @Test
    void deformerSearchTextUsesOnlyVerifiedSourceEditableIdAndLocalName() {
        // The two accessors model the two exact-version node shapes: the 5.2.03 node exposes
        // {@code h()} and the 5.3.02 node exposes {@code i()}, each returning its own source.
        final DeformerSource hSource = new DeformerSource(new EditableId("Warp4"), "矩形变形器", "wrong-name-1", 1.0f);
        final DeformerSource iSource = new DeformerSource(new EditableId("ArtMesh16"), "矩形 16", "wrong-name-2", 2.0f);
        final ClassLoader loader = PaletteFilterHostOperationsTest.class.getClassLoader();

        // 5.2.03 profile: node→source accessor h() (the fixed routing; would yield the 5.3
        // text if the accessor were still hard-coded to i()).
        final PaletteFilterHostOperations host52 = hostWithResolver("5.2.03", loader);
        assertEquals("warp4 矩形变形器", host52.deformerNodeSearchText(new DeformerNode(hSource, iSource)));

        // 5.3.02 profile: node→source accessor i().
        final PaletteFilterHostOperations host53 = hostWithResolver("5.3.02", loader);
        assertEquals("artmesh16 矩形 16", host53.deformerNodeSearchText(new DeformerNode(hSource, iSource)));
    }

    @Test
    void rawMemberAccessRefusesNamesOutsideTheExemptionList() {
        final Object node = new DeformerNode(new DeformerSource(new EditableId("Warp4"), "矩形", "w", 1.0f));
        // Names absent from the closed exemption sets must be refused, not silently probed.
        assertNull(PaletteFilterHostOperations.invoke(node, "toString"));
        assertNull(PaletteFilterHostOperations.invoke(node, "getSource"));
        assertNull(PaletteFilterHostOperations.field(node, "hSource"));
        // The deformer node accessor is read through the verified record, never a raw-name exemption.
        assertNull(PaletteFilterHostOperations.invoke(node, "h"));
        assertNull(PaletteFilterHostOperations.invoke(node, "i"));
    }

    @Test
    void extractTreeFindsJTreeHeldInAnInstanceField() {
        // The structural probe is bounded and type-directed: an embedded tree stored in a
        // private instance field is located; no named member is required.
        class TreeTable extends JTable {
            @SuppressWarnings("unused")
            private final JTree tree = new JTree();
        }
        assertNotNull(PaletteComponentFinder.extractTree(new TreeTable()));
    }

    @Test
    void nodeSourceProfileReadsTheAccessorPinnedByEveryReviewedControlAppearanceRecord() {
        // The accessor is record data, not a version map: every reviewed release must resolve
        // from its own ui-control-appearance record.
        final ClassLoader loader = PaletteFilterHostOperationsTest.class.getClassLoader();
        final Set<String> accessors = new java.util.HashSet<>();
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final StaticSelector recorded = recordedNodeSourceSelector(version);
            assertEquals("com/live2d/ui/treeTable/c", recorded.ownerInternalName(), version + " pinned owner changed");
            assertEquals(DeformerNodeSourceProfile.ACCESSOR_DESCRIPTOR, recorded.descriptor(), version);
            final DeformerNodeSourceProfile profile = DeformerNodeSourceProfile.forResolver(
                            controlAppearanceResolver(version, recorded.memberName(), loader))
                    .orElseThrow(() -> new AssertionError(version + " pins no deformer node-source accessor"));
            assertEquals(recorded.memberName(), profile.accessorName(), version);
            assertEquals(version, profile.cubismVersion(), version);
            accessors.add(recorded.memberName());
        }
        assertEquals(Set.of("h", "i", "j"), accessors, "reviewed releases use three accessor spellings");
    }

    @Test
    void nodeSourceProfileFailsClosedWithoutAUsableRecordSelector() {
        final ClassLoader loader = PaletteFilterHostOperationsTest.class.getClassLoader();
        assertTrue(DeformerNodeSourceProfile.forResolver(null).isEmpty(), "absent slice yields no profile");
        assertTrue(
                DeformerNodeSourceProfile.forResolver(controlAppearanceResolver(
                                "5.3.02",
                                loader,
                                List.of(StaticSelector.method(
                                        "cubism.ui-control-appearance.parameter-label",
                                        NODE_SOURCE_OWNER,
                                        "h",
                                        "()Ljava/lang/Object;"))))
                        .isEmpty(),
                "a plan without the alias yields no profile");
        assertTrue(
                DeformerNodeSourceProfile.forResolver(controlAppearanceResolver(
                                "5.3.02",
                                loader,
                                List.of(StaticSelector.method(
                                        DeformerNodeSourceProfile.ALIAS,
                                        NODE_SOURCE_OWNER,
                                        "h",
                                        "(I)Ljava/lang/Object;"))))
                        .isEmpty(),
                "an accessor shape this code cannot call yields no profile");
    }

    @Test
    void nonMatchingSourceTypeYieldsEmptySearchText() {
        // A node whose accessor returns an object that is not the verified source type: the
        // id/name chain cannot resolve (owner isInstance check) → per-node fail closed.
        final PaletteFilterHostOperations host =
                hostWithResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader());
        assertEquals("", host.deformerNodeSearchText(new DeformerNode("not-a-source")));
    }

    @Test
    void filteredDeformerTreeExpandsAncestorsToRevealMatchingDescendant() {
        final PaletteFilterHostOperations host =
                hostWithResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader());
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        final DeformerNode parent =
                new DeformerNode(new DeformerSource(new EditableId("Warp4"), "父变形器", "ignored", 4.0f));
        final DeformerNode child =
                new DeformerNode(new DeformerSource(new EditableId("ArtMesh16"), "矩形 16", "ignored", 16.0f));
        root.add(parent);
        parent.add(child);
        final javax.swing.tree.DefaultTreeModel delegate = new javax.swing.tree.DefaultTreeModel(root);
        final FilteredTreeModel filtered = new FilteredTreeModel(delegate, "artmesh16", host::deformerNodeSearchText);
        final javax.swing.JTree tree = onEdt(() -> new javax.swing.JTree(filtered));

        assertEquals(2, onEdt(tree::getRowCount));
        onEdt(() -> PaletteTreeFilter.expandFilteredTree(tree));
        assertEquals(3, onEdt(tree::getRowCount));
        assertEquals(child, onEdt(() -> tree.getPathForRow(2).getLastPathComponent()));

        filtered.setKeyword("矩形 16");
        assertEquals(1, filtered.getChildCount(root));
        assertEquals(child, filtered.getChild(parent, 0));

        filtered.setKeyword("wrongnode1");
        assertEquals(0, filtered.getChildCount(root));
    }

    // ------------------------------------------------ coalesced tree filtering

    /**
     * Regression (edt-perf-fix R2): a keystroke arriving through the scheduling seam must apply the
     * LATEST text, never the initial keyword. Fails on the R1 implementation, where
     * {@code scheduleTreeFilter} ignored its text argument and re-applied the stale
     * {@code state.filterText} (this seam was only masked end-to-end by an ensureFilterBox side
     * effect, which the deformer path must not depend on).
     */
    @Test
    void debouncedTreeFilterAppliesLatestKeystrokeNotInitialText() throws Exception {
        final PaletteFilterHostOperations host =
                hostWithResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader());
        final PaletteFilterState state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        root.add(new javax.swing.tree.DefaultMutableTreeNode("ParamAngleX"));
        final javax.swing.tree.DefaultTreeModel model = new javax.swing.tree.DefaultTreeModel(root);
        final JTree tree = onEdt(() -> new JTree(model));

        onEdt(() -> {
            state.tree = tree;
            state.treeModel = model;
            state.filterText = "initial"; // attach-time keyword
            PaletteTreeFilter.scheduleTreeFilter(host, state, "angle"); // a keystroke lands with the new text
        });

        // Coalesced EDT callback must apply "angle", not "initial".
        final java.util.concurrent.atomic.AtomicReference<FilteredTreeModel> applied =
                new java.util.concurrent.atomic.AtomicReference<>();
        awaitUntil(() -> {
            final FilteredTreeModel filtered = state.filteredTreeModel;
            if (filtered != null) {
                applied.set(filtered);
            }
            return filtered != null;
        });
        assertEquals(
                "angle",
                applied.get().keyword(),
                "coalesced filter must apply the latest keystroke, not the initial text");
    }

    /** Multiple rapid scheduleTreeFilter calls in one EDT turn coalesce into a single apply with the last keyword. */
    @Test
    void coalescedTreeFilterAppliesOnlyLastKeystrokeInSameEdtTurn() throws Exception {
        final PaletteFilterHostOperations host =
                hostWithResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader());
        final PaletteFilterState state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        root.add(new javax.swing.tree.DefaultMutableTreeNode("ParamAngleX"));
        final javax.swing.tree.DefaultTreeModel model = new javax.swing.tree.DefaultTreeModel(root);
        final JTree tree = onEdt(() -> new JTree(model));
        final java.util.concurrent.atomic.AtomicInteger modelChangeCount =
                new java.util.concurrent.atomic.AtomicInteger();
        onEdt(() -> tree.addPropertyChangeListener(JTree.TREE_MODEL_PROPERTY, event -> {
            modelChangeCount.incrementAndGet();
        }));

        onEdt(() -> {
            state.tree = tree;
            state.treeModel = model;
            PaletteTreeFilter.scheduleTreeFilter(host, state, "first");
            PaletteTreeFilter.scheduleTreeFilter(host, state, "second");
            PaletteTreeFilter.scheduleTreeFilter(host, state, "angle");
            assertTrue(state.treeFilterScheduled, "coalesced callback should be queued for the next EDT turn");
            assertNull(state.filteredTreeModel, "filtering must be deferred to the coalesced EDT callback");
            assertEquals(0, modelChangeCount.get(), "tree model must not swap inline during the same EDT turn");
        });

        SwingUtilities.invokeAndWait(() -> {});

        assertFalse(state.treeFilterScheduled, "scheduled flag must clear after the coalesced callback runs");
        assertNotNull(state.filteredTreeModel, "filtered model must be installed once the queued EDT turn drains");
        assertEquals("angle", state.filteredTreeModel.keyword(), "only the last keyword in the burst should apply");
        assertEquals(1, modelChangeCount.get(), "consecutive same-turn schedules must coalesce into one model swap");
    }

    /** A queued coalesced callback must become a no-op if unbind/reset advances the generation first. */
    @Test
    void queuedTreeFilterCallbackIsIgnoredAfterUnbind() throws Exception {
        final PaletteFilterHostOperations host =
                hostWithResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader());
        final PaletteFilterState state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        root.add(new javax.swing.tree.DefaultMutableTreeNode("ParamAngleX"));
        final javax.swing.tree.DefaultTreeModel model = new javax.swing.tree.DefaultTreeModel(root);
        final JTree tree = onEdt(() -> new JTree(model));

        onEdt(() -> {
            state.tree = tree;
            state.treeModel = model;
            PaletteTreeFilter.scheduleTreeFilter(host, state, "angle");
            assertTrue(state.treeFilterScheduled);
            // Simulate unbind/rebind advancing generation before the queued callback runs (even with tree non-null).
            PaletteTreeFilter.restoreOriginalDeformerTree(state, tree);
            assertFalse(state.treeFilterScheduled);
        });

        SwingUtilities.invokeAndWait(() -> {});

        assertSame(model, onEdt(tree::getModel), "stale queued callback must not install a filtered model");
        assertNull(state.filteredTreeModel, "filteredTreeModel must remain null after stale callback is ignored");
    }

    /**
     * Two distinct nodes with colliding equals/hashCode must resolve to their exact distinct indices
     * via object identity in {@link FilteredTreeModel#getIndexOfChild}.
     */
    @Test
    void filteredTreeModelGetIndexOfChildUsesObjectIdentityNotEquals() {
        final class CollidingNode extends javax.swing.tree.DefaultMutableTreeNode {
            CollidingNode(final String label) {
                super(label);
            }

            @Override
            public boolean equals(final Object other) {
                return other instanceof CollidingNode;
            }

            @Override
            public int hashCode() {
                return 42;
            }
        }

        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        final CollidingNode first = new CollidingNode("ParamAngleA");
        final CollidingNode second = new CollidingNode("ParamAngleB");
        final CollidingNode unattachedEqual = new CollidingNode("ParamAngleC");
        root.add(first);
        root.add(second);
        final javax.swing.tree.DefaultTreeModel delegate = new javax.swing.tree.DefaultTreeModel(root);

        final FilteredTreeModel filtered = new FilteredTreeModel(delegate, "angle", String::valueOf);

        assertEquals(2, filtered.getChildCount(root));
        assertSame(first, filtered.getChild(root, 0));
        assertSame(second, filtered.getChild(root, 1));
        assertEquals(0, filtered.getIndexOfChild(root, first), "first instance must resolve to index 0");
        assertEquals(1, filtered.getIndexOfChild(root, second), "second equal-but-distinct instance must resolve to 1");
        assertEquals(
                -1,
                filtered.getIndexOfChild(root, unattachedEqual),
                "an unattached node with equal value must not match by equals()");
        assertEquals(-1, filtered.getIndexOfChild(null, first), "null parent must return -1");
        assertEquals(-1, filtered.getIndexOfChild(root, null), "null child must return -1");
    }

    /** End-to-end: real DocumentListener text change → coalesced EDT callback → filtered tree model keyword. */
    @Test
    void deformerPaletteTypingAppliesLatestKeywordEndToEnd() throws Exception {
        final DeformerPaletteFixture fixture = DeformerPaletteFixture.create();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.DEFORMER ? fixture.paletteRoot : null);
        host.bindParameterRowsResolver(
                editorModelResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader()));
        host.bindControlAppearanceResolver(controlAppearanceResolver(
                "5.3.02", nodeSourceAccessor("5.3.02"), PaletteFilterHostOperationsTest.class.getClassLoader()));
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("def", "DEFORMER")));
        SwingUtilities.invokeAndWait(() -> {});

        final JTextField field = findFilterField(fixture.paletteRoot);
        assertNotNull(field, "filter field must be installed");
        onEdt(() -> field.setText("warp4")); // keystroke
        awaitUntil(() -> {
            final javax.swing.tree.TreeModel current = onEdt(fixture.tree::getModel);
            return current instanceof FilteredTreeModel filtered && "warp4".equals(filtered.keyword());
        });
    }

    @Test
    void unboundEditorModelResolverFailsClosedAndKeepsOriginalTreeModel() throws Exception {
        final DeformerPaletteFixture fixture = DeformerPaletteFixture.create();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.DEFORMER ? fixture.paletteRoot : null);
        // No bindParameterRowsResolver: deformer filtering must fail closed, never silently
        // collapse the tree with an empty search text for every node.
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("def", "DEFORMER")));
        SwingUtilities.invokeAndWait(() -> {});

        assertNull(findFilterField(fixture.paletteRoot), "no filter box when deformer filtering fails closed");
        assertSame(fixture.treeModel, onEdt(fixture.tree::getModel), "original tree model must stay installed");
        final String status = host.attachStatus().get(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        assertTrue(status.startsWith("tree-filter:node-source-unavailable resolver=unbound"), status);
    }

    @Test
    void unboundControlAppearanceSliceFailsClosedAndKeepsOriginalTreeModel() throws Exception {
        final DeformerPaletteFixture fixture = DeformerPaletteFixture.create();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.DEFORMER ? fixture.paletteRoot : null);
        host.bindParameterRowsResolver(
                editorModelResolver("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader()));
        // No control-appearance slice: no record pins the node-source accessor.
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("def", "DEFORMER")));
        SwingUtilities.invokeAndWait(() -> {});

        assertNull(findFilterField(fixture.paletteRoot));
        assertSame(fixture.treeModel, onEdt(fixture.tree::getModel));
        final String status = host.attachStatus().get(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        assertTrue(status.startsWith("tree-filter:node-source-unavailable control-appearance=unbound"), status);
    }

    @Test
    void unresolvableNodeSourceAccessorFailsClosedAndKeepsOriginalTreeModel() throws Exception {
        // A loader that cannot see the pinned treeTable/c owner class: the binding check must
        // fail closed instead of guessing a fallback accessor.
        final ClassLoader blindLoader =
                new java.net.URLClassLoader(new java.net.URL[0], ClassLoader.getPlatformClassLoader());
        final DeformerPaletteFixture fixture = DeformerPaletteFixture.create();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.DEFORMER ? fixture.paletteRoot : null);
        host.bindParameterRowsResolver(editorModelResolver("5.3.02", blindLoader));
        host.bindControlAppearanceResolver(
                controlAppearanceResolver("5.3.02", nodeSourceAccessor("5.3.02"), blindLoader));
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("def", "DEFORMER")));
        SwingUtilities.invokeAndWait(() -> {});

        assertNull(findFilterField(fixture.paletteRoot));
        assertSame(fixture.treeModel, onEdt(fixture.tree::getModel));
        final String status = host.attachStatus().get(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        assertTrue(status.startsWith("tree-filter:node-source-unavailable accessor="), status);
    }

    @Test
    void missingIdNameChainAliasFailsClosedAndKeepsOriginalTreeModel() throws Exception {
        final DeformerPaletteFixture fixture = DeformerPaletteFixture.create();
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.DEFORMER ? fixture.paletteRoot : null);
        host.bindParameterRowsResolver(
                editorModelResolverWithoutLocalName("5.3.02", PaletteFilterHostOperationsTest.class.getClassLoader()));
        host.bindControlAppearanceResolver(controlAppearanceResolver(
                "5.3.02", nodeSourceAccessor("5.3.02"), PaletteFilterHostOperationsTest.class.getClassLoader()));
        host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("def", "DEFORMER")));
        SwingUtilities.invokeAndWait(() -> {});

        assertNull(findFilterField(fixture.paletteRoot));
        assertSame(fixture.treeModel, onEdt(fixture.tree::getModel));
        final String status = host.attachStatus().get(PaletteFilterHostOperations.PaletteKind.DEFORMER);
        assertTrue(status.startsWith("tree-filter:node-source-unavailable alias="), status);
    }

    /** Polls while pumping the EDT (Swing timers and the prewarm apply run on it). */
    private static void awaitUntil(final java.util.function.BooleanSupplier condition) {
        Await.condition(
                "condition not met within 5s",
                () -> {
                    try {
                        SwingUtilities.invokeAndWait(() -> {});
                    } catch (Exception exception) {
                        throw new RuntimeException(exception);
                    }
                    return condition.getAsBoolean();
                },
                java.time.Duration.ofSeconds(5));
    }

    @Test
    void parameterToolbarStillMatchesWhenNativeToolbarHasExtraButtons() {
        onEdt(() -> {
            final JPanel toolbar = new JPanel();
            final JButton add = new JButton();
            add.setActionCommand("CMD_PARAMETER_PALETTE_ADD_NEW_PARAMETER");
            final JButton folder = new JButton();
            folder.setActionCommand("CMD_PARAMETER_PALETTE_NEW_FOLDER");
            final JButton delete = new JButton();
            delete.setActionCommand("CMD_PARAMETER_PALETTE_DELETE_OBJECT");
            toolbar.add(add);
            toolbar.add(folder);
            toolbar.add(delete);
            for (int index = 0; index < 4; index++) {
                toolbar.add(new JButton("extra-" + index));
            }
            assertTrue(PaletteComponentFinder.isParameterToolbar(toolbar));
        });
    }

    @Test
    void parameterToolbarMatchesLocalizedCubism5304Tooltips() {
        onEdt(() -> {
            final String[][] tooltipSets = {
                {"Create new parameter", "Create new folder", "Delete selected element"},
                {
                    "\u65b0\u898f\u30d1\u30e9\u30e1\u30fc\u30bf\u306e\u4f5c\u6210",
                    "\u65b0\u898f\u30d5\u30a9\u30eb\u30c0\u306e\u4f5c\u6210",
                    "\u9078\u629e\u3057\u3066\u3044\u308b\u8981\u7d20\u306e\u524a\u9664"
                },
                {
                    "\uc0c8 \ud30c\ub77c\ubbf8\ud130 \uc0dd\uc131",
                    "\uc0c8 \ud3f4\ub354 \ub9cc\ub4e4\uae30",
                    "\uc120\ud0dd\ud55c \uc694\uc18c \uc0ad\uc81c"
                },
                {
                    "\u521b\u5efa\u65b0\u53c2\u6570",
                    "\u521b\u5efa\u65b0\u6587\u4ef6\u5939",
                    "\u5220\u9664\u9009\u5b9a\u7684\u5143\u7d20"
                }
            };
            for (final String[] tips : tooltipSets) {
                final JPanel toolbar = new JPanel();
                for (final String tip : tips) {
                    final JButton button = new JButton();
                    button.setToolTipText(tip);
                    toolbar.add(button);
                }
                assertTrue(PaletteComponentFinder.isParameterToolbar(toolbar), "expected match for " + tips[0]);
            }

            // Parameter filter box must anchor at the top keyform toolbar (matching Deformer) when present.
            final JPanel topToolbar = new JPanel();
            topToolbar.add(new JButton("Keyform"));
            final JPanel rowsPanel = new JPanel();
            final JScrollPane rowsScroll = new JScrollPane(rowsPanel);
            final JPanel bottomToolbar = new JPanel();
            bottomToolbar.add(new JButton("Create new parameter"));
            bottomToolbar.add(new JButton("Create new folder"));
            bottomToolbar.add(new JButton("Delete selected element"));

            final JPanel paramPalette = new JPanel();
            paramPalette.setLayout(new javax.swing.BoxLayout(paramPalette, javax.swing.BoxLayout.Y_AXIS));
            paramPalette.add(topToolbar);
            paramPalette.add(rowsScroll);
            paramPalette.add(bottomToolbar);
            assertSame(
                    topToolbar,
                    PaletteComponentFinder.findParameterFilterAnchor(rowsPanel, bottomToolbar),
                    "Parameter filter box must anchor above the top keyform toolbar");

            final JPanel singleToolbarPalette = new JPanel(new BorderLayout());
            singleToolbarPalette.add(rowsScroll, BorderLayout.CENTER);
            singleToolbarPalette.add(bottomToolbar, BorderLayout.SOUTH);
            assertSame(
                    bottomToolbar,
                    PaletteComponentFinder.findParameterFilterAnchor(rowsPanel, bottomToolbar),
                    "Without a distinct top toolbar, anchor falls back safely to the bottom toolbar");
        });
    }

    @Test
    void partsNativeSearchAdapterReusesNativeFieldAndToggleButtonsWithoutHidingBar() {
        onEdt(() -> {
            final PaletteFilterHostOperations host = new PaletteFilterHostOperations();
            final javax.swing.Icon offIcon = new javax.swing.ImageIcon();
            final javax.swing.Icon onIcon = new javax.swing.ImageIcon();
            final AtomicInteger filterTriggerCount = new AtomicInteger();
            final javax.swing.JButton searchToggle = new javax.swing.JButton(offIcon);
            searchToggle.addActionListener(ignored -> {
                searchToggle.setIcon(searchToggle.getIcon() == offIcon ? onIcon : offIcon);
                filterTriggerCount.incrementAndGet();
            });
            final javax.swing.JTextField nativeSearch = new javax.swing.JTextField();
            nativeSearch.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                private void onEdit() {
                    if (!Boolean.TRUE.equals(nativeSearch.getClientProperty("IS_IN_TEXT_SETTER"))
                            && searchToggle.getIcon() == onIcon) {
                        filterTriggerCount.incrementAndGet();
                    }
                }

                @Override
                public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                    onEdit();
                }

                @Override
                public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                    onEdit();
                }

                @Override
                public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                    onEdit();
                }
            });

            final JPanel fieldWrap = new JPanel(new BorderLayout());
            fieldWrap.add(nativeSearch, BorderLayout.CENTER);
            final JPanel nativeSearchRow = new JPanel(new BorderLayout());
            nativeSearchRow.add(searchToggle, BorderLayout.WEST);
            nativeSearchRow.add(fieldWrap, BorderLayout.CENTER);
            final JPanel partsRoot = new JPanel(new BorderLayout());
            partsRoot.add(nativeSearchRow, BorderLayout.NORTH);

            assertNull(
                    host.createViewStateAdapter(dev.turboism.sdk.ui.PaletteTabInfo.Kind.PARTS, partsRoot, false),
                    "syncFilter=true must not create a Parts view-state adapter");
            assertTrue(nativeSearchRow.isVisible());

            final var adapter =
                    host.createViewStateAdapter(dev.turboism.sdk.ui.PaletteTabInfo.Kind.PARTS, partsRoot, true);
            assertNotNull(adapter);
            assertFalse(
                    adapter.supportsTransientMirror(),
                    "native Parts search adapter must opt into snapshot fallback instead of mirror-time tree rebuilds");
            assertTrue(nativeSearchRow.isVisible(), "Parts adapter must keep native search bar visible in place");
            assertNull(
                    adapter.createViewChrome(partsRoot, adapter.captureViewState(partsRoot), ignored -> {}),
                    "Parts adapter must reuse native search bar instead of injecting duplicate chrome");

            final Object dockSnapshot = adapter.captureViewState(partsRoot);
            searchToggle.doClick(0);
            nativeSearch.setText("eye");
            final Object flyoutSnapshot = adapter.captureViewState(partsRoot);
            assertNotEquals(dockSnapshot, flyoutSnapshot);

            filterTriggerCount.set(0);
            adapter.applyViewState(partsRoot, dockSnapshot);
            assertEquals("", nativeSearch.getText(), "switching back to dock must restore empty search text");
            assertSame(offIcon, searchToggle.getIcon(), "switching back to dock must restore search toggle icon");
            assertEquals(1, filterTriggerCount.get(), "switching text + toggle must trigger native Parts filter once");

            filterTriggerCount.set(0);
            adapter.applyViewState(partsRoot, flyoutSnapshot);
            assertEquals("eye", nativeSearch.getText(), "switching to flyout must restore flyout search text");
            assertSame(onIcon, searchToggle.getIcon(), "switching to flyout must restore active search toggle icon");
            assertEquals(
                    1, filterTriggerCount.get(), "restoring flyout search + toggle must trigger native filter once");

            // Missing native search field must fail closed.
            assertNull(
                    host.createViewStateAdapter(
                            dev.turboism.sdk.ui.PaletteTabInfo.Kind.PARTS, new JPanel(new BorderLayout()), true),
                    "Parts adapter must fail closed when native search field is absent");
        });
    }

    @Test
    void viewStateAdapterKeepsInPlaceFilterBoxVisibleAndFailsClosedOnUnboundHosts() {
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations();
        host.setFilterContributions(List.of(
                new PaletteFilterRegistry.PaletteFilterContribution("f.param", "PARAMETER", "p", 1),
                new PaletteFilterRegistry.PaletteFilterContribution("f.deformer", "DEFORMER", "d", 1),
                new PaletteFilterRegistry.PaletteFilterContribution("f.scene", "SCENE", "s", 1),
                new PaletteFilterRegistry.PaletteFilterContribution("f.log", "LOG", "l", 1)));

        onEdt(() -> {
            final JPanel genericTarget = new JPanel(new BorderLayout());
            assertNull(
                    host.createViewStateAdapter(dev.turboism.sdk.ui.PaletteTabInfo.Kind.DEFORMER, genericTarget, true),
                    "deformer adapter must fail closed when node-source resolver is unbound");
            assertNull(
                    host.createViewStateAdapter(dev.turboism.sdk.ui.PaletteTabInfo.Kind.PARAMETER, genericTarget, true),
                    "parameter adapter must fail closed when parameter-row catalog is unbound");
            assertNull(
                    host.createViewStateAdapter(dev.turboism.sdk.ui.PaletteTabInfo.Kind.SCENE, genericTarget, true),
                    "scene adapter must fail closed when scene filter sink is unbound");

            final JTextPane logPane = new JTextPane();
            logPane.setEditable(false);
            logPane.setText("INFO first\nERROR boom\n");
            final JScrollPane scroll = new JScrollPane(logPane);
            final JPanel logRoot = new JPanel(new BorderLayout());
            logRoot.add(scroll, BorderLayout.CENTER);
            final var logAdapter =
                    host.createViewStateAdapter(dev.turboism.sdk.ui.PaletteTabInfo.Kind.LOG, logRoot, true);
            assertNotNull(logAdapter, "pure Swing log adapter remains available without host reflection");
            assertNull(
                    logAdapter.createViewChrome(logRoot, logAdapter.captureViewState(logRoot), ignored -> {}),
                    "in-place filter adapter must not inject duplicate top chrome");

            // Transient mirror text override must not mutate the live FilterBox Document or caret.
            final AtomicInteger docChanges = new AtomicInteger();
            final FilterBox filterBox = PaletteToolbarSupport.createFilterBox("Filter...", "live-query", ignored -> {});
            filterBox.field.setSize(160, 26);
            filterBox.field.setCaretPosition(4);
            filterBox.field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                    docChanges.incrementAndGet();
                }

                @Override
                public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                    docChanges.incrementAndGet();
                }

                @Override
                public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                    docChanges.incrementAndGet();
                }
            });
            filterBox.setTransientRenderText("passive-text");
            final java.awt.image.BufferedImage image =
                    new java.awt.image.BufferedImage(160, 26, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            final java.awt.Graphics2D g2 = image.createGraphics();
            try {
                filterBox.field.paint(g2);
            } finally {
                g2.dispose();
            }
            filterBox.setTransientRenderText(null);
            assertEquals("live-query", filterBox.field.getText());
            assertEquals(4, filterBox.field.getCaretPosition(), "transient mirror paint must preserve live caret");
            assertEquals(0, docChanges.get(), "transient mirror paint must not mutate live Document");

            logAdapter.closeViewStateAdapter(logRoot);
        });
    }

    @Test
    void parameterRowsMatchNameOrEditableIdAndKeepAncestorGroups() {
        final JPanel root = new JPanel();
        final JPanel folder = new JPanel();
        final JPanel child = new JPanel();
        final JPanel sibling = new JPanel();
        root.add(folder);
        folder.add(child);
        root.add(sibling);
        final List<ParameterFilterRow> rows = List.of(
                new ParameterFilterRow(folder, "facefolder face", true),
                new ParameterFilterRow(child, "paramanglex angle x", false),
                new ParameterFilterRow(sibling, "parammouth mouth", false));
        final java.util.Map<JComponent, Boolean> original = new java.util.IdentityHashMap<>();
        rows.forEach(row -> original.put(row.component(), row.component().isVisible()));

        onEdt(() -> PaletteParameterRows.applyParameterRows(rows, original, "paramanglex"));
        assertTrue(folder.isVisible());
        assertTrue(child.isVisible());
        assertFalse(sibling.isVisible());

        onEdt(() -> PaletteParameterRows.applyParameterRows(rows, original, "mouth"));
        assertFalse(folder.isVisible());
        assertFalse(child.isVisible());
        assertTrue(sibling.isVisible());

        onEdt(() -> PaletteParameterRows.applyParameterRows(rows, original, ""));
        assertTrue(folder.isVisible());
        assertTrue(child.isVisible());
        assertTrue(sibling.isVisible());
    }

    @Test
    void matchingEveryParameterUsesLinearRowVisits() {
        final java.util.List<ParameterFilterRow> values = new java.util.ArrayList<>();
        final JPanel root = new JPanel();
        for (int i = 0; i < 128; i++) {
            final JPanel row = new JPanel();
            root.add(row);
            values.add(new ParameterFilterRow(row, "Param" + i, false));
        }
        final java.util.concurrent.atomic.AtomicInteger visits = new java.util.concurrent.atomic.AtomicInteger();
        final List<ParameterFilterRow> counted = new java.util.AbstractList<>() {
            @Override
            public ParameterFilterRow get(final int index) {
                visits.incrementAndGet();
                return values.get(index);
            }

            @Override
            public int size() {
                return values.size();
            }
        };
        onEdt(() -> PaletteParameterRows.applyParameterRows(counted, java.util.Map.of(), "Param"));
        assertTrue(visits.get() <= 4 * values.size(), "row visits=" + visits.get());
        assertTrue(values.stream().allMatch(row -> row.component().isVisible()));
    }

    @Test
    void unchangedParameterVisibilityDoesNotRequestLayoutOrPaint() {
        final CountingParent parent = new CountingParent();
        final JPanel row = new JPanel();
        parent.add(row);
        final var rows = List.of(new ParameterFilterRow(row, "ParamA", false));
        onEdt(() -> {
            parent.layouts = 0;
            parent.paints = 0;
            for (int i = 0; i < 10; i++) {
                PaletteParameterRows.applyParameterRows(rows, java.util.Map.of(row, true), "");
            }
            assertEquals(0, parent.layouts);
            assertEquals(0, parent.paints);
        });
    }

    @Test
    void unchangedFilterStillDetectsReparentingLabelChangesAndExternalVisibility() {
        onEdt(() -> {
            final JPanel root = new JPanel();
            final JPanel first = new JPanel();
            final JPanel second = new JPanel();
            final JPanel child = new JPanel();
            root.add(first);
            root.add(second);
            first.add(child);
            final var state = new PaletteFilterState(PaletteFilterHostOperations.PaletteKind.PARAMETER);
            state.rows = List.of(
                    new ParameterFilterRow(first, "first", true),
                    new ParameterFilterRow(second, "second", true),
                    new ParameterFilterRow(child, "needle", false));
            state.rows.forEach(row -> state.originalRowVisibility.put(row.component(), true));
            PaletteParameterRows.applyParameterFilter(state, "needle");
            assertTrue(first.isVisible());
            assertFalse(second.isVisible());
            PaletteParameterRows.applyParameterFilter(state, "needle");
            second.add(child);
            PaletteParameterRows.applyParameterFilter(state, "needle");
            assertFalse(first.isVisible());
            assertTrue(second.isVisible());
            child.setVisible(false);
            PaletteParameterRows.applyParameterFilter(state, "needle");
            assertTrue(child.isVisible());
            state.rows = List.of(state.rows.get(0), state.rows.get(1), new ParameterFilterRow(child, "renamed", false));
            PaletteParameterRows.applyParameterFilter(state, "needle");
            assertFalse(child.isVisible());
            assertFalse(second.isVisible());
            PaletteParameterRows.applyParameterFilter(state, "");
            assertTrue(first.isVisible());
            assertTrue(second.isVisible());
            assertTrue(child.isVisible());
        });
    }

    private static final class CountingParent extends JPanel {
        private int layouts;
        private int paints;

        @Override
        public void revalidate() {
            layouts++;
        }

        @Override
        public void repaint() {
            paints++;
        }
    }

    private static final class DeformerNode extends javax.swing.tree.DefaultMutableTreeNode {
        private final Object hSource;
        private final Object iSource;

        private DeformerNode(final Object source) {
            this(source, source);
        }

        private DeformerNode(final Object hSource, final Object iSource) {
            super(hSource);
            this.hSource = hSource;
            this.iSource = iSource;
        }

        /** 5.0.00–5.1.01 and 5.2.x node→source accessor pinned by the ui-control-appearance records. */
        public Object h() {
            return hSource;
        }

        /** 5.1.02–5.1.03 node→source accessor pinned by the ui-control-appearance records. */
        public Object j() {
            return hSource;
        }

        /** 5.3.x node→source accessor pinned by the ui-control-appearance records. */
        public Object i() {
            return iSource;
        }

        EditableId getId() {
            return new EditableId("WrongNode1");
        }

        String getLocalName() {
            return "错误节点名称 1";
        }

        @Override
        public Object getUserObject() {
            return new DeformerSource(new EditableId("WrongUser1"), "错误用户物体 1", "ignored", 1.0f);
        }

        Object getSource() {
            return new DeformerSource(new EditableId("WrongSource1"), "错误来源 1", "ignored", 1.0f);
        }
    }

    private static final class DeformerSource {
        private final EditableId id;
        private final String localName;
        private final String wrongName;
        private final float wrongValue;

        private DeformerSource(
                final EditableId id, final String localName, final String wrongName, final float wrongValue) {
            this.id = id;
            this.localName = localName;
            this.wrongName = wrongName;
            this.wrongValue = wrongValue;
        }

        public EditableId getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        String getName() {
            return wrongName;
        }

        float getValue() {
            return wrongValue;
        }
    }

    private record EditableId(String value) {
        public String getIdString() {
            return value;
        }
    }

    // ------------------------------------------------------------- helpers

    /** Verified Editor-model id/name chain selectors shaped after the real fixture classes. */
    private static List<StaticSelector> idNameSelectors() {
        final String sourceOwner = "dev/turboism/ui/filter/PaletteFilterHostOperationsTest$DeformerSource";
        final String idOwner = "dev/turboism/ui/filter/PaletteFilterHostOperationsTest$EditableId";
        return List.of(
                StaticSelector.method(
                        "fixture",
                        "cubism.editor-model.parameter-controllable-source.id",
                        sourceOwner,
                        "getId",
                        "()L" + idOwner + ";",
                        0),
                StaticSelector.method(
                        "fixture", "cubism.editor-model.id.value", idOwner, "getIdString", "()Ljava/lang/String;", 0),
                StaticSelector.method(
                        "fixture",
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        sourceOwner,
                        "getLocalName",
                        "()Ljava/lang/String;",
                        0));
    }

    /** Test resolver for one exact Cubism version with the full id/name chain. */
    private static VerifiedMemberResolver editorModelResolver(final String version, final ClassLoader classLoader) {
        return TestVerifiedResolvers.create(
                version,
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read"),
                idNameSelectors(),
                classLoader);
    }

    /** Test resolver whose verified plan lacks the local-name alias (whole-chain fail closed). */
    private static VerifiedMemberResolver editorModelResolverWithoutLocalName(
            final String version, final ClassLoader classLoader) {
        return TestVerifiedResolvers.create(
                version,
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read"),
                idNameSelectors().subList(0, 2),
                classLoader);
    }

    /** Host with the exact-version Editor-model resolver bound. */
    private static PaletteFilterHostOperations hostWithResolver(final String version, final ClassLoader classLoader) {
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations();
        host.bindParameterRowsResolver(editorModelResolver(version, classLoader));
        host.bindControlAppearanceResolver(
                controlAppearanceResolver(version, nodeSourceAccessor(version), classLoader));
        return host;
    }

    /** Internal name of the fixture class that stands in for the record-pinned tree-table node. */
    private static final String NODE_SOURCE_OWNER =
            "dev/turboism/ui/filter/PaletteFilterHostOperationsTest$DeformerNode";

    /** Control-appearance resolver pinning the record's deformer node-source accessor. */
    private static VerifiedMemberResolver controlAppearanceResolver(
            final String version, final String memberName, final ClassLoader classLoader) {
        return controlAppearanceResolver(
                version,
                classLoader,
                List.of(StaticSelector.method(
                        DeformerNodeSourceProfile.ALIAS,
                        NODE_SOURCE_OWNER,
                        memberName,
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC)));
    }

    /** Control-appearance resolver with an explicit selector set. */
    private static VerifiedMemberResolver controlAppearanceResolver(
            final String version, final ClassLoader classLoader, final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                version,
                "adapter.editor-ui.control-appearance",
                Set.of("cubism.editor-ui.control-appearance.deformer-control-row"),
                selectors,
                classLoader);
    }

    /** Deformer node-source accessor the materialized control-appearance record pins for a release. */
    private static String nodeSourceAccessor(final String version) {
        return recordedNodeSourceSelector(version).memberName();
    }

    /** Node-source selector the materialized control-appearance record pins for a release. */
    private static StaticSelector recordedNodeSourceSelector(final String version) {
        try {
            return TestVerificationRecords.selector(version, "ui-control-appearance", DeformerNodeSourceProfile.ALIAS);
        } catch (java.io.IOException unreadableRecord) {
            throw new AssertionError(version + " control-appearance record is unavailable", unreadableRecord);
        }
    }

    /** Deformer palette attachment fixture: embedded tree-table seam, toolbar and palette root. */
    private record DeformerPaletteFixture(JPanel paletteRoot, JTree tree, javax.swing.tree.TreeModel treeModel) {

        static DeformerPaletteFixture create() {
            final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
            final javax.swing.tree.DefaultMutableTreeNode folder =
                    new javax.swing.tree.DefaultMutableTreeNode("Folder");
            root.add(folder);
            folder.add(new DeformerNode(new DeformerSource(new EditableId("Warp4"), "矩形变形器", "ignored", 4.0f)));
            final javax.swing.tree.DefaultTreeModel treeModel = new javax.swing.tree.DefaultTreeModel(root);
            final JTable table = new JTable();
            final JTree[] embedded = new JTree[1];
            onEdt(() -> {
                final JTree tree = new JTree(treeModel); // embedded tree-table seam for extractTree
                embedded[0] = tree;
                table.add(tree);
            });
            final JPanel parent = new JPanel(new BorderLayout());
            final JPanel toolbar = new JPanel();
            toolbar.add(new JButton("native"));
            parent.add(new JScrollPane(table), BorderLayout.CENTER);
            parent.add(toolbar, BorderLayout.NORTH);
            final JPanel paletteRoot = new JPanel(new BorderLayout());
            paletteRoot.add(parent, BorderLayout.CENTER);
            return new DeformerPaletteFixture(paletteRoot, embedded[0], treeModel);
        }
    }

    private static PaletteFilterRegistry.PaletteFilterContribution contribution(String id, String paletteId) {
        return new PaletteFilterRegistry.PaletteFilterContribution(id, paletteId, "placeholder", 10);
    }

    private static void onEdt(final Runnable runnable) {
        onEdt(() -> {
            runnable.run();
            return null;
        });
    }

    private static <T> T onEdt(final java.util.concurrent.Callable<T> callable) {
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    result.set(callable.call());
                } catch (Throwable throwable) {
                    failure.set(throwable);
                }
            });
        } catch (InterruptedException | InvocationTargetException interrupted) {
            throw new AssertionError(interrupted);
        }
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        return result.get();
    }

    @Test
    void parameterToolbarDetectionRecognizesLocalizedTooltipsWithoutActionCommands() {
        onEdt(() -> {
            for (List<String> tooltips : List.of(
                    List.of("Create new parameter", "Create new folder", "Delete selected element"),
                    List.of("创建新参数", "创建新文件夹", "删除选定的元素"),
                    List.of("新規パラメータの作成", "新規フォルダの作成", "選択している要素の削除"),
                    List.of("새 파라미터 생성", "새 폴더 만들기", "선택한 요소 삭제"))) {
                final JPanel toolbar = new JPanel();
                for (String tooltip : tooltips) {
                    final JButton button = new JButton();
                    button.setToolTipText(tooltip);
                    toolbar.add(button);
                }
                assertTrue(
                        PaletteComponentFinder.isParameterToolbar(toolbar),
                        "toolbar must match localized tooltips: " + tooltips);
            }
            final JPanel unrelated = new JPanel();
            for (int index = 0; index < 4; index++) {
                unrelated.add(new JButton("Other"));
            }
            assertFalse(
                    PaletteComponentFinder.isParameterToolbar(unrelated),
                    "toolbar must not match an unrelated button row");
        });
    }

    @Test
    void activeParameterSearchReappliesAfterNativeRowRefreshAndRebuild() throws Exception {
        final javax.swing.JFrame frame = onEdt(() -> visibleCubismFrame("CubismParameterSearch"));
        final JPanel parameterHost = new JPanel(new BorderLayout());
        final JPanel toolbar = new JPanel();
        for (String command : List.of(
                "CMD_PARAMETER_PALETTE_ADD_NEW_PARAMETER",
                "CMD_PARAMETER_PALETTE_NEW_FOLDER",
                "CMD_PARAMETER_PALETTE_DELETE_OBJECT")) {
            final JButton button = new JButton();
            button.setActionCommand(command);
            toolbar.add(button);
        }
        final JPanel content = new JPanel();
        parameterHost.add(toolbar, BorderLayout.NORTH);
        parameterHost.add(content, BorderLayout.CENTER);
        onEdt(() -> {
            frame.getContentPane().add(parameterHost, BorderLayout.CENTER);
            frame.validate();
        });
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        coordinator.replaceHostGeneration(1);
        final ParameterControlAppearanceProvider provider = new ParameterControlAppearanceProvider(1, coordinator);
        final AtomicReference<com.live2d.ui.swingImpl.p> angleRow = new AtomicReference<>();
        final AtomicReference<com.live2d.ui.swingImpl.p> mouthRow = new AtomicReference<>();
        onEdt(() -> {
            final com.live2d.ui.swingImpl.p angle = new com.live2d.ui.swingImpl.p();
            final JLabel angleLabel = new JLabel("Angle X");
            angle.add(angleLabel);
            final com.live2d.ui.swingImpl.p mouth = new com.live2d.ui.swingImpl.p();
            final JLabel mouthLabel = new JLabel("Mouth Open");
            mouth.add(mouthLabel);
            content.add(angle);
            content.add(mouth);
            angleRow.set(angle);
            mouthRow.set(mouth);
            provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "ParamAngleX", angleLabel);
            provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "ParamMouth", mouthLabel);
        });
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations(
                kind -> kind == PaletteFilterHostOperations.PaletteKind.PARAMETER ? content : null);
        try {
            host.bindParameterRows(coordinator);
            host.onPaletteFilterVisibilityChanged("probe", List.of(contribution("param", "PARAMETER")));
            host.connect(getClass().getClassLoader());
            flushEdt();
            final JTextField field = findFilterField(parameterHost);
            assertNotNull(field, host.attachStatus().toString());

            onEdt(() -> field.setText("angle"));
            flushEdt();
            assertTrue(angleRow.get().isVisible());
            assertFalse(mouthRow.get().isVisible());

            onEdt(() -> mouthRow.get().setVisible(true));
            flushEdt();
            assertFalse(mouthRow.get().isVisible(), "active keyword must survive a native visibility refresh");

            final AtomicReference<com.live2d.ui.swingImpl.p> rebuiltAngle = new AtomicReference<>();
            final AtomicReference<com.live2d.ui.swingImpl.p> rebuiltMouth = new AtomicReference<>();
            onEdt(() -> {
                content.removeAll();
                final com.live2d.ui.swingImpl.p angle = new com.live2d.ui.swingImpl.p();
                final JLabel angleLabel = new JLabel("Angle Y");
                angle.add(angleLabel);
                final com.live2d.ui.swingImpl.p mouth = new com.live2d.ui.swingImpl.p();
                final JLabel mouthLabel = new JLabel("Mouth Open Y");
                mouth.add(mouthLabel);
                content.add(angle);
                content.add(mouth);
                rebuiltAngle.set(angle);
                rebuiltMouth.set(mouth);
                provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "ParamAngleY", angleLabel);
                provider.bind(ParameterControlAppearanceProvider.Kind.PARAMETER, "ParamMouthY", mouthLabel);
            });
            flushEdt();
            assertTrue(rebuiltAngle.get().isVisible());
            assertFalse(rebuiltMouth.get().isVisible(), "rebuilt rows must inherit the active keyword filter");

            onEdt(() -> field.setText(""));
            flushEdt();
            assertTrue(rebuiltAngle.get().isVisible());
            assertTrue(rebuiltMouth.get().isVisible());
        } finally {
            host.close();
            onEdt(() -> {
                provider.close();
                coordinator.close();
                frame.dispose();
            });
        }
    }

    @Test
    void unrelatedContainerEventsAvoidWindowFallbackScansWhileLocalMountAndDocumentSwitchAttach() throws Exception {
        final javax.swing.JFrame cubismFrame = onEdt(() -> visibleCubismFrame("CubismSubtreeFilter"));
        final PaletteFilterHostOperations host = new PaletteFilterHostOperations();
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1,
                        4,
                        ignored -> {},
                        java.time.Clock.fixed(
                                java.time.Instant.parse("2026-08-23T00:00:00Z"), java.time.ZoneOffset.UTC)),
                ignored -> {});
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler);
        final dev.turboism.sdk.plugin.Registration brokerSub = host.attachEventBroker(broker);
        try {
            host.onPaletteFilterVisibilityChanged(
                    "probe", List.of(contribution("scene", "SCENE"), contribution("log", "LOG")));
            host.connect(getClass().getClassLoader());
            flushEdt();

            final long baselineReconciles = host.reconcileCount();
            final long baselineScans = host.windowFallbackScanCount();

            // Adding unrelated Swing panels/labels inside the main Cubism frame must NOT trigger
            // full-window fallback scans or reconciles for unbound SCENE/LOG kinds.
            onEdt(() -> {
                final JPanel unrelatedContainer = new JPanel();
                cubismFrame.getContentPane().add(unrelatedContainer, BorderLayout.SOUTH);
                for (int i = 0; i < 20; i++) {
                    final JPanel item = new JPanel();
                    item.add(new JLabel("unrelated-row-" + i));
                    item.add(new JButton("btn-" + i));
                    unrelatedContainer.add(item);
                }
                cubismFrame.validate();
            });
            flushEdt();
            flushEdt();

            assertEquals(
                    baselineScans,
                    host.windowFallbackScanCount(),
                    "unrelated COMPONENT_ADDED events must not trigger Window.getWindows() fallback scans");
            assertEquals(
                    baselineReconciles,
                    host.reconcileCount(),
                    "unrelated COMPONENT_ADDED events must not queue reconciles");

            // Mounting a real LOG palette subtree must attach locally with zero window fallback scans.
            final JPanel logRoot = logPaletteRoot();
            onEdt(() -> {
                cubismFrame.getContentPane().add(logRoot, BorderLayout.EAST);
                cubismFrame.validate();
            });
            flushEdt();
            flushEdt();

            assertNotNull(findFilterField(logRoot), "local LOG subtree mount must attach filter box");
            assertEquals(
                    baselineScans,
                    host.windowFallbackScanCount(),
                    "local subtree mount must attach without falling back to Window.getWindows() scan");

            // Switching active document triggers bounded window discovery for remaining unbound SCENE kind.
            final long scansBeforeSwitch = host.windowFallbackScanCount();
            broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    java.util.Optional.of("doc-anim"),
                    java.util.Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
            awaitUntil(() -> host.windowFallbackScanCount() > scansBeforeSwitch);
            assertTrue(
                    host.windowFallbackScanCount() > scansBeforeSwitch,
                    "successful document switch must allow bounded window discovery for unbound kinds");
        } finally {
            brokerSub.close();
            host.close();
            onEdt(cubismFrame::dispose);
        }
    }
}
