package dev.turboism.shell.settings;

import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.settings.SettingsActionHandle;
import dev.turboism.sdk.ui.settings.SettingsActionProgress;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsDecisionAction;
import dev.turboism.sdk.ui.settings.SettingsLink;
import dev.turboism.sdk.ui.settings.SettingsTab;
import dev.turboism.shell.shared.GraalRuntimeFailureFormatter;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Consumer;

/** Core-owned declarative Cubism JVM selector rendered in the shared Performance tab. */
public final class CubismJvmSettingsContribution {
    static final String CONTRIBUTION_ID = "cubism-jvm";
    static final String PATH_CONTRIBUTION_ID = "cubism-graalvm-path";

    private CubismJvmSettingsContribution() {}

    /**
     * The tooltip key a rendered control declares, or empty when it has none.
     *
     * <p>Optimization rows answer from the catalogue, which holds the key they were rendered
     * with; only the JVM selector, the memory-profile rows and the notes are declared here,
     * because this contribution is the one that builds them.</p>
     *
     * @param contributionId the id of the rendered control, or its transport note
     * @return the tooltip key, or empty when the control has no tooltip
     */
    public static java.util.Optional<String> tooltipKey(final String contributionId) {
        if (contributionId == null) return java.util.Optional.empty();
        final java.util.Optional<OptimizationCatalog.UiRow> uiRow =
                OptimizationCatalog.uiRowByContributionId(contributionId);
        if (uiRow.isPresent()) {
            return uiRow.map(OptimizationCatalog.UiRow::tooltipKey);
        }
        final java.util.Optional<Optimization> optimization = OptimizationCatalog.byContributionId(contributionId);
        if (optimization.isPresent()) {
            return optimization.map(Optimization::tooltipKey).filter(key -> !key.isEmpty());
        }
        return java.util.Optional.ofNullable(
                switch (contributionId) {
                    case "cubism-disable-auto-backup" -> "settings.cubism-jvm.disable-auto-backup.tooltip";
                    case "cubism-gc" -> "settings.cubism-jvm.gc.tooltip";
                    case CONTRIBUTION_ID -> "settings.cubism-jvm.tooltip";
                    case "cubism-memory-profile" -> "settings.cubism-jvm.memory-profile.tooltip";
                    case OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID ->
                        OptimizationSettingsContribution.PRESET_TOOLTIP_KEY;
                    case "performance-recommendation" -> "settings.performance.recommendation.tooltip";
                    case "performance.section.editing" -> "settings.performance.section.editing.tooltip";
                    case "performance.section.rendering" -> "settings.performance.section.rendering.tooltip";
                    case "performance.section.assets" -> "settings.performance.section.assets.tooltip";
                    case "performance.section.jvm" -> "settings.performance.section.jvm.tooltip";
                    case "performance.section.legacy" -> "settings.performance.section.legacy.tooltip";
                    default -> null;
                });
    }

