package dev.turboism.kernel.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.host.HostSession;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.test.Stubs;
import dev.turboism.test.plugin.FakePluginPaths;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Covers {@link CorePluginContext} composition through {@link PluginContextEnvironment} and
 * {@link CorePluginContext.Dependencies.Builder}: omitted optional services default to their
 * unavailable sentinels, explicitly supplied services are forwarded with established wrapping
 * semantics, and required constructor/builder arguments fail closed on {@code null}.
 */
class CorePluginContextConstructorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);

    /** The optional service slots an environment builder can install; nothing else may appear. */
    private static final Set<PluginService> OPTIONAL_SLOTS = Set.of(
            PluginService.LOCALIZATION,
            PluginService.TASKS,
            PluginService.STORAGE,
            PluginService.USER_FILES,
            PluginService.HOST_READS,
            PluginService.RUNTIME_SETTINGS,
            PluginService.FILE_CHOOSER_HISTORY);

    @Test
    void hostAccessEnvironmentBaselineDefaultsAllOptionalServices() throws Exception {
        try (Fixture fixture = new Fixture(TEMP)) {
            final CorePluginContext context = new CorePluginContext(
                    fixture.dependencies,
                    PluginContextEnvironment.builder(fixture.session).build());

            assertCoreInvariants(context, fixture.dependencies);
            assertOmittedServiceDefaults(context);
            assertOptionalAvailability(context, Set.of());
        }
    }

    @Test
    void environmentWithLocalizationForwardsItAndDefaultsTheRest() throws Exception {
        try (Fixture fixture = new Fixture(TEMP)) {
            final PluginLocalization localization = localization();
            final CorePluginContext context = new CorePluginContext(
                    fixture.dependencies,
                    PluginContextEnvironment.builder(fixture.session)
                            .localization(localization)
                            .build());

            assertCoreInvariants(context, fixture.dependencies);
            assertSame(localization, context.localization());
            assertSame(PluginTaskScheduler.unavailable(), context.tasks());
            assertFalse(context.tasks().isAvailable());
            assertSame(PluginStorage.unavailable(), context.storage());
            assertFalse(context.storage().isAvailable());
            assertSame(UserFileAccessService.unavailable(), context.userFiles());
            assertFalse(context.userFiles().isAvailable());
            assertSame(AsyncHostReadService.unavailable(), context.hostReads());
            assertFalse(context.hostReads().isAvailable());
            assertSame(
                    RuntimeSettingsService.unavailable(),
                    context.services().find(RuntimeSettingsService.class).orElse(RuntimeSettingsService.unavailable()));
            assertFalse(context.services()
                    .find(RuntimeSettingsService.class)
                    .orElse(RuntimeSettingsService.unavailable())
                    .isAvailable());
            assertSame(
                    FileChooserHistoryService.unavailable(),
                    context.services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable()));
            assertOptionalAvailability(context, Set.of(PluginService.LOCALIZATION));
        }
    }

    @Test
    void environmentWithLocalizationAndTasksForwardsExplicitServicesAndDefaultsTheRest() throws Exception {
        try (Fixture fixture = new Fixture(TEMP)) {
            final PluginLocalization localization = localization();
            final PluginTaskScheduler tasks = taskScheduler();
            final CorePluginContext context = new CorePluginContext(
                    fixture.dependencies,
                    PluginContextEnvironment.builder(fixture.session)
                            .localization(localization)
                            .taskScheduler(tasks)
                            .build());

            assertCoreInvariants(context, fixture.dependencies);
            assertSame(localization, context.localization());
            assertSame(tasks, context.tasks());
            assertSame(PluginStorage.unavailable(), context.storage());
            assertFalse(context.storage().isAvailable());
            assertSame(UserFileAccessService.unavailable(), context.userFiles());
            assertFalse(context.userFiles().isAvailable());
            assertSame(AsyncHostReadService.unavailable(), context.hostReads());
            assertFalse(context.hostReads().isAvailable());
            assertSame(
                    RuntimeSettingsService.unavailable(),
                    context.services().find(RuntimeSettingsService.class).orElse(RuntimeSettingsService.unavailable()));
            assertFalse(context.services()
                    .find(RuntimeSettingsService.class)
                    .orElse(RuntimeSettingsService.unavailable())
                    .isAvailable());
            assertSame(
                    FileChooserHistoryService.unavailable(),
                    context.services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable()));
            assertOptionalAvailability(context, Set.of(PluginService.LOCALIZATION, PluginService.TASKS));
        }
    }

    @Test
    void environmentWithStorageForwardsExplicitServicesAndDefaultsTheRest() throws Exception {
        try (Fixture fixture = new Fixture(TEMP)) {
            final PluginLocalization localization = localization();
            final PluginTaskScheduler tasks = taskScheduler();
            final PluginStorage storage = pluginStorage();
            final CorePluginContext context = new CorePluginContext(
                    fixture.dependencies,
                    PluginContextEnvironment.builder(fixture.session)
                            .localization(localization)
                            .taskScheduler(tasks)
                            .pluginStorage(storage)
                            .build());

            assertCoreInvariants(context, fixture.dependencies);
            assertSame(localization, context.localization());
            assertSame(tasks, context.tasks());
            assertSame(storage, context.storage());
            assertSame(UserFileAccessService.unavailable(), context.userFiles());
            assertFalse(context.userFiles().isAvailable());
            assertSame(AsyncHostReadService.unavailable(), context.hostReads());
            assertFalse(context.hostReads().isAvailable());
            assertSame(
                    RuntimeSettingsService.unavailable(),
                    context.services().find(RuntimeSettingsService.class).orElse(RuntimeSettingsService.unavailable()));
            assertFalse(context.services()
                    .find(RuntimeSettingsService.class)
                    .orElse(RuntimeSettingsService.unavailable())
                    .isAvailable());
            assertSame(
                    FileChooserHistoryService.unavailable(),
                    context.services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable()));
            assertOptionalAvailability(
                    context, Set.of(PluginService.LOCALIZATION, PluginService.TASKS, PluginService.STORAGE));
        }
    }

    @Test
    void environmentWithUserFilesForwardsExplicitServicesAndDefaultsTheRest() throws Exception {
        try (Fixture fixture = new Fixture(TEMP)) {
            final PluginLocalization localization = localization();
            final PluginTaskScheduler tasks = taskScheduler();
            final PluginStorage storage = pluginStorage();
            final UserFileAccessService userFiles = userFiles();
            final CorePluginContext context = new CorePluginContext(
                    fixture.dependencies,
                    PluginContextEnvironment.builder(fixture.session)
                            .localization(localization)
                            .taskScheduler(tasks)
                            .pluginStorage(storage)
                            .userFiles(userFiles)
                            .build());

            assertCoreInvariants(context, fixture.dependencies);
            assertSame(localization, context.localization());
            assertSame(tasks, context.tasks());
            assertSame(storage, context.storage());
            assertSame(userFiles, context.userFiles());
            assertSame(AsyncHostReadService.unavailable(), context.hostReads());
            assertFalse(context.hostReads().isAvailable());
            assertSame(
                    RuntimeSettingsService.unavailable(),
                    context.services().find(RuntimeSettingsService.class).orElse(RuntimeSettingsService.unavailable()));
            assertFalse(context.services()
                    .find(RuntimeSettingsService.class)
                    .orElse(RuntimeSettingsService.unavailable())
                    .isAvailable());
            assertSame(
                    FileChooserHistoryService.unavailable(),
                    context.services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable()));
            assertOptionalAvailability(
                    context,
                    Set.of(
                            PluginService.LOCALIZATION,
                            PluginService.TASKS,
                            PluginService.STORAGE,
                            PluginService.USER_FILES));
        }
    }

    @Test
    void environmentWithAllNullOptionalsMatchesTheBaseline() throws Exception {
        try (Fixture control = new Fixture(TEMP);
                Fixture underTest = new Fixture(TEMP)) {
            final CorePluginContext baseline = new CorePluginContext(
                    control.dependencies,
                    PluginContextEnvironment.builder(control.session).build());
            final CorePluginContext context = new CorePluginContext(
                    underTest.dependencies,
                    PluginContextEnvironment.builder(underTest.session)
                            .localization(null)
                            .taskScheduler(null)
                            .pluginStorage(null)
                            .userFiles(null)
                            .hostReads(null)
                            .runtimeSettings(null)
                            .fileChooserHistory(null)
                            .build());

            assertCoreInvariants(context, underTest.dependencies);
            assertOmittedServiceDefaults(context);
            assertEquals(baseline.services().installed(), context.services().installed());
            assertEquals(
                    baseline.cubismRead().activeProject(), context.cubismRead().activeProject());
        }
    }

    @Test
    void environmentAssemblesWithAllExplicitServices() throws Exception {
        try (Fixture five = new Fixture(TEMP);
                Fixture six = new Fixture(TEMP);
                Fixture seven = new Fixture(TEMP)) {
            final PluginLocalization localization = localization();
            final PluginTaskScheduler tasks = taskScheduler();
            final PluginStorage storage = pluginStorage();
            final UserFileAccessService userFiles = userFiles();
            final AsyncHostReadService hostReads = hostReads();

            final CorePluginContext baseServices = new CorePluginContext(
                    five.dependencies,
                    PluginContextEnvironment.builder(five.session)
                            .localization(localization)
                            .taskScheduler(tasks)
                            .pluginStorage(storage)
                            .userFiles(userFiles)
                            .hostReads(hostReads)
                            .build());
            assertCoreInvariants(baseServices, five.dependencies);
            assertSame(localization, baseServices.localization());
            assertSame(tasks, baseServices.tasks());
            assertSame(storage, baseServices.storage());
            assertSame(userFiles, baseServices.userFiles());
            assertSame(hostReads, baseServices.hostReads());
            assertSame(
                    RuntimeSettingsService.unavailable(),
                    baseServices
                            .services()
                            .find(RuntimeSettingsService.class)
                            .orElse(RuntimeSettingsService.unavailable()));
            assertSame(
                    FileChooserHistoryService.unavailable(),
                    baseServices
                            .services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable()));
            assertOptionalAvailability(
                    baseServices,
                    Set.of(
                            PluginService.LOCALIZATION,
                            PluginService.TASKS,
                            PluginService.STORAGE,
                            PluginService.USER_FILES,
                            PluginService.HOST_READS));

            final dev.turboism.sdk.runtime.RuntimeSettingsService settings = runtimeSettings();
            final CorePluginContext withSettings = new CorePluginContext(
                    six.dependencies,
                    PluginContextEnvironment.builder(six.session)
                            .localization(localization)
                            .taskScheduler(tasks)
                            .pluginStorage(storage)
                            .userFiles(userFiles)
                            .hostReads(hostReads)
                            .runtimeSettings(settings)
                            .build());
            assertSame(
                    settings,
                    withSettings
                            .services()
                            .find(RuntimeSettingsService.class)
                            .orElse(RuntimeSettingsService.unavailable()));
            assertOptionalAvailability(
                    withSettings,
                    Set.of(
                            PluginService.LOCALIZATION,
                            PluginService.TASKS,
                            PluginService.STORAGE,
                            PluginService.USER_FILES,
                            PluginService.HOST_READS,
                            PluginService.RUNTIME_SETTINGS));

            final FileChooserHistoryService history = fileChooserHistory();
            final CorePluginContext withHistory = new CorePluginContext(
                    seven.dependencies,
                    PluginContextEnvironment.builder(seven.session)
                            .localization(localization)
                            .taskScheduler(tasks)
                            .pluginStorage(storage)
                            .userFiles(userFiles)
                            .hostReads(hostReads)
                            .fileChooserHistory(history)
                            .build());
            assertNotSame(
                    history,
                    withHistory
                            .services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable()));
            assertThrows(
                    CubismEditorApiUnavailableException.class,
                    () -> withHistory
                            .services()
                            .find(FileChooserHistoryService.class)
                            .orElse(FileChooserHistoryService.unavailable())
                            .projectRecentDirectory());
            assertOptionalAvailability(
                    withHistory,
                    Set.of(
                            PluginService.LOCALIZATION,
                            PluginService.TASKS,
                            PluginService.STORAGE,
                            PluginService.USER_FILES,
                            PluginService.HOST_READS,
                            PluginService.FILE_CHOOSER_HISTORY));
        }
    }

    @Test
    void buildersAndConstructorsRejectNullRequiredArguments() throws Exception {
        try (Fixture fixture = new Fixture(TEMP)) {
            final CorePluginContext.Dependencies dependencies = fixture.dependencies;
            final PluginContextEnvironment environment =
                    PluginContextEnvironment.builder(fixture.session).build();

            assertThrows(
                    NullPointerException.class,
                    () -> PluginContextEnvironment.builder((RuntimeHostAdapterAccess) null));
            assertThrows(
                    NullPointerException.class,
                    () -> PluginContextEnvironment.builder((dev.turboism.adapter.RuntimeHostAdapters) null));
            assertThrows(NullPointerException.class, () -> new CorePluginContext(null));
            assertThrows(NullPointerException.class, () -> new CorePluginContext(null, environment));
            assertThrows(NullPointerException.class, () -> new CorePluginContext(dependencies, null));
            assertThrows(
                    NullPointerException.class,
                    () -> CorePluginContext.Dependencies.builder(
                            null,
                            logger(),
                            paths(TEMP),
                            uiScheduler(),
                            fixture.scheduler,
                            diagnostics(),
                            new DisposableScope()));
        }
    }

    private static void assertCoreInvariants(
            final CorePluginContext context, final CorePluginContext.Dependencies dependencies) {
        assertSame(dependencies.descriptor(), context.descriptor());
        assertSame(dependencies.paths(), context.paths());
        assertSame(dependencies.disposableScope(), context.disposableScope());
        assertEquals(dependencies.permissions(), context.permissions());
    }

    private static void assertOmittedServiceDefaults(final CorePluginContext context) {
        assertSame(PluginLocalization.unavailable(), context.localization());
        assertFalse(context.localization().isAvailable());
        assertSame(PluginTaskScheduler.unavailable(), context.tasks());
        assertFalse(context.tasks().isAvailable());
        assertSame(PluginStorage.unavailable(), context.storage());
        assertFalse(context.storage().isAvailable());
        assertSame(UserFileAccessService.unavailable(), context.userFiles());
        assertFalse(context.userFiles().isAvailable());
        assertSame(AsyncHostReadService.unavailable(), context.hostReads());
        assertFalse(context.hostReads().isAvailable());
        assertSame(
                RuntimeSettingsService.unavailable(),
                context.services().find(RuntimeSettingsService.class).orElse(RuntimeSettingsService.unavailable()));
        assertFalse(context.services()
                .find(RuntimeSettingsService.class)
                .orElse(RuntimeSettingsService.unavailable())
                .isAvailable());
        assertSame(
                FileChooserHistoryService.unavailable(),
                context.services()
                        .find(FileChooserHistoryService.class)
                        .orElse(FileChooserHistoryService.unavailable()));
    }

    private static void assertOptionalAvailability(
            final CorePluginContext context, final Set<PluginService> expectedPresent) {
        final Set<PluginService> available = context.services().installed();
        for (final PluginService slot : OPTIONAL_SLOTS) {
            assertEquals(
                    expectedPresent.contains(slot),
                    available.contains(slot),
                    "unexpected availability for optional slot " + slot);
        }
    }

    private static PluginLocalization localization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }

    private static PluginTaskScheduler taskScheduler() {
        return new PluginTaskScheduler() {
            @Override
            public TaskSubmission submit(final PluginTaskRequest request) {
                return null;
            }

            @Override
            public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
                return null;
            }
        };
    }

    private static PluginStorage pluginStorage() {
        return (PluginStorage) Proxy.newProxyInstance(
                PluginStorage.class.getClassLoader(),
                new Class<?>[] {PluginStorage.class},
                (proxy, method, arguments) -> null);
    }

    private static UserFileAccessService userFiles() {
        return (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (proxy, method, arguments) -> null);
    }

    private static AsyncHostReadService hostReads() {
        return request -> null;
    }

    private static dev.turboism.sdk.runtime.RuntimeSettingsService runtimeSettings() {
        return new dev.turboism.sdk.runtime.RuntimeSettingsService() {
            @Override
            public dev.turboism.sdk.runtime.RuntimeSettings read() {
                return null;
            }

            @Override
            public dev.turboism.sdk.runtime.RuntimeSettings save(
                    final dev.turboism.sdk.runtime.RuntimeSettings settings) {
                return null;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return null;
            }
        };
    }

    private static FileChooserHistoryService fileChooserHistory() {
        return new FileChooserHistoryService() {
            @Override
            public Optional<Path> projectRecentDirectory() {
                return Optional.empty();
            }

            @Override
            public Optional<Path> exportRecentDirectory() {
                return Optional.empty();
            }

            @Override
            public void setProjectRecentDirectory(final Path dir) {}

            @Override
            public void setExportRecentDirectory(final Path dir) {}

            @Override
            public boolean exportSeparationEnabled() {
                return false;
            }

            @Override
            public FileChooserHistoryService.Registration registerProvider(final Provider provider) {
                return () -> {};
            }
        };
    }

    private static CorePluginContext.Dependencies dependencies(final Path dataDir, final RuntimeScheduler scheduler) {
        return CorePluginContext.Dependencies.builder(
                        descriptor(),
                        logger(),
                        paths(dataDir),
                        uiScheduler(),
                        scheduler,
                        diagnostics(),
                        new DisposableScope())
                .hostSnapshotSource(emptyHostSnapshotSource())
                .cubismAuditSink(ignored -> {})
                .clock(CLOCK)
                .build();
    }

    private static PluginDescriptor descriptor() {
        return Stubs.descriptorBuilder("dev.turboism.test.ConstructorTest")
                .name("Constructor Test")
                .version("0.1.0")
                .entrypoints("dev.turboism.test.ConstructorTestPlugin")
                .license("Project License")
                .website("https://turboism.dev")
                .permissions(
                        Stubs.permissionRef("turboism.cubism.project.read", "application", "Constructor matrix test"))
                .i18n("META-INF/turboism/i18n/messages")
                .build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }

    private static PluginPaths paths(final Path dataDir) {
        return FakePluginPaths.of(dataDir, dataDir.resolve("state"), dataDir.resolve("cache"));
    }

    private static UiScheduler uiScheduler() {
        return FakeDirectUiScheduler.immediateOnly();
    }

    private static DiagnosticReport diagnostics() {
        return Stubs.diagnostics(CLOCK.instant());
    }

    private static HostSnapshotSource emptyHostSnapshotSource() {
        return RuntimeTestKit.emptyHostSnapshotSource();
    }

    private static final class Fixture implements AutoCloseable {
        private final HostSession session;
        private final RuntimeScheduler scheduler;
        private final CorePluginContext.Dependencies dependencies;

        private Fixture(final Path dataDir) {
            this.session = new HostSession(() -> Optional.empty());
            this.scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 4);
            this.dependencies = dependencies(dataDir, scheduler);
        }

        @Override
        public void close() throws Exception {
            dependencies.disposableScope().close();
            session.close();
            scheduler.shutdown();
        }
    }

    @TempDir
    static Path TEMP;
}
