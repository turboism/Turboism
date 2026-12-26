package dev.turboism.validation.startup;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.runtime.ingress.HostRuntimeIngress;
import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.home.LegacyHomeMigration;
import dev.turboism.home.TurboismHomeLayout;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.kernel.KernelLog;
import dev.turboism.kernel.LocalPluginRuntime;
import dev.turboism.kernel.report.KernelReportWriter;
import dev.turboism.pluginmanagement.PendingPluginOperations;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Headless cold-start benchmark harness for {@code kernel-runtime-startup-time}.
 *
 * <p>Supports two modes:
 * <ul>
 *   <li>{@code --build-fixtures <outputDir> <pluginCount>}: builds deterministic synthetic
 *       {@code TurboismPlugin} JARs once outside the timed loop.</li>
 *   <li>{@code --run <homeDir> <expectedPlugins>}: executes one headless kernel runtime and
 *       plugin-loading initialization cycle in a fresh JVM and prints a single JSON line with
 *       total and per-phase millisecond latencies.</li>
 * </ul>
 */
public final class KernelRuntimeStartupBench {

    private static final double NANOS_PER_MILLI = 1_000_000.0;

    private KernelRuntimeStartupBench() {}

    /**
     * Entrypoint invoked by {@code run-startup-bench.py}.
     *
     * @param args CLI arguments ({@code --build-fixtures} or {@code --run})
     * @throws Exception when fixture compilation or headless startup fails
     */
    public static void main(final String[] args) throws Exception {
        if (args.length != 3) {
            throw new IllegalArgumentException(
                    "Usage: --build-fixtures <dir> <count> | --run <home> <expectedPlugins>");
        }
        final String mode = args[0];
        if ("--build-fixtures".equals(mode)) {
            buildFixtures(Path.of(args[1]).toAbsolutePath().normalize(), Integer.parseInt(args[2]));
            return;
        }
        if ("--run".equals(mode)) {
            runSingleColdStart(Path.of(args[1]).toAbsolutePath().normalize(), Integer.parseInt(args[2]));
            return;
        }
        throw new IllegalArgumentException("Unknown mode: " + mode);
    }