    /**
     * Creates the Cubism JVM path settings contribution.
     *
     * @param i18n the i18n
     * @param settings the settings
     * @return the result
     */
    public static SettingsContribution createPath(
            final PluginLocalization i18n, final CubismJvmSettingsService settings) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(settings, "settings");
        return new SettingsContribution(
                PATH_CONTRIBUTION_ID,
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(114),
                new SettingsControl.Text(
                        PATH_CONTRIBUTION_ID,
                        i18n.text("settings.cubism-jvm.graalvm-path"),
                        36,
                        SettingsBinding.of(settings::graalVmPath, settings::saveGraalVmPath, ""),
                        (current, proposed) -> settings.graalVmPathCompatible(proposed)
                                ? SettingsChangeDecision.allow()
                                : SettingsChangeDecision.rejected(
                                        i18n.text("settings.cubism-jvm.graalvm-path-invalid-title"),
                                        i18n.text("settings.cubism-jvm.graalvm-path-invalid"))));
    }

    /**
     * Creates the Cubism JVM settings contribution.
     *
     * @param i18n the i18n
     * @param settings the settings
     * @return the result
     */
    public static SettingsContribution create(final PluginLocalization i18n, final CubismJvmSettingsService settings) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(settings, "settings");
        return new SettingsContribution(
                CONTRIBUTION_ID,
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(113),
                new SettingsControl.Choice(
                        CONTRIBUTION_ID,
                        i18n.text("settings.cubism-jvm"),
                        List.of(
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.CubismJvm.BUNDLED.configValue(),
                                        i18n.text("settings.cubism-jvm.bundled")),
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.CubismJvm.GRAALVM.configValue(),
                                        i18n.text("settings.cubism-jvm.graalvm"))),
                        SettingsBinding.of(
                                () -> acceptedInitial(settings).configValue(),
                                value -> settings.save(CubismJvmSettingsService.CubismJvm.fromConfig(value)),
                                CubismJvmSettingsService.CubismJvm.BUNDLED.configValue()),
                        (current, proposed) -> {
                            if (!CubismJvmSettingsService.CubismJvm.GRAALVM
                                            .configValue()
                                            .equals(proposed)
                                    || settings.graalVmAvailable()) {
                                return SettingsChangeDecision.allow();
                            }
                            return SettingsChangeDecision.rejected(
                                    i18n.text("settings.cubism-jvm.graalvm-required-title"),
                                    i18n.format(
                                            "settings.cubism-jvm.graalvm-required-managed",
                                            CubismJvmSettingsService.MANAGED_GRAAL_VERSION,
                                            CubismJvmSettingsService.MANAGED_JAVA_VERSION),
                                    new SettingsDecisionAction(
                                            i18n.text("settings.cubism-jvm.graalvm-install"),
                                            () -> install(i18n, settings)),
                                    new SettingsLink(
                                            i18n.text("settings.cubism-jvm.graalvm-open-download"),
                                            CubismJvmSettingsService.GRAALVM_DOWNLOAD_URI,
                                            i18n.format(
                                                    "settings.cubism-jvm.graalvm-open-failed",
                                                    CubismJvmSettingsService.GRAALVM_DOWNLOAD_URI)));
                        }));
    }

    /**
     * Opt-in toggle in the Performance tab: when on, the session disables the
     * host's periodic auto-backup entirely (crash-recovery trades for no
     * mid-edit backup stalls). Like the other page controls, edits persist for
     * the next launch; session startup applies through the verified backup service.
     */
    /**
     * Creates the Cubism auto-backup disable settings contribution.
     *
     * @param i18n the i18n
     * @param settings the settings
     * @return the result
     */
    public static SettingsContribution createBackupDisable(
            final PluginLocalization i18n, final CubismJvmSettingsService settings) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(settings, "settings");
        return new SettingsContribution(
                "cubism-disable-auto-backup",
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(111),
                new SettingsControl.Toggle(
                        "cubism-disable-auto-backup",
                        i18n.text("settings.cubism-jvm.disable-auto-backup"),
                        SettingsBinding.of(
                                settings::reduceAutoBackup,
                                value -> {
                                    settings.saveReduceAutoBackup(value);
                                },
                                Boolean.FALSE)));
    }

    /**
     * Launch-time preference: selects the garbage collector for the next
     * managed Cubism start ({@code g1}, {@code zgc}, or {@code shenandoah}).
     * No live apply — the current JVM cannot change collectors mid-process.
     */
    /**
     * Creates the Cubism GC mode settings contribution.
     *
     * @param i18n the i18n
     * @param settings the settings
     * @return the result
     */
    public static SettingsContribution createGcMode(
            final PluginLocalization i18n, final CubismJvmSettingsService settings) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(settings, "settings");
        return new SettingsContribution(
                "cubism-gc",
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(112),
                new SettingsControl.Choice(
                        "cubism-gc",
                        i18n.text("settings.cubism-jvm.gc"),
                        List.of(
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.GcMode.G1.configValue(),
                                        i18n.text("settings.cubism-jvm.gc.g1")),
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.GcMode.ZGC.configValue(),
                                        i18n.text("settings.cubism-jvm.gc.zgc")),
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.GcMode.SHENANDOAH.configValue(),
                                        i18n.text("settings.cubism-jvm.gc.shenandoah"))),
                        SettingsBinding.of(
                                () -> settings.gcMode().configValue(),
                                value -> settings.saveGcMode(CubismJvmSettingsService.GcMode.fromConfig(value)),
                                CubismJvmSettingsService.GcMode.G1.configValue())));
    }

    /**
     * Launch-time preference: the managed launcher's memory tier for the next
     * Cubism start. {@code system} emits nothing so the official BAT keeps its
     * {@code -XX:MaxRAMPercentage=100} sizing; the capped tiers append
     * {@code -Xmx4g} (plus a shorter soft-reference LRU clock for the fast-soft
     * variant) to the managed JVM options. No live apply — the running JVM
     * cannot resize its heap. The tiers compose with the ZGC toggle; an
     * explicit {@code -Xmx} already present in the launch command wins over the
     * profile's heap limit.
     */
    /**
     * Creates the Cubism memory profile settings contribution.
     *
     * @param i18n the i18n
     * @param settings the settings
     * @return the result
     */
    public static SettingsContribution createMemoryProfile(
            final PluginLocalization i18n, final CubismJvmSettingsService settings) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(settings, "settings");
        return new SettingsContribution(
                "cubism-memory-profile",
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(115),
                new SettingsControl.Choice(
                        "cubism-memory-profile",
                        i18n.text("settings.cubism-jvm.memory-profile"),
                        List.of(
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.MemoryProfile.SYSTEM.configValue(),
                                        i18n.text("settings.cubism-jvm.memory-profile.system")),
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.MemoryProfile.BALANCED_4G.configValue(),
                                        i18n.text("settings.cubism-jvm.memory-profile.balanced4g")),
                                new SettingsControl.Option(
                                        CubismJvmSettingsService.MemoryProfile.BALANCED_4G_FAST_SOFT.configValue(),
                                        i18n.text("settings.cubism-jvm.memory-profile.balanced4g-fast-soft"))),
                        SettingsBinding.of(
                                () -> settings.memoryProfile().configValue(),
                                value -> settings.saveMemoryProfile(
                                        CubismJvmSettingsService.MemoryProfile.fromConfig(value)),
                                CubismJvmSettingsService.MemoryProfile.SYSTEM.configValue())));
    }

    /** Memory-profile semantics note under the selector; no binding, display only. */
    /**
     * Creates the Cubism memory profile note settings contribution.
     *
     * @param i18n the i18n
     * @return the result
     */
    public static SettingsContribution createMemoryProfileNote(final PluginLocalization i18n) {
        Objects.requireNonNull(i18n, "i18n");
        return new SettingsContribution(
                "cubism-memory-profile-note",
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(116),
                new SettingsControl.Note(
                        "cubism-memory-profile-note", i18n.text("settings.cubism-jvm.memory-profile-note")));
    }

    /**
     * The Performance-tab header note: the restart warning alone, with the recommended
     * combinations available as a tooltip so the line stays short.
     */
    /**
     * Creates the performance recommendation note settings contribution.
     *
     * @param i18n the i18n
     * @return the result
     */
    public static SettingsContribution createPerformanceRecommendationNote(final PluginLocalization i18n) {
        Objects.requireNonNull(i18n, "i18n");
        final String label = i18n.text("settings.performance.restart-note");
        return new SettingsContribution(
                "performance-recommendation",
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                OptionalInt.of(49),
                new SettingsControl.Note("performance-recommendation", label));
    }

    private static SettingsActionHandle install(
            final PluginLocalization i18n, final CubismJvmSettingsService settings) {
        final CubismJvmSettingsService.ManagedRuntimeOperation operation = settings.installManagedRuntime();
        return new SettingsActionHandle() {
            @Override
            public SettingsActionProgress progress() {
                final CubismJvmSettingsService.ManagedRuntimeStatus status = operation.status();
                return new SettingsActionProgress(
                        status.completedBytes(), status.totalBytes(), progressMessage(i18n, status));
            }

            @Override
            public Registration onProgress(final Consumer<SettingsActionProgress> listener) {
                Objects.requireNonNull(listener, "listener");
                final Runnable detach = operation.onStatus(status -> listener.accept(new SettingsActionProgress(
                        status.completedBytes(), status.totalBytes(), progressMessage(i18n, status))));
                return detach::run;
            }

            @Override
            public java.util.concurrent.CompletionStage<SettingsActionResult> completion() {
                return operation.completion().thenApply(status -> {
                    if (status.state() == CubismJvmSettingsService.ManagedRuntimeState.READY) {
                        settings.save(CubismJvmSettingsService.CubismJvm.GRAALVM);
                        return SettingsActionResult.succeeded(
                                i18n.text("settings.cubism-jvm.graalvm-install-success-title"),
                                i18n.format(
                                        "settings.cubism-jvm.graalvm-install-success",
                                        status.version(),
                                        status.javaVersion()));
                    }
                    if (status.state() == CubismJvmSettingsService.ManagedRuntimeState.CANCELLED) {
                        return SettingsActionResult.failed(
                                i18n.text("settings.cubism-jvm.graalvm-install-cancelled-title"),
                                i18n.text("settings.cubism-jvm.graalvm-install-cancelled"));
                    }
                    if (status.state() == CubismJvmSettingsService.ManagedRuntimeState.UNSUPPORTED) {
                        return SettingsActionResult.failed(
                                i18n.text("settings.cubism-jvm.graalvm-install-failed-title"),
                                i18n.text("settings.cubism-jvm.graalvm-install-unsupported"));
                    }
                    return SettingsActionResult.failed(
                            i18n.text("settings.cubism-jvm.graalvm-install-failed-title"),
                            GraalRuntimeFailureFormatter.format(i18n, status.code()));
                });
            }

            @Override
            public boolean cancel() {
                return operation.cancel();
            }
        };
    }

    private static String progressMessage(
            final PluginLocalization i18n, final CubismJvmSettingsService.ManagedRuntimeStatus status) {
        return switch (status.state()) {
            case INSTALLING ->
                status.totalBytes() > 0L && status.completedBytes() < status.totalBytes()
                        ? i18n.format(
                                "settings.cubism-jvm.graalvm-install-downloading",
                                mib(status.completedBytes()),
                                mib(status.totalBytes()))
                        : i18n.text("settings.cubism-jvm.graalvm-install-verifying");
            case READY -> i18n.text("settings.cubism-jvm.graalvm-install-ready");
            case CANCELLED -> i18n.text("settings.cubism-jvm.graalvm-install-cancelled");
            case FAILED -> GraalRuntimeFailureFormatter.format(i18n, status.code());
            case UNSUPPORTED -> i18n.text("settings.cubism-jvm.graalvm-install-unsupported");
            case ABSENT -> i18n.text("settings.cubism-jvm.graalvm-install-starting");
        };
    }

    private static long mib(final long bytes) {
        return (bytes + (1024L * 1024L - 1L)) / (1024L * 1024L);
    }

    /**
     * Handles accepted initial.
     *
     * @param settings the settings
     * @return the result
     */
    public static CubismJvmSettingsService.CubismJvm acceptedInitial(final CubismJvmSettingsService settings) {
        final CubismJvmSettingsService.CubismJvm saved = settings.read();
        return saved == CubismJvmSettingsService.CubismJvm.GRAALVM && !settings.graalVmAvailable()
                ? CubismJvmSettingsService.CubismJvm.BUNDLED
                : saved;
    }

    /**
     * Applies the opt-in auto-backup reduction through the verified {@code updateSettings} path.
     * Captures the host baseline on enable and restores it on disable.
     * @param context the context
     * @param logger the logger
     * @param reduce the reduce
     */
    public static void applyAutoBackupPreference(
            final dev.turboism.sdk.plugin.PluginContext context,
            final dev.turboism.sdk.plugin.PluginLogger logger,
            final boolean reduce) {
        try {
            final dev.turboism.sdk.cubism.backup.EditorAutoBackupService backup = context.services()
                    .find(dev.turboism.sdk.cubism.backup.EditorAutoBackupService.class)
                    .orElseGet(dev.turboism.sdk.cubism.backup.EditorAutoBackupService::unavailable);
            final dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings current = backup.settings();
            final java.nio.file.Path baselinePath = baselineFile(context);
            if (reduce) {
                if (saveBackupBaseline(baselinePath, current)) {
                    backup.updateSettings(new dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings(
                            false,
                            clamp(
                                    current.intervalMinutes(),
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MIN_INTERVAL_MINUTES,
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MAX_INTERVAL_MINUTES),
                            clamp(
                                    current.maxMB(),
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MIN_MAX_MB,
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MAX_MAX_MB),
                            current.backupDirDisplay()));
                    logger.info("auto-backup reduced for this session (opt-in)");
                }
            } else {
                final java.util.Properties baseline = readBackupBaseline(baselinePath);
                if (baseline != null) {
                    backup.updateSettings(new dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings(
                            Boolean.parseBoolean(baseline.getProperty("enabled", "true")),
                            clamp(
                                    Integer.parseInt(baseline.getProperty("intervalMinutes", "5")),
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MIN_INTERVAL_MINUTES,
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MAX_INTERVAL_MINUTES),
                            clamp(
                                    Integer.parseInt(baseline.getProperty("maxMB", "50")),
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MIN_MAX_MB,
                                    dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings.MAX_MAX_MB),
                            java.util.Optional.ofNullable(baseline.getProperty("backupDir"))));
                    java.nio.file.Files.deleteIfExists(baselinePath);
                    logger.info("auto-backup baseline restored");
                }
            }
            dev.turboism.config.NativeOptimizationDiagnostics.observed(
                    dev.turboism.config.PerformanceSettingsConfig.Field.REDUCE_AUTO_BACKUP,
                    "hostAutoBackupEnabled=" + backup.settings().enabled());
        } catch (Exception failure) {
            dev.turboism.config.NativeOptimizationDiagnostics.observed(
                    dev.turboism.config.PerformanceSettingsConfig.Field.REDUCE_AUTO_BACKUP,
                    "failed: " + failure.getClass().getSimpleName());
            logger.warn("auto-backup preference apply failed: " + failure);
        }
    }

    private static java.nio.file.Path baselineFile(final dev.turboism.sdk.plugin.PluginContext context) {
        return context.paths().stateDir().resolve("auto-backup-baseline.properties");
    }

    private static int clamp(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean saveBackupBaseline(
            final java.nio.file.Path file, final dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings current)
            throws java.io.IOException {
        if (java.nio.file.Files.exists(file)) {
            return true;
        }
        final java.util.Properties props = new java.util.Properties();
        props.setProperty("enabled", Boolean.toString(current.enabled()));
        props.setProperty("intervalMinutes", Integer.toString(current.intervalMinutes()));
        props.setProperty("maxMB", Integer.toString(current.maxMB()));
        current.backupDirDisplay().ifPresent(dir -> props.setProperty("backupDir", dir));
        java.nio.file.Files.createDirectories(file.getParent());
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        props.store(out, "host auto-backup settings before Turboism opt-in reduction");
        dev.turboism.update.UpdateFileSupport.writeAtomic(file, new java.io.ByteArrayInputStream(out.toByteArray()));
        return true;
    }

    private static java.util.Properties readBackupBaseline(final java.nio.file.Path file) throws java.io.IOException {
        if (!java.nio.file.Files.exists(file)) {
            return null;
        }
        final java.util.Properties props = new java.util.Properties();
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
            props.load(in);
        }
        return props;
    }
}
