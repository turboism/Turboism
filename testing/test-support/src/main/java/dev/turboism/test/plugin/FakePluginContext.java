package dev.turboism.test.plugin;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.config.InMemoryConfigRegistry;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.menu.RecordingMenuRegistry;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.test.ui.RecordingContextMenuRegistry;
import dev.turboism.test.ui.RecordingUiHost;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Highly configurable, builder-style fake {@link PluginContext} for plugin tests.
 */
public class FakePluginContext implements PluginContext {

    private final PluginDescriptor descriptor;
    private final PluginLogger logger;
    private final PluginPaths paths;
    private final PluginLocalization localization;
    private final PluginTaskScheduler tasks;
    private final AsyncHostReadService hostReads;
    private final PluginStorage storage;
    private final ScriptService scripts;
    private final UserFileAccessService userFiles;
    private final CubismFacade cubism;
    private final SelectionQueryService selectionQuery;
    private final ModelHierarchyQueryService modelHierarchyQuery;
    private final CubismReadCapabilityService cubismRead;
    private final ModelObjectService modelObjects;
    private final List<PluginPermission> permissions;
    private final EventBus eventBus;
    private final ActionRegistry actions;
    private final MenuRegistry menus;
    private final PluginConfigRegistry config;
    private final UiScheduler uiScheduler;
    private final DiagnosticReport diagnostics;
    private final DisposableScope disposableScope;
    private final PluginServiceDirectory services;
    private final RecordingUiHost uiHost;
    private final RecordingContextMenuRegistry contextMenu;

    /**
     * Constructs a fake plugin context from the supplied builder configuration.
     *
     * @param builder builder supplying optional test doubles and overrides
     */
    protected FakePluginContext(final Builder builder) {
        this.descriptor =
                builder.descriptor != null ? builder.descriptor : FakePluginDescriptor.testDescriptor("test-plugin");
        this.logger = builder.logger != null ? builder.logger : new RecordingPluginLogger();
        this.paths = builder.paths;
        this.localization = builder.localization != null ? builder.localization : PluginLocalization.unavailable();
        this.tasks = builder.tasks != null ? builder.tasks : PluginTaskScheduler.unavailable();
        this.hostReads = builder.hostReads != null ? builder.hostReads : AsyncHostReadService.unavailable();
        this.storage = builder.storage != null ? builder.storage : new InMemoryPluginStorage();
        this.scripts = builder.scripts != null ? builder.scripts : ScriptService.unavailable();
        this.userFiles = builder.userFiles != null ? builder.userFiles : UserFileAccessService.unavailable();
        this.cubism = builder.cubism;
        this.selectionQuery =
                builder.selectionQuery != null ? builder.selectionQuery : SelectionQueryService.unavailable();
        this.modelHierarchyQuery = builder.modelHierarchyQuery != null
                ? builder.modelHierarchyQuery
                : ModelHierarchyQueryService.unavailable();
        this.cubismRead = builder.cubismRead != null ? builder.cubismRead : CubismReadCapabilityService.unavailable();
        this.modelObjects = builder.modelObjects != null ? builder.modelObjects : ModelObjectService.unavailable();
        this.permissions = builder.permissions != null ? List.copyOf(builder.permissions) : List.of();
        this.eventBus = builder.eventBus != null ? builder.eventBus : new RecordingEventBus();
        this.actions = builder.actions != null ? builder.actions : new RecordingActionRegistry();
        this.menus = builder.menus != null ? builder.menus : new RecordingMenuRegistry();
        this.config = builder.config != null ? builder.config : new InMemoryConfigRegistry();
        this.uiScheduler = builder.uiScheduler != null ? builder.uiScheduler : new FakeDirectUiScheduler();
        this.diagnostics = builder.diagnostics != null ? builder.diagnostics : defaultDiagnostics();
        this.disposableScope = builder.disposableScope != null ? builder.disposableScope : new DisposableScope();
        this.uiHost = builder.uiHost;
        this.contextMenu = builder.contextMenu;

        final PluginServices.Builder serviceBuilder = PluginServices.builder();
        if (this.uiHost != null) {
            serviceBuilder.install(UiHostCapabilityService.class, this.uiHost);
        }
        if (this.contextMenu != null) {
            serviceBuilder.install(ContextMenuRegistry.class, this.contextMenu);
        }
        builder.customServices.forEach((type, supplier) -> installCustomService(serviceBuilder, type, supplier));
        serviceBuilder.fallback(PluginServices.of(this));
        this.services = serviceBuilder.build();
    }

    @SuppressWarnings("unchecked")
    private static <T> void installCustomService(
            final PluginServices.Builder serviceBuilder, final Class<?> type, final Supplier<?> supplier) {
        serviceBuilder.supply((Class<T>) type, (Supplier<T>) supplier);
    }