    private static void runSingleColdStart(final Path requestedHome, final int expectedPlugins) throws Exception {
        final long totalStart = System.nanoTime();

        // Phase 1: Home layout, legacy migration, pending plugin ops, session log, and config read.
        final TurboismHomeLayout layout = TurboismHomeLayout.create(requestedHome);
        final Path home = layout.home();
        LegacyHomeMigration.migrate(home);
        new PendingPluginOperations(home).apply();

        final KernelLog log = new KernelLog(layout.runtimeLogsDir().resolve("turboism.log"));
        final var runtimeConfig = new RuntimeConfigRepository(home, ignored -> {}).read();
        log.setMinimumLevel(runtimeConfig.path("logLevel").asText("INFO"));
        final long afterHomeAndConfig = System.nanoTime();

        // Phase 2: Core runtime services (scheduler, host session, ingress, headless plugin runtime, report writer).
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(5_000L, 1, 64, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final HostRuntimeIngress ingress = new HostRuntimeIngress();
        final LocalPluginRuntime plugins = new LocalPluginRuntime(
                home,
                scheduler,
                host.adapterAccess(),
                log,
                (dev.turboism.internal.core.ShellAdmission) null);
        new KernelReportWriter(layout.runtimeStateDir(), ignored -> {});
        final long afterRuntimeServices = System.nanoTime();

        // Phase 3: Real plugin discovery, manifest verification, classloader creation, and init().
        final LocalPluginRuntime.LoadReport loadReport;
        final long afterPluginLoad;
        try {
            loadReport = plugins.loadAll();
            afterPluginLoad = System.nanoTime();
        } finally {
            plugins.close();
            ingress.close();
            host.close();
            scheduler.shutdown();
            log.close();
        }
        final long afterShutdown = System.nanoTime();

        final int loadedPlugins = loadReport.loaded().size();
        final int failedPlugins = loadReport.failures().size();
        if (failedPlugins != 0) {
            throw new IllegalStateException("Headless startup benchmark recorded plugin failures: " + loadReport.failures());
        }
        if (loadedPlugins != expectedPlugins) {
            throw new IllegalStateException(
                    "Expected " + expectedPlugins + " loaded plugins, observed " + loadedPlugins);
        }

        final double homeAndConfigMs = nanosToMillis(afterHomeAndConfig - totalStart);
        final double runtimeServicesMs = nanosToMillis(afterRuntimeServices - afterHomeAndConfig);
        final double pluginLoadMs = nanosToMillis(afterPluginLoad - afterRuntimeServices);
        final double totalInitMs = nanosToMillis(afterPluginLoad - totalStart);
        final double shutdownMs = nanosToMillis(afterShutdown - afterPluginLoad);

        System.out.printf(
                Locale.ROOT,
                "{\"totalInitMs\":%.3f,\"homeAndConfigMs\":%.3f,\"runtimeServicesMs\":%.3f,"
                        + "\"pluginLoadMs\":%.3f,\"shutdownMs\":%.3f,\"loadedPlugins\":%d,\"failedPlugins\":%d}%n",
                totalInitMs,
                homeAndConfigMs,
                runtimeServicesMs,
                pluginLoadMs,
                shutdownMs,
                loadedPlugins,
                failedPlugins);
    }

    private static void buildFixtures(final Path outputDir, final int count) throws Exception {
        if (count < 0) {
            throw new IllegalArgumentException("pluginCount must be non-negative");
        }
        Files.createDirectories(outputDir);
        if (count == 0) {
            return;
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("JDK JavaCompiler is unavailable");
        }
        final String apiRange = "[" + FrameworkBuildInfo.current().apiVersion() + ",)";
        final Path workRoot = Files.createTempDirectory("kernel-startup-fixtures-");
        try {
            for (int index = 0; index < count; index++) {
                final String pluginId = String.format(Locale.ROOT, "dev.turboism.bench.startup%02d", index);
                final String className = String.format(Locale.ROOT, "StartupFixturePlugin%02d", index);
                final Path pluginWork = workRoot.resolve("p" + index);
                final Path source = pluginWork.resolve("src/dev/turboism/bench/" + className + ".java");
                final Path classes = pluginWork.resolve("classes");
                Files.createDirectories(source.getParent());
                Files.createDirectories(classes);
                Files.writeString(
                        source,
                        """
                        package dev.turboism.bench;
                        import dev.turboism.sdk.plugin.PluginContext;
                        import dev.turboism.sdk.plugin.TurboismPlugin;
                        public final class %s implements TurboismPlugin {
                            @Override
                            public void init(final PluginContext context) {
                                context.logger().debug("startup-fixture-initialized");
                            }
                        }
                        """.formatted(className),
                        StandardCharsets.UTF_8);
                final int exit = compiler.run(
                        null,
                        null,
                        null,
                        "-classpath",
                        System.getProperty("java.class.path"),
                        "-d",
                        classes.toString(),
                        source.toString());
                if (exit != 0) {
                    throw new IllegalStateException("Failed to compile startup fixture plugin " + pluginId);
                }
                final Path jarPath = outputDir.resolve(String.format(Locale.ROOT, "startup-fixture-%02d.jar", index));
                try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(jarPath));
                        Stream<Path> walk = Files.walk(classes)) {
                    for (final Path file : walk.filter(Files::isRegularFile)
                            .sorted(Comparator.naturalOrder())
                            .toList()) {
                        final String entryName = classes.relativize(file).toString().replace('\\', '/');
                        writeEntry(jar, entryName, Files.readAllBytes(file));
                    }
                    final String descriptor = """
                            {"format":"turboism.plugin.meta","schemaVersion":2,"id":"%s",
                            "name":"%s","version":"0.1.0","description":"Headless startup benchmark fixture",
                            "entrypoints":["dev.turboism.bench.%s"],"turboismApi":"%s",
                            "authors":[{"name":"Turboism Bench"}],"license":"MIT","website":"%s",
                            "resources":[],"i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
                            "dependencies":[],"permissions":[],"capabilities":[],
                            "environment":{"requiresCubism":false,"ui":"none"}}
                            """.formatted(pluginId, className, className, apiRange, TurboismEndpoints.SITE_ORIGIN);
                    writeEntry(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
                    writeEntry(jar, "META-INF/turboism/i18n/messages.properties", new byte[0]);
                }
            }
        } finally {
            deleteRecursively(workRoot);
        }
    }

    private static void writeEntry(final JarOutputStream jar, final String name, final byte[] bytes) throws Exception {
        jar.putNextEntry(new JarEntry(name));
        jar.write(bytes);
        jar.closeEntry();
    }

    private static void deleteRecursively(final Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (final Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static double nanosToMillis(final long nanos) {
        return Math.max(0L, nanos) / NANOS_PER_MILLI;
    }
}
