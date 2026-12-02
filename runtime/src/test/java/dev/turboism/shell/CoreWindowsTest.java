package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.CubismJvmSettingsService.CubismJvm;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.awt.GraphicsEnvironment;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import javax.swing.JCheckBox;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CoreWindowsTest {

    private static final PluginLocalization I18N = new PluginLocalization() {
        @Override
        public Locale locale() {
            return Locale.ENGLISH;
        }

        @Override
        public String text(final String key) {
            return switch (key) {
                case "about.eula" -> "EULA";
                case "about.license" -> "License";
                case "about.support-me" -> "Support Me";
                case "about.tagline" -> "For you, a bouquet";
                case "common.turboism" -> "Turboism";
                default -> key;
            };
        }

        @Override
        public String format(final String key, final Object... arguments) {
            return "Version " + arguments[0];
        }

        @Override
        public boolean contains(final String key) {
            return true;
        }
    };

    @Test
    void textIconCheckboxDefaultsAndRoundTripsWithoutChangingOtherSettings() {
        final RuntimeSettings initial = new RuntimeSettings(true, "DEBUG", 256, true, false, true, true, "ja", false);
        final RuntimeSettings[] saved = {initial};
        final RuntimeSettingsService service = new RuntimeSettingsService() {
            @Override
            public RuntimeSettings read() {
                return saved[0];
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings value) {
                return saved[0] = value;
            }

            @Override
            public RuntimeSettingsService.DockCleanupResult cleanEmptyDocks() {
                return new RuntimeSettingsService.DockCleanupResult("done");
            }
        };
        final CoreWindows windows = new CoreWindows(
                I18N,
                service,
                java.util.List::of,
                plugins(),
                RuntimeLogReader.unavailable(),
                dev.turboism.internal.core.KeybindingService.unavailable());
        try {
            final JCheckBox checkbox = windows.createUseTextIconCheckBox(saved[0]);
            assertFalse(checkbox.isSelected());
            checkbox.setSelected(true);
            saved[0] = service.save(CoreWindows.settingsFromControls(
                    saved[0].safeMode(),
                    saved[0].logLevel(),
                    saved[0].maxLogStorageMiB(),
                    saved[0].skipStartupUpdateCheck(),
                    saved[0].skipStartupSplash(),
                    saved[0].skipStartupInformation(),
                    saved[0].separateExportSaveDirectory(),
                    saved[0].locale(),
                    checkbox.isSelected()));
            assertEquals(new RuntimeSettings(true, "DEBUG", 256, true, false, true, true, "ja", true), saved[0]);

            final JCheckBox reopened = windows.createUseTextIconCheckBox(saved[0]);
            assertTrue(reopened.isSelected());
            reopened.setSelected(false);
            saved[0] = service.save(CoreWindows.settingsFromControls(
                    saved[0].safeMode(),
                    saved[0].logLevel(),
                    saved[0].maxLogStorageMiB(),
                    saved[0].skipStartupUpdateCheck(),
                    saved[0].skipStartupSplash(),
                    saved[0].skipStartupInformation(),
                    saved[0].separateExportSaveDirectory(),
                    saved[0].locale(),
                    reopened.isSelected()));
            assertEquals(initial, saved[0]);
        } finally {
            windows.close();
        }
    }

    @Test
    void settingsOkClosesOnlyAfterASuccessfulSave() {
        final int[] closes = {0};

        CoreWindows.saveAndClose(() -> false, () -> closes[0]++);
        assertEquals(0, closes[0]);

        CoreWindows.saveAndClose(() -> true, () -> closes[0]++);
        assertEquals(1, closes[0]);
    }

    @Test
    void cubismJvmContributionTargetsPerformanceAndKeepsBundledJavaFirst() {
        final var contribution = CubismJvmSettingsContribution.create(I18N, cubismJvm(CubismJvm.GRAALVM, true));
        final var choice = (dev.turboism.sdk.ui.settings.SettingsControl.Choice) contribution.control();

        assertEquals("performance", contribution.tab().id());
        assertEquals("bundled", choice.options().get(0).value());
        assertEquals("graalvm", choice.options().get(1).value());
        assertEquals("graalvm", choice.binding().read());
    }

    @Test
    void customGraalVmPathContributionPrecedesTheJvmChoiceAndPersistsThePath() {
        final String[] saved = {"C:\\GraalVM"};
        final CubismJvmSettingsService service = new CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return CubismJvm.BUNDLED;
            }

            @Override
            public CubismJvm save(final CubismJvm next) {
                return next;
            }

            @Override
            public String graalVmPath() {
                return saved[0];
            }

            @Override
            public String saveGraalVmPath(final String value) {
                return saved[0] = value;
            }

            @Override
            public boolean graalVmPathCompatible(final String value) {
                return value == null || value.isBlank() || value.endsWith("\\bin") || value.endsWith("java.exe");
            }
        };

        final var contribution = CubismJvmSettingsContribution.createPath(I18N, service);
        final var text = (dev.turboism.sdk.ui.settings.SettingsControl.Text) contribution.control();

        final var jvmContribution = CubismJvmSettingsContribution.create(I18N, service);
        assertEquals("performance", contribution.tab().id());
        // Decided order for the JVM/memory section: the JVM choice comes first, then the optional
        // custom path, then the memory profile. Asserting the relation instead of the absolute
        // ordinals keeps this test about the order; exact placement is pinned by the layout
        // snapshot in CoreShellTest, so adding a row elsewhere no longer breaks this.
        final var memoryProfile = CubismJvmSettingsContribution.createMemoryProfile(I18N, service);
        assertTrue(
                jvmContribution.index().orElseThrow() < contribution.index().orElseThrow(),
                "the JVM choice must precede the custom GraalVM path");
        assertTrue(
                contribution.index().orElseThrow() < memoryProfile.index().orElseThrow(),
                "the custom GraalVM path must precede the memory profile");
        assertEquals("C:\\GraalVM", text.binding().read());
        assertTrue(text.validator().validate(saved[0], "").accepted());
        assertFalse(text.validator()
                .validate(saved[0], "C:\\ordinary\\java.exe.bak")
                .accepted());
        assertTrue(text.validator().validate(saved[0], "C:\\GraalVM\\bin").accepted());
        text.binding().write("C:\\GraalVM\\bin");
        assertEquals("C:\\GraalVM\\bin", saved[0]);
    }

    /**
     * Every Performance row the renderer can build must declare a tooltip: the optimization rows
     * answer from the catalogue, the JVM rows from this contribution, and a row that loses its key
     * silently stops showing help text instead of failing.
     */
    @Test
    void everyPerformanceRowDeclaresATooltipKey() {
        for (final dev.turboism.config.optimization.Optimization optimization :
                dev.turboism.config.optimization.OptimizationCatalog.persisted()) {
            assertEquals(
                    Optional.of(optimization.tooltipKey()),
                    CubismJvmSettingsContribution.tooltipKey(optimization.contributionId()),
                    "the catalogue declares the tooltip of " + optimization.contributionId());
        }
        for (final String id :
                java.util.List.of("cubism-disable-auto-backup", "cubism-zgc", "cubism-jvm", "cubism-memory-profile")) {
            assertTrue(CubismJvmSettingsContribution.tooltipKey(id).isPresent(), "Missing tooltip key for " + id);
        }
    }

    @Test
    void unavailableGraalVmInitialValueFallsBackToBundled() {
        assertEquals(
                CubismJvm.BUNDLED, CubismJvmSettingsContribution.acceptedInitial(cubismJvm(CubismJvm.GRAALVM, false)));
        assertEquals(
                CubismJvm.GRAALVM, CubismJvmSettingsContribution.acceptedInitial(cubismJvm(CubismJvm.GRAALVM, true)));
    }

    private static CubismJvmSettingsService cubismJvm(final CubismJvm value, final boolean available) {
        return new CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return value;
            }

            @Override
            public CubismJvm save(final CubismJvm next) {
                return next;
            }

            @Override
            public boolean graalVmAvailable() {
                return available;
            }
        };
    }

    @Test
    void missingGraalVmOffersManagedInstallAndSelectsItOnlyAfterSuccess() throws Exception {
        final CubismJvm[] saved = {CubismJvm.BUNDLED};
        final CubismJvmSettingsService service = new CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return saved[0];
            }

            @Override
            public CubismJvm save(final CubismJvm next) {
                return saved[0] = next;
            }

            @Override
            public boolean graalVmAvailable() {
                return false;
            }

            @Override
            public ManagedRuntimeOperation installManagedRuntime() {
                final ManagedRuntimeStatus ready = new ManagedRuntimeStatus(
                        ManagedRuntimeState.READY,
                        MANAGED_GRAAL_VERSION,
                        MANAGED_JAVA_VERSION,
                        Optional.of(java.nio.file.Path.of("managed/bin/java.exe")),
                        1L,
                        1L,
                        "",
                        "ready");
                return new ManagedRuntimeOperation() {
                    @Override
                    public ManagedRuntimeStatus status() {
                        return ready;
                    }

                    @Override
                    public java.util.concurrent.CompletionStage<ManagedRuntimeStatus> completion() {
                        return CompletableFuture.completedFuture(ready);
                    }

                    @Override
                    public boolean cancel() {
                        return false;
                    }
                };
            }
        };
        final var contribution = CubismJvmSettingsContribution.create(I18N, service);
        final var choice = (dev.turboism.sdk.ui.settings.SettingsControl.Choice) contribution.control();

        final var decision = choice.validator().validate("bundled", "graalvm");
        assertFalse(decision.accepted());
        assertTrue(decision.action().isPresent());
        assertTrue(decision.link().isPresent());
        assertEquals(CubismJvm.BUNDLED, saved[0]);

        final var result = decision.action()
                .orElseThrow()
                .action()
                .start()
                .completion()
                .toCompletableFuture()
                .get();
        assertTrue(result.succeeded());
        assertEquals(CubismJvm.GRAALVM, saved[0]);
    }

    @Test
    void graalVmDownloadUriUsesTheOfficialDownloadPage() {
        assertEquals("https://www.graalvm.org/downloads/", CubismJvmSettingsService.GRAALVM_DOWNLOAD_URI.toString());
    }

    @Test
    void pluginCatalogRefreshRunsOffTheEdt() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "plugins dialog requires a visible AWT display");
        final java.util.concurrent.CountDownLatch catalogCalled = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicReference<Thread> catalogThread =
                new java.util.concurrent.atomic.AtomicReference<>();
        final CorePluginManagement plugins = new CorePluginManagement() {
            @Override
            public java.util.List<PluginInfo> plugins() {
                catalogThread.set(Thread.currentThread());
                catalogCalled.countDown();
                return java.util.List.of();
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }
        };
        final CoreWindows windows = new CoreWindows(
                I18N,
                new RuntimeSettingsService() {
                    @Override
                    public RuntimeSettings read() {
                        return new RuntimeSettings(true, "DEBUG", 256, true, false, true, true, "ja", true);
                    }

                    @Override
                    public RuntimeSettings save(final RuntimeSettings value) {
                        return value;
                    }

                    @Override
                    public RuntimeSettingsService.DockCleanupResult cleanEmptyDocks() {
                        return new RuntimeSettingsService.DockCleanupResult("done");
                    }
                },
                java.util.List::of,
                plugins,
                RuntimeLogReader.unavailable(),
                dev.turboism.internal.core.KeybindingService.unavailable());
        try {
            windows.showPlugins();
            assertTrue(catalogCalled.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(
                    catalogThread.get().getName().contains("AWT-EventQueue"),
                    "plugins() enumerates plugin JARs and must not run on the EDT");
        } finally {
            windows.close();
        }
    }

    @Test
    void pluginManagementActionRowsBothAlignToTheRight() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final CoreWindows windows = new CoreWindows(
                    I18N,
                    RuntimeSettingsService.unavailable(),
                    java.util.List::of,
                    plugins(),
                    RuntimeLogReader.unavailable(),
                    dev.turboism.internal.core.KeybindingService.unavailable());
            try {
                final javax.swing.JDialog dialog = windows.createPluginsDialog();
                try {
                    final java.awt.Component checkUpdates = findByName(dialog, "plugins.updates.check");
                    final java.awt.FlowLayout acquireLayout =
                            (java.awt.FlowLayout) ((javax.swing.JPanel) checkUpdates.getParent()).getLayout();
                    assertEquals(java.awt.FlowLayout.RIGHT, acquireLayout.getAlignment());
                    org.junit.jupiter.api.Assertions.assertNull(
                            findByName(dialog, "plugins.pending.review"),
                            "the obsolete pending-changes header button must not be shown");
                } finally {
                    dialog.dispose();
                }
            } finally {
                windows.close();
            }
        });
    }

    private static java.awt.Component findByName(final java.awt.Component root, final String name) {
        if (name.equals(root.getName())) return root;
        if (root instanceof java.awt.Container container) {
            for (java.awt.Component child : container.getComponents()) {
                final java.awt.Component found = findByName(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test
    void pluginDetailsOpenOnlyForALeftButtonDoubleClick() {
        final javax.swing.JButton source = new javax.swing.JButton();
        assertTrue(CoreWindows.pluginDetailsDoubleClick(new java.awt.event.MouseEvent(
                source,
                java.awt.event.MouseEvent.MOUSE_CLICKED,
                0L,
                0,
                1,
                1,
                2,
                false,
                java.awt.event.MouseEvent.BUTTON1)));
        assertFalse(CoreWindows.pluginDetailsDoubleClick(new java.awt.event.MouseEvent(
                source,
                java.awt.event.MouseEvent.MOUSE_CLICKED,
                0L,
                0,
                1,
                1,
                2,
                false,
                java.awt.event.MouseEvent.BUTTON3)));
    }

    @Test
    void aboutHtmlShowsIdentityVersionTaglineAndProjectLinks() {
        final String html = CoreWindows.aboutHtml(I18N, "0.43.3");
        assertTrue(html.contains("0.43.3"));
        assertTrue(html.contains("href=\"https://www.turboism.dev\">Turboism</a>"));
        assertTrue(html.contains("For you, a bouquet"));
        assertTrue(html.contains("href=\"https://turboism.dev/download\">0.43.3</a>"));
        assertTrue(html.contains("href=\"https://github.com/turboism/Turboism/blob/main/LICENSE\">License</a>"));
        assertTrue(html.contains("href=\"https://github.com/turboism/Turboism/blob/main/EULA.md\">EULA</a>"));
        assertTrue(html.indexOf(">License</a>") < html.indexOf(">EULA</a>"));
        assertTrue(html.contains(">EULA</a> / <a href=\"https://turboism.dev/sponsor\">Support Me</a>"));
        assertFalse(html.contains(">Website</a>"));
        assertTrue(html.contains("</a> / <a href="));
        assertTrue(html.contains("text-align:center"));
        assertTrue(html.contains("<table width=\"360\""));
        assertFalse(html.contains("height=\"100%\""));
        assertFalse(html.contains("turboism-window-icon.png"));
        assertFalse(html.contains("<img"));
        assertFalse(html.contains("ifdian.net"));
        assertTrue(html.contains("href=\"https://thanks.turboism.dev\">For you, a bouquet</a>"));
        assertTrue(html.contains(".tagline a{color:#6495ED;}"));
        assertFalse(html.contains("Live2D Cubism Extension Framework"));
    }

    @Test
    void aboutLinksOnlyAdmitHttpAndHttpsUris() {
        assertTrue(CoreWindows.httpLinkAllowed(CoreWindows.ABOUT_HOMEPAGE));
        assertTrue(CoreWindows.httpLinkAllowed(CoreWindows.UPDATE_DOWNLOAD_PAGE));
        assertTrue(CoreWindows.httpLinkAllowed(CoreWindows.ABOUT_LICENSE));
        assertTrue(CoreWindows.httpLinkAllowed(CoreWindows.ABOUT_THANKS));
        assertTrue(CoreWindows.httpLinkAllowed(CoreWindows.ABOUT_EULA));
        assertFalse(CoreWindows.httpLinkAllowed("file:///tmp/turboism"));
        assertFalse(CoreWindows.httpLinkAllowed("javascript:alert(1)"));
        assertFalse(CoreWindows.httpLinkAllowed("not a uri"));
    }

    @Test
    void frameworkVersion_readsPackagedResource() {
        final String version = CoreWindows.frameworkVersion();
        assertTrue(version.matches("\\d+\\.\\d+\\.\\d+(?:-[A-Za-z0-9.-]+)?"), "framework version: " + version);
        assertTrue(CoreWindows.frameworkDisplayVersion().startsWith(version));
        assertEquals(System.getProperty("turboism.expectedFrameworkVersion"), version);
    }

    @Test
    void pluginMarketLinkUsesOfficialUrlAndAutoUpdateCheckBoxPersistsToggle() {
        assertEquals("https://turboism.dev/plugins", CoreWindows.PLUGIN_MARKET_PAGE);
        assertTrue(CoreWindows.httpLinkAllowed(CoreWindows.PLUGIN_MARKET_PAGE));
        final java.util.List<String> observed = new java.util.ArrayList<>();
        final boolean[] saved = {true};
        final CorePluginManagement management = new CorePluginManagementWithAutoUpdate(saved);
        final CoreWindows windows = new CoreWindows(
                I18N,
                new RuntimeSettingsService() {
                    @Override
                    public RuntimeSettings read() {
                        return new RuntimeSettings(false, "INFO", 100, false, false, false, false, "system", false);
                    }

                    @Override
                    public RuntimeSettings save(final RuntimeSettings value) {
                        return value;
                    }

                    @Override
                    public DockCleanupResult cleanEmptyDocks() {
                        return new DockCleanupResult("done");
                    }
                },
                java.util.List::of,
                management,
                RuntimeLogReader.unavailable(),
                dev.turboism.internal.core.KeybindingService.unavailable());
        CoreWindows.setTestUpdateUrlObserver(observed::add);
        try {
            assertTrue(windows.openPluginMarketPage());
            assertEquals(java.util.List.of("https://turboism.dev/plugins"), observed);

            final JCheckBox checkBox = windows.createPluginAutoUpdateCheckBox();
            assertTrue(checkBox.isSelected());
            assertTrue(checkBox.isEnabled());
            checkBox.setSelected(false);
            for (final java.awt.event.ActionListener listener : checkBox.getActionListeners()) {
                listener.actionPerformed(new java.awt.event.ActionEvent(checkBox, 0, "toggle"));
            }
            assertFalse(saved[0]);
        } finally {
            CoreWindows.clearTestUpdateUrlObserver();
            windows.close();
        }
    }

    /**
     * Closing must stop the log refresh timer on the calling thread. The dialog disposal is
     * posted to the host event queue, and that task never runs while the queue is wedged, exiting,
     * or absent — so a timer stopped only inside it keeps polling the log for the rest of the
     * session.
     */
    @Test
    void closeStopsTheLogRefreshTimerWhileTheHostEventQueueIsBusy() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing the log window requires a display");
        final CoreWindows windows = new CoreWindows(
                I18N,
                RuntimeSettingsService.unavailable(),
                java.util.List::of,
                plugins(),
                RuntimeLogReader.unavailable(),
                dev.turboism.internal.core.KeybindingService.unavailable());
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        try {
            javax.swing.SwingUtilities.invokeAndWait(windows::showLogs);
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            assertTrue(windows.refreshTimerRunning(), "showing the logs window schedules the one-second refresh");

            final java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
            javax.swing.SwingUtilities.invokeLater(() -> {
                held.countDown();
                try {
                    release.await(10, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(held.await(10, java.util.concurrent.TimeUnit.SECONDS), "the host event queue stayed idle");

            windows.close();

            assertFalse(
                    windows.refreshTimerRunning(),
                    "close must stop the log refresh timer without waiting for the queued disposal");
            assertTrue(windows.released(), "close must release the window set on the calling thread");
        } finally {
            release.countDown();
            windows.close();
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
        }
    }

    @Test
    void detailsShowExactSupportedFullAndPartialVersionsWithoutInventingMissingDeclarations() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final CoreWindows windows = new CoreWindows(
                    I18N,
                    RuntimeSettingsService.unavailable(),
                    java.util.List::of,
                    plugins(),
                    RuntimeLogReader.unavailable(),
                    dev.turboism.internal.core.KeybindingService.unavailable());
            final CorePluginManagement.PluginInfo plugin = new CorePluginManagement.PluginInfo(
                    "toy",
                    "Toy",
                    "1.0.0",
                    "Toy",
                    "ENABLED",
                    "ENABLED",
                    false,
                    Optional.empty(),
                    "development",
                    java.util.List.of());
            final CorePluginManagement.CubismCompatibility compatibility = new CorePluginManagement.CubismCompatibility(
                    java.util.List.of("5.0.00", "5.2.00"), Optional.of(java.util.List.of("5.2.00")));
            try {
                for (boolean declared : new boolean[] {true, false}) {
                    final CorePluginManagement.PluginDetails details = new CorePluginManagement.PluginDetails(
                            plugin,
                            "[0.67.0,1.0.0)",
                            java.util.List.of(),
                            "",
                            Optional.empty(),
                            java.util.List.of(),
                            java.util.List.of(),
                            java.util.List.of(),
                            true,
                            "swing",
                            java.util.List.of(),
                            java.util.List.of(),
                            "",
                            java.util.List.of(),
                            java.util.List.of(),
                            java.util.List.of(),
                            Optional.of("# README"),
                            false,
                            declared ? Optional.of(compatibility) : Optional.empty());
                    final javax.swing.JDialog dialog = windows.createPluginDetailsDialog(details);
                    try {
                        final java.util.List<String> labels = new java.util.ArrayList<>();
                        collectLabels(dialog, labels);
                        assertEquals(
                                declared ? "<html>5.0.00, 5.2.00</html>" : "<html>plugins.details.undeclared</html>",
                                labels.get(labels.indexOf("plugins.details.cubism-supported") + 1));
                        assertEquals(
                                declared ? "<html>5.2.00</html>" : "<html>plugins.details.undeclared</html>",
                                labels.get(labels.indexOf("plugins.details.cubism-full") + 1));
                        assertEquals(
                                declared ? "<html>5.0.00</html>" : "<html>plugins.details.undeclared</html>",
                                labels.get(labels.indexOf("plugins.details.cubism-partial") + 1));
                    } finally {
                        dialog.dispose();
                    }
                }
            } finally {
                windows.close();
            }
        });
    }

    private static void collectLabels(final java.awt.Component component, final java.util.List<String> labels) {
        if (component instanceof javax.swing.JLabel label) labels.add(label.getText());
        if (component instanceof java.awt.Container container) {
            for (java.awt.Component child : container.getComponents()) collectLabels(child, labels);
        }
    }

    private static final class CorePluginManagementWithAutoUpdate
            implements CorePluginManagement, dev.turboism.pluginmanagement.PluginAutoUpdateControl {
        private final boolean[] saved;

        private CorePluginManagementWithAutoUpdate(final boolean[] saved) {
            this.saved = saved;
        }

        @Override
        public java.util.List<PluginInfo> plugins() {
            return java.util.List.of();
        }

        @Override
        public OperationResult install() {
            return OperationResult.rejected("unavailable");
        }

        @Override
        public OperationResult uninstall(final String id) {
            return OperationResult.rejected("unavailable");
        }

        @Override
        public OperationResult setEnabled(final String id, final boolean enabled) {
            return OperationResult.rejected("unavailable");
        }

        @Override
        public boolean autoUpdateAvailable() {
            return true;
        }

        @Override
        public Snapshot pluginUpdateSnapshot() {
            return Snapshot.idle();
        }

        @Override
        public boolean automaticPluginUpdatesEnabled() {
            return saved[0];
        }

        @Override
        public dev.turboism.internal.core.CoreUpdateService.PreferenceSaveResult saveAutomaticPluginUpdatesEnabled(
                final boolean enabled) {
            saved[0] = enabled;
            return dev.turboism.internal.core.CoreUpdateService.PreferenceSaveResult.success();
        }

        @Override
        public void startPluginAutoUpdater() {}

        @Override
        public java.util.concurrent.CompletionStage<Snapshot> checkForPluginUpdates() {
            return CompletableFuture.completedFuture(Snapshot.idle());
        }

        @Override
        public dev.turboism.sdk.plugin.Registration subscribePluginUpdates(
                final java.util.function.Consumer<Snapshot> listener) {
            return () -> {};
        }

        @Override
        public void close() {}
    }

    private static CorePluginManagement plugins() {
        return new CorePluginManagement() {
            @Override
            public java.util.List<PluginInfo> plugins() {
                return java.util.List.of();
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }
        };
    }
}