    /** Creates a fake plugin context with default recording and unavailable test doubles. */
    public FakePluginContext() {
        this(builder());
    }

    /**
     * Starts a fluent builder for configuring a {@link FakePluginContext}.
     *
     * @return new context builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Creates a default {@link FakePluginContext} instance.
     *
     * @return new default fake plugin context
     */
    public static FakePluginContext create() {
        return new FakePluginContext();
    }

    /**
     * Returns a pass-through localization bound to {@link Locale#ROOT}.
     *
     * @return pass-through plugin localization
     */
    public static PluginLocalization passThroughLocalization() {
        return passThroughLocalization(Locale.ROOT);
    }

    /**
     * Returns a localization that echoes every key, resolves every key and reports {@code locale}.
     *
     * @param locale locale reported by the localization
     * @return pass-through plugin localization
     */
    public static PluginLocalization passThroughLocalization(final Locale locale) {
        Objects.requireNonNull(locale, "locale");
        return new PassThroughLocalization(locale);
    }

    private record PassThroughLocalization(Locale locale) implements PluginLocalization {

        @Override
        public String text(final String key) {
            return key;
        }

        @Override
        public String format(final String key, final Object... arguments) {
            if (arguments == null || arguments.length == 0) {
                return key;
            }
            return key + " " + Arrays.toString(arguments);
        }

        @Override
        public boolean contains(final String key) {
            return true;
        }
    }

    private static DiagnosticReport defaultDiagnostics() {
        return new DiagnosticReport() {
            @Override
            public Instant createdAt() {
                return Instant.now();
            }

            @Override
            public List<Problem> problems() {
                return List.of();
            }
        };
    }

    @Override
    public PluginDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public PluginLogger logger() {
        return logger;
    }

    @Override
    public PluginPaths paths() {
        return paths;
    }

    @Override
    public PluginLocalization localization() {
        return localization;
    }

    @Override
    public PluginTaskScheduler tasks() {
        return tasks;
    }

    @Override
    public AsyncHostReadService hostReads() {
        return hostReads;
    }

    @Override
    public PluginStorage storage() {
        return storage;
    }

    @Override
    public ScriptService scripts() {
        return scripts;
    }

    @Override
    public UserFileAccessService userFiles() {
        return userFiles;
    }

    @Override
    public CubismFacade cubism() {
        return cubism;
    }

    @Override
    public SelectionQueryService selectionQuery() {
        return selectionQuery;
    }

    @Override
    public ModelHierarchyQueryService modelHierarchyQuery() {
        return modelHierarchyQuery;
    }

    @Override
    public CubismReadCapabilityService cubismRead() {
        return cubismRead;
    }

    @Override
    public ModelObjectService modelObjects() {
        return modelObjects;
    }

    @Override
    public List<PluginPermission> permissions() {
        return permissions;
    }

    @Override
    public PluginServiceDirectory services() {
        return services;
    }

    @Override
    public EventBus eventBus() {
        return eventBus;
    }

    @Override
    public ActionRegistry actions() {
        return actions;
    }

    @Override
    public MenuRegistry menus() {
        return menus;
    }

    @Override
    public PluginConfigRegistry config() {
        return config;
    }

    @Override
    public UiScheduler uiScheduler() {
        return uiScheduler;
    }

    @Override
    public DiagnosticReport diagnostics() {
        return diagnostics;
    }

    @Override
    public DisposableScope disposableScope() {
        return disposableScope;
    }

    /**
     * Returns the configured {@link RecordingUiHost}, or {@code null} when unset.
     *
     * @return recording UI host test double, or {@code null}
     */
    public RecordingUiHost uiHost() {
        return uiHost;
    }

    /**
     * Returns the configured {@link RecordingContextMenuRegistry}, or {@code null} when unset.
     *
     * @return recording context menu registry, or {@code null}
     */
    public RecordingContextMenuRegistry contextMenu() {
        return contextMenu;
    }

    /**
     * Returns the underlying {@link RecordingActionRegistry} if one is installed.
     *
     * @return recording action registry, or {@code null} if a custom implementation was supplied
     */
    public RecordingActionRegistry actionRegistry() {
        return actions instanceof RecordingActionRegistry recording ? recording : null;
    }

    /**
     * Returns the underlying {@link InMemoryPluginStorage} if one is installed.
     *
     * @return in-memory plugin storage, or {@code null} if a custom implementation was supplied
     */
    public InMemoryPluginStorage storageFake() {
        return storage instanceof InMemoryPluginStorage inMemory ? inMemory : null;
    }

    /**
     * Returns the underlying {@link InMemoryConfigRegistry} if one is installed.
     *
     * @return in-memory config registry, or {@code null} if a custom implementation was supplied
     */
    public InMemoryConfigRegistry configRegistry() {
        return config instanceof InMemoryConfigRegistry inMemory ? inMemory : null;
    }

    /**
     * Returns the underlying {@link RecordingEventBus} if one is installed.
     *
     * @return recording event bus, or {@code null} if a custom implementation was supplied
     */
    public RecordingEventBus eventBusFake() {
        return eventBus instanceof RecordingEventBus recording ? recording : null;
    }

    /**
     * Returns the underlying {@link RecordingPluginLogger} if one is installed.
     *
     * @return recording plugin logger, or {@code null} if a custom implementation was supplied
     */
    public RecordingPluginLogger loggerFake() {
        return logger instanceof RecordingPluginLogger recording ? recording : null;
    }

    /**
     * Looks up an optional service from this context's service directory.
     *
     * @param <T> requested service type
     * @param serviceType service interface or class token
     * @return optional matching service instance
     */
    public <T> Optional<T> findService(final Class<T> serviceType) {
        return services.find(serviceType);
    }

    /**
     * Resolves a required service from this context's service directory.
     *
     * @param <T> requested service type
     * @param serviceType service interface or class token
     * @return matching service instance
     */
    public <T> T requireService(final Class<T> serviceType) {
        return services.require(serviceType);
    }

    /** Fluent builder for constructing a {@link FakePluginContext}. */
    public static class Builder {
        private PluginDescriptor descriptor;
        private PluginLogger logger;
        private PluginPaths paths;
        private PluginLocalization localization;
        private PluginTaskScheduler tasks;
        private AsyncHostReadService hostReads;
        private PluginStorage storage;
        private ScriptService scripts;
        private UserFileAccessService userFiles;
        private CubismFacade cubism;
        private SelectionQueryService selectionQuery;
        private ModelHierarchyQueryService modelHierarchyQuery;
        private CubismReadCapabilityService cubismRead;
        private ModelObjectService modelObjects;
        private List<PluginPermission> permissions;
        private EventBus eventBus;
        private ActionRegistry actions;
        private MenuRegistry menus;
        private PluginConfigRegistry config;
        private UiScheduler uiScheduler;
        private DiagnosticReport diagnostics;
        private DisposableScope disposableScope;
        private RecordingUiHost uiHost;
        private RecordingContextMenuRegistry contextMenu;
        private final Map<Class<?>, Supplier<?>> customServices = new LinkedHashMap<>();

        /** Creates an empty builder with default test double fallbacks. */
        protected Builder() {}

        /**
         * Sets the plugin descriptor.
         *
         * @param descriptor plugin descriptor to expose
         * @return this builder
         */
        public Builder descriptor(final PluginDescriptor descriptor) {
            this.descriptor = descriptor;
            return this;
        }

        /**
         * Sets the plugin logger.
         *
         * @param logger plugin logger to expose
         * @return this builder
         */
        public Builder logger(final PluginLogger logger) {
            this.logger = logger;
            return this;
        }

        /**
         * Sets the plugin paths.
         *
         * @param paths plugin paths to expose
         * @return this builder
         */
        public Builder paths(final PluginPaths paths) {
            this.paths = paths;
            return this;
        }

        /**
         * Sets the plugin localization.
         *
         * @param localization localization service to expose
         * @return this builder
         */
        public Builder localization(final PluginLocalization localization) {
            this.localization = localization;
            return this;
        }

        /**
         * Sets the plugin task scheduler.
         *
         * @param tasks task scheduler to expose
         * @return this builder
         */
        public Builder tasks(final PluginTaskScheduler tasks) {
            this.tasks = tasks;
            return this;
        }

        /**
         * Sets the asynchronous host read service.
         *
         * @param hostReads host read service to expose
         * @return this builder
         */
        public Builder hostReads(final AsyncHostReadService hostReads) {
            this.hostReads = hostReads;
            return this;
        }

        /**
         * Sets the plugin storage implementation.
         *
         * @param storage plugin storage to expose
         * @return this builder
         */
        public Builder storage(final PluginStorage storage) {
            this.storage = storage;
            return this;
        }

        /**
         * Sets the script service.
         *
         * @param scripts script service to expose
         * @return this builder
         */
        public Builder scripts(final ScriptService scripts) {
            this.scripts = scripts;
            return this;
        }

        /**
         * Sets the user file access service.
         *
         * @param userFiles user file access service to expose
         * @return this builder
         */
        public Builder userFiles(final UserFileAccessService userFiles) {
            this.userFiles = userFiles;
            return this;
        }

        /**
         * Sets the Cubism facade.
         *
         * @param cubism Cubism facade to expose
         * @return this builder
         */
        public Builder cubism(final CubismFacade cubism) {
            this.cubism = cubism;
            return this;
        }

        /**
         * Sets the selection query service.
         *
         * @param selectionQuery selection query service to expose
         * @return this builder
         */
        public Builder selectionQuery(final SelectionQueryService selectionQuery) {
            this.selectionQuery = selectionQuery;
            return this;
        }

        /**
         * Sets the model hierarchy query service.
         *
         * @param modelHierarchyQuery model hierarchy query service to expose
         * @return this builder
         */
        public Builder modelHierarchyQuery(final ModelHierarchyQueryService modelHierarchyQuery) {
            this.modelHierarchyQuery = modelHierarchyQuery;
            return this;
        }

        /**
         * Sets the Cubism read capability service.
         *
         * @param cubismRead Cubism read capability service to expose
         * @return this builder
         */
        public Builder cubismRead(final CubismReadCapabilityService cubismRead) {
            this.cubismRead = cubismRead;
            return this;
        }

        /**
         * Sets the model object service.
         *
         * @param modelObjects model object service to expose
         * @return this builder
         */
        public Builder modelObjects(final ModelObjectService modelObjects) {
            this.modelObjects = modelObjects;
            return this;
        }

        /**
         * Sets the granted plugin permissions.
         *
         * @param permissions list of granted permissions
         * @return this builder
         */
        public Builder permissions(final List<PluginPermission> permissions) {
            this.permissions = permissions;
            return this;
        }

        /**
         * Sets the event bus.
         *
         * @param eventBus event bus to expose
         * @return this builder
         */
        public Builder eventBus(final EventBus eventBus) {
            this.eventBus = eventBus;
            return this;
        }

        /**
         * Sets the action registry.
         *
         * @param actions action registry to expose
         * @return this builder
         */
        public Builder actions(final ActionRegistry actions) {
            this.actions = actions;
            return this;
        }

        /**
         * Sets the menu registry.
         *
         * @param menus menu registry to expose
         * @return this builder
         */
        public Builder menus(final MenuRegistry menus) {
            this.menus = menus;
            return this;
        }

        /**
         * Sets the plugin config registry.
         *
         * @param config config registry to expose
         * @return this builder
         */
        public Builder config(final PluginConfigRegistry config) {
            this.config = config;
            return this;
        }

        /**
         * Sets the UI scheduler.
         *
         * @param uiScheduler UI scheduler to expose
         * @return this builder
         */
        public Builder uiScheduler(final UiScheduler uiScheduler) {
            this.uiScheduler = uiScheduler;
            return this;
        }

        /**
         * Sets the diagnostic report.
         *
         * @param diagnostics diagnostic report to expose
         * @return this builder
         */
        public Builder diagnostics(final DiagnosticReport diagnostics) {
            this.diagnostics = diagnostics;
            return this;
        }

        /**
         * Sets the disposable scope.
         *
         * @param disposableScope disposable scope to expose
         * @return this builder
         */
        public Builder disposableScope(final DisposableScope disposableScope) {
            this.disposableScope = disposableScope;
            return this;
        }

        /**
         * Sets the recording UI host capability service.
         *
         * @param uiHost recording UI host to install
         * @return this builder
         */
        public Builder uiHost(final RecordingUiHost uiHost) {
            this.uiHost = uiHost;
            return this;
        }

        /**
         * Sets the recording context menu registry.
         *
         * @param contextMenu recording context menu registry to install
         * @return this builder
         */
        public Builder contextMenu(final RecordingContextMenuRegistry contextMenu) {
            this.contextMenu = contextMenu;
            return this;
        }

        /**
         * Registers or removes a custom service instance in the service directory.
         *
         * @param <T> service type
         * @param serviceType service interface or class token
         * @param instance service instance to install, or {@code null} to remove
         * @return this builder
         */
        public <T> Builder service(final Class<T> serviceType, final T instance) {
            Objects.requireNonNull(serviceType, "serviceType");
            if (instance == null) {
                customServices.remove(serviceType);
            } else {
                customServices.put(serviceType, () -> instance);
            }
            return this;
        }

        /**
         * Registers a lazy custom service supplier in the service directory.
         *
         * @param <T> service type
         * @param serviceType service interface or class token
         * @param supplier supplier providing the service instance
         * @return this builder
         */
        public <T> Builder supplyService(final Class<T> serviceType, final Supplier<? extends T> supplier) {
            Objects.requireNonNull(serviceType, "serviceType");
            Objects.requireNonNull(supplier, "supplier");
            customServices.put(serviceType, supplier);
            return this;
        }

        /**
         * Builds the configured {@link FakePluginContext}.
         *
         * @return configured fake plugin context
         */
        public FakePluginContext build() {
            return new FakePluginContext(this);
        }
    }
}
