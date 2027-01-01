package dev.turboism.adapter.cubism.service.log;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.CubismLogService;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Host adapter exposing Cubism's own log stream to plugins.
 *
 * <p>The adapter reaches Cubism's Log4j2 context reflectively: it locates the
 * appenders Cubism's log palette renders, wraps the log-palette appender with a
 * pre-render filter ({@link #setFilter(LogFilter)}), and publishes every log
 * entry to subscribers. Real-host readiness is not claimed here; the appender
 * topology is confirmed by an initial probe log before wrapping.</p>
 */
public final class CubismLogServiceHost implements CubismLogService, AutoCloseable {

    static final int DEFAULT_EVENT_QUEUE_CAPACITY = 256;
    static final int DEFAULT_EVENT_BATCH_SIZE = 32;
    static final int MAX_EVENT_MESSAGE_LENGTH = 1024;
    static final Duration DEFAULT_EVENT_FLUSH_DELAY = Duration.ofMillis(100);

    private static final String REDACTED_PATH = "<redacted-path>";
    private static final String REDACTED_URI = "<redacted-uri>";
    private static final String REDACTED_SECRET = "<redacted-secret>";
    private static final String HOST_ERROR_COMPONENT = "cubism-host";
    private static final String TURBOISM_LOGGER_NAME = "dev.turboism";
    private static final String TURBOISM_LOGGER_PREFIX = "dev.turboism.";
    private static final String TABLE_NAME = "cubism-log4j2";
    private static final String KERNEL_LOG_WRITER_THREAD_NAME = "Turboism-KernelLog-Writer";
    private static final Pattern URI = Pattern.compile("(?i)\\b(?:https?|file)://[^\\s\\\"']+");
    private static final Pattern UNC_PATH = Pattern.compile("\\\\\\\\[^\\s\\\"'<>]+(?:\\\\[^\\s\\\"'<>]+)+");
    private static final Pattern WINDOWS_PATH = Pattern.compile("(?i)(?<![A-Za-z0-9])(?:[A-Z]:[\\\\/])[^\\s\\\"'<>]+");
    private static final Pattern HOME_PATH = Pattern.compile("(?<![A-Za-z0-9_])~(?:[/\\\\])[^\\s\\\"'<>]+");
    private static final Pattern UNIX_PATH =
            Pattern.compile("(?<![A-Za-z0-9._~:/-])/(?:[^/\\s\\\"'<>]+/)*[^\\s\\\"'<>]+");
    private static final Pattern AUTHORIZATION =
            Pattern.compile("(?i)\\b(?:authorization\\s*[:=]\\s*|bearer\\s+)" + "[A-Za-z0-9._~+/=-]+");
    private static final Pattern SECRET_ASSIGNMENT =
            Pattern.compile("(?i)\\b(?:token|secret|password)\\s*[:=]\\s*[A-Za-z0-9._~+/=-]+");

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.cubism-log";
    static final String PLUGIN_LISTENER_OPERATION_ID = "cubism.log.observe";
    private final List<ListenerBinding> listenerBindings = new CopyOnWriteArrayList<>();
    private final Object filterLock = new Object();
    private final LinkedHashMap<PluginEventOwnerKey, LogFilter> pluginFilterOverrides = new LinkedHashMap<>();
    private LogFilter baseFilter = LogFilter.all();
    private final AtomicReference<LogFilter> filter = new AtomicReference<>(LogFilter.all());
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ThreadLocal<Boolean> forwardingHostError = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final Object eventLock = new Object();
    private final ArrayDeque<CubismLogBatchEvent.Entry> eventQueue = new ArrayDeque<>();
    private final int eventQueueCapacity;
    private final int eventBatchSize;
    private final Duration eventFlushDelay;
    private RuntimeEventBroker subscriptionBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = subscriptionBroker.pluginOwner(INTERNAL_OWNER_ID);
    private Registration observationRegistration;
    private RuntimeEventBroker eventBroker;
    private RuntimeScheduler eventScheduler;
    private RuntimeTimerHandle eventFlushTimer;
    private long droppedEventEntries;
    private volatile Object wrappedAppender;
    private volatile Object originalAppender;
    private volatile Log4j2Bindings log4j2Bindings;

    /** Package-private typed view for unit-test log events when Log4j2 is not on the classpath. */
    interface LogEventView {
        String levelName();

        String formattedMessage();

        long timeMillis();

        String loggerName();

        Throwable thrown();
    }

    private static final class Log4j2Bindings {
        final Class<?> appenderInterface;
        final MethodHandle getContext;
        final MethodHandle getConfiguration;
        final MethodHandle updateLoggers;
        final MethodHandle getRootLogger;
        final MethodHandle getAppenders;
        final MethodHandle removeAppender;
        final MethodHandle addAppender;
        final MethodHandle appenderAppend;
        final MethodHandle eventGetLevel;
        final MethodHandle levelName;
        final MethodHandle eventGetMessage;
        final MethodHandle messageGetFormattedMessage;
        final MethodHandle eventGetTimeMillis;
        final MethodHandle eventGetLoggerName;
        final MethodHandle eventGetThrown;

        private Log4j2Bindings(final ClassLoader hostClassLoader) throws HostHandles.HostMemberRefused {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE_NAME, hostClassLoader);
            this.appenderInterface = binder.loadClass("appender");
            this.getContext = binder.staticCall("getContext", MethodType.methodType(Object.class, boolean.class));
            this.getConfiguration =
                    binder.virtual("getConfiguration", MethodType.methodType(Object.class, Object.class));
            this.updateLoggers = binder.virtual("updateLoggers", MethodType.methodType(void.class, Object.class));
            this.getRootLogger = binder.virtual("getRootLogger", MethodType.methodType(Object.class, Object.class));
            this.getAppenders = binder.virtual("getAppenders", MethodType.methodType(Object.class, Object.class));
            this.removeAppender =
                    binder.virtual("removeAppender", MethodType.methodType(void.class, Object.class, String.class));
            this.addAppender = binder.virtual(
                    "addAppender",
                    MethodType.methodType(void.class, Object.class, Object.class, Object.class, Object.class));
            this.appenderAppend =
                    binder.virtual("appenderAppend", MethodType.methodType(void.class, Object.class, Object.class));
            this.eventGetLevel = binder.virtual("eventGetLevel", MethodType.methodType(Object.class, Object.class));
            this.levelName = binder.virtual("levelName", MethodType.methodType(String.class, Object.class));
            this.eventGetMessage = binder.virtual("eventGetMessage", MethodType.methodType(Object.class, Object.class));
            this.messageGetFormattedMessage =
                    binder.virtual("messageGetFormattedMessage", MethodType.methodType(String.class, Object.class));
            this.eventGetTimeMillis =
                    binder.virtual("eventGetTimeMillis", MethodType.methodType(long.class, Object.class));
            this.eventGetLoggerName =
                    binder.virtual("eventGetLoggerName", MethodType.methodType(String.class, Object.class));
            this.eventGetThrown =
                    binder.virtual("eventGetThrown", MethodType.methodType(Throwable.class, Object.class));
        }
    }

    private record LogEntryEvent(LogEntry entry) implements EventBus.TurboismEvent {}

    private record RedactedPluginLogEntryEvent(CubismLogServiceHost source, LogEntry entry)
            implements EventBus.TurboismEvent {}

    private record ListenerBinding(Consumer<LogEntry> listener, Registration registration) {}

    /** Creates a new {@code CubismLogServiceHost} instance. */
    public CubismLogServiceHost() {
        this(DEFAULT_EVENT_QUEUE_CAPACITY, DEFAULT_EVENT_BATCH_SIZE, DEFAULT_EVENT_FLUSH_DELAY);
    }

    CubismLogServiceHost(final int eventQueueCapacity, final int eventBatchSize, final Duration eventFlushDelay) {
        if (eventQueueCapacity < 1) {
            throw new IllegalArgumentException("eventQueueCapacity must be positive");
        }
        if (eventBatchSize < 1 || eventBatchSize > eventQueueCapacity) {
            throw new IllegalArgumentException(
                    "eventBatchSize must be positive and no greater than eventQueueCapacity");
        }
        this.eventQueueCapacity = eventQueueCapacity;
        this.eventBatchSize = eventBatchSize;
        this.eventFlushDelay = Objects.requireNonNull(eventFlushDelay, "eventFlushDelay");
        if (eventFlushDelay.isNegative() || eventFlushDelay.isZero()) {
            throw new IllegalArgumentException("eventFlushDelay must be positive");
        }
    }

    /**
     * Attaches the session event broker used for both direct log listeners and privacy-safe
     * batched observations. Reattachment migrates active listeners and discards queued entries
     * owned by the previous composition.
     *
     * @param broker the broker
     * @param scheduler the scheduler
     */
    public void attachEventBroker(final RuntimeEventBroker broker, final RuntimeScheduler scheduler) {
        final RuntimeEventBroker targetBroker = Objects.requireNonNull(broker, "broker");
        final RuntimeScheduler targetScheduler = Objects.requireNonNull(scheduler, "scheduler");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (eventLock) {
            requireOpen();
            cancelEventFlushLocked();
            eventQueue.clear();
            droppedEventEntries = 0L;
            if (observationRegistration != null) {
                previousRegistrations.add(observationRegistration);
                observationRegistration = null;
            }
            eventBroker = targetBroker;
            eventScheduler = targetScheduler;
            if (subscriptionBroker != targetBroker) {
                final PluginEventOwnerKey owner = targetBroker.pluginOwner(INTERNAL_OWNER_ID);
                subscriptionBroker = targetBroker;
                internalOwner = owner;
                final List<ListenerBinding> existing = List.copyOf(listenerBindings);
                listenerBindings.clear();
                for (ListenerBinding binding : existing) {
                    previousRegistrations.add(binding.registration());
                    listenerBindings.add(bindListenerLocked(binding.listener()));
                }
            }
            observationRegistration = subscriptionBroker.subscribeInternal(
                    internalOwner,
                    LogEntryEvent.class,
                    EventPriority.LOWEST,
                    event -> enqueueEventObservation(event.entry()));
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    /**
     * Returns the attached session event broker, or {@code null} when this host is still using its
     * standalone synchronous fallback broker.
     *
     * @return the attached session event broker, or {@code null}
     */
    public RuntimeEventBroker attachedEventBroker() {
        synchronized (eventLock) {
            return eventBroker;
        }
    }

    /**
     * Connects to Cubism's Log4j2 context. Logs the appender topology for diagnosis.
     *
     * @param hostClassLoader the host class loader
     */
    public synchronized void connect(final ClassLoader hostClassLoader) {
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (closed.get()) {
            return;
        }
        try {
            final Log4j2Bindings bindings = new Log4j2Bindings(hostClassLoader);
            this.log4j2Bindings = bindings;
            final Object context = bindings.getContext.invokeExact(false);
            final Object configuration = bindings.getConfiguration.invokeExact(context);
            final Object rootLoggerConfig = bindings.getRootLogger.invokeExact(configuration);
            final Object appenders = bindings.getAppenders.invokeExact(rootLoggerConfig);
            final String topology = describeAppenders(appenders);
            RuntimeDiagnostics.debug("cubism-log", "Appender topology: " + topology);
            final Object logPaneAppender = appenders instanceof java.util.Map<?, ?> map ? map.get("CTextPane") : null;
            if (logPaneAppender == wrappedAppender) {
                return;
            }
            wrappedAppender = null;
            originalAppender = null;
            if (logPaneAppender != null) {
                wrapLogPaneAppender(bindings, context, rootLoggerConfig, logPaneAppender, hostClassLoader);
            } else {
                RuntimeDiagnostics.warn(
                        "cubism-log", "Native log appender was not found; pre-render filtering is unavailable");
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error("cubism-log", "Cubism Log4j2 probe failed", failure);
        }
    }

    /**
     * Replaces Cubism's log-palette appender (CTextPaneAppender) with a proxy that
     * drops non-matching events before they reach the palette (pre-render filter)
     * and publishes every event to subscribers with the real log4j level.
     */
    private void wrapLogPaneAppender(
            final Log4j2Bindings bindings,
            final Object loggerContext,
            final Object rootLoggerConfig,
            final Object original,
            final ClassLoader hostClassLoader)
            throws Throwable {
        final Object delegate = original;
        final Object proxy = Proxy.newProxyInstance(
                hostClassLoader, new Class<?>[] {bindings.appenderInterface}, (p, method, args) -> {
                    final String name = method.getName();
                    if ("append".equals(name)) {
                        final Object event = args != null && args.length > 0 ? args[0] : null;
                        if (event != null) {
                            final LogEntry entry = handleLogEvent(event);
                            if (filter.get().matches(entry)) {
                                try {
                                    bindings.appenderAppend.invokeExact(delegate, event);
                                } catch (Throwable failure) {
                                    FatalErrors.rethrowIfFatal(failure);
                                    RuntimeDiagnostics.error(
                                            "cubism-log", "Native log pane append failed safely", failure);
                                }
                            }
                        }
                        return null;
                    }
                    final MethodHandle target = HostHandles.unreflect(method).bindTo(delegate);
                    return args == null ? target.invokeWithArguments() : target.invokeWithArguments(args);
                });
        bindings.removeAppender.invokeExact(rootLoggerConfig, "CTextPane");
        bindings.addAppender.invokeExact(rootLoggerConfig, proxy, (Object) null, (Object) null);
        // Commit the configuration change; without this log4j2 keeps routing to the removed appender.
        bindings.updateLoggers.invokeExact(loggerContext);
        wrappedAppender = proxy;
        originalAppender = original;
        RuntimeDiagnostics.debug("cubism-log", "Native log appender wrapped for pre-render filtering");
    }

    /**
     * Publishes one host Log4j2 event to subscribers and mirrors host ERROR/FATAL records to
     * {@link RuntimeDiagnostics} so Turboism's log window captures Cubism failures.
     */
    LogEntry handleLogEvent(final Object event) {
        final LogEntry entry = toEntry(event);
        publish(entry.level(), entry.message(), entry.timestampNanos());
        forwardHostErrorIfApplicable(event, entry);
        return entry;
    }

    /** Converts a log4j2 LogEvent into a typed log entry (real level, no text guessing). */
    private LogEntry toEntry(final Object event) {
        if (event instanceof LogEventView view) {
            return new LogEntry(
                    toSdkLevel(String.valueOf(view.levelName())),
                    view.formattedMessage() == null ? "" : view.formattedMessage(),
                    view.timeMillis() * 1_000_000L);
        }
        final Log4j2Bindings bindings = this.log4j2Bindings;
        if (bindings == null) {
            return new LogEntry(LogLevel.INFO, String.valueOf(event), System.nanoTime());
        }
        try {
            final Object level = bindings.eventGetLevel.invokeExact(event);
            final String levelName = level == null ? "" : (String) bindings.levelName.invokeExact(level);
            final Object messageObject = bindings.eventGetMessage.invokeExact(event);
            final String message = extractFormattedMessage(bindings, messageObject);
            final long timestamp = (long) bindings.eventGetTimeMillis.invokeExact(event);
            return new LogEntry(toSdkLevel(String.valueOf(levelName)), message, timestamp * 1_000_000L);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return new LogEntry(LogLevel.INFO, String.valueOf(event), System.nanoTime());
        }
    }

    private void forwardHostErrorIfApplicable(final Object event, final LogEntry entry) {
        if (closed.get()
                || (entry.level() != LogLevel.ERROR && entry.level() != LogLevel.FATAL)
                || forwardingHostError.get()
                || KERNEL_LOG_WRITER_THREAD_NAME.equals(Thread.currentThread().getName())) {
            return;
        }
        final String loggerName = extractLoggerName(event);
        if (TURBOISM_LOGGER_NAME.equals(loggerName)
                || (loggerName != null && loggerName.startsWith(TURBOISM_LOGGER_PREFIX))) {
            return;
        }
        final Throwable thrown = extractThrown(event);
        final String message = entry.message();
        final String diagnosticMessage = !message.isBlank() ? message : (thrown != null ? String.valueOf(thrown) : "");
        if (diagnosticMessage.isBlank()) {
            return;
        }
        forwardingHostError.set(Boolean.TRUE);
        try {
            RuntimeDiagnostics.error(HOST_ERROR_COMPONENT, diagnosticMessage, thrown);
        } finally {
            forwardingHostError.set(Boolean.FALSE);
        }
    }

    private static String extractFormattedMessage(final Log4j2Bindings bindings, final Object messageObject) {
        if (messageObject == null) {
            return "";
        }
        try {
            final String formatted = (String) bindings.messageGetFormattedMessage.invokeExact(messageObject);
            return formatted == null ? "" : formatted;
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return String.valueOf(messageObject);
        }
    }

    private String extractLoggerName(final Object event) {
        if (event instanceof LogEventView view) {
            return view.loggerName();
        }
        final Log4j2Bindings bindings = this.log4j2Bindings;
        if (bindings == null) {
            return null;
        }
        try {
            return (String) bindings.eventGetLoggerName.invokeExact(event);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private Throwable extractThrown(final Object event) {
        if (event instanceof LogEventView view) {
            return view.thrown();
        }
        final Log4j2Bindings bindings = this.log4j2Bindings;
        if (bindings == null) {
            return null;
        }
        try {
            return (Throwable) bindings.eventGetThrown.invokeExact(event);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static LogLevel toSdkLevel(final String log4jLevel) {
        return switch (log4jLevel) {
            case "TRACE" -> LogLevel.TRACE;
            case "DEBUG" -> LogLevel.DEBUG;
            case "WARN" -> LogLevel.WARN;
            case "ERROR" -> LogLevel.ERROR;
            case "FATAL" -> LogLevel.FATAL;
            default -> LogLevel.INFO;
        };
    }

    private static String describeAppenders(final Object appenders) {
        if (!(appenders instanceof java.util.Map<?, ?> map)) {
            return String.valueOf(appenders);
        }
        final StringBuilder builder = new StringBuilder();
        for (var entry : map.entrySet()) {
            if (builder.length() > 0) {
                builder.append("; ");
            }
            builder.append(entry.getKey())
                    .append('=')
                    .append(
                            entry.getValue() == null
                                    ? "null"
                                    : entry.getValue().getClass().getName());
        }
        return builder.toString();
    }

    @Override
    public Registration subscribe(final Consumer<LogEntry> listener) {
        final Consumer<LogEntry> target = Objects.requireNonNull(listener, "listener");
        final ListenerBinding binding;
        synchronized (eventLock) {
            if (closed.get()) {
                return () -> {};
            }
            binding = bindListenerLocked(target);
            listenerBindings.add(binding);
        }
        return () -> {
            final Registration toClose;
            synchronized (eventLock) {
                toClose = listenerBindings.remove(binding) ? binding.registration() : null;
            }
            if (toClose != null) {
                toClose.close();
            }
        };
    }

    /**
     * Registers a plugin-owned log listener directly on the active {@link RuntimeEventBroker}
     * under {@code owner}. Delivered {@link LogEntry} messages are redacted and length-bounded
     * consistently with {@link CubismLogBatchEvent} and dispatched asynchronously in {@code owner}'s
     * broker mailbox under {@code cubism.log.observe}. No strong reference to {@code listener} is
     * retained by this host.
     *
     * @param owner plugin event owner key
     * @param listener plugin callback receiving redacted log entries
     * @return registration handle detaching the broker subscription when closed
     */
    public Registration subscribe(final PluginEventOwnerKey owner, final Consumer<LogEntry> listener) {
        final RuntimeEventBroker broker;
        synchronized (eventLock) {
            if (closed.get() || subscriptionBroker == null) {
                Objects.requireNonNull(owner, "owner");
                Objects.requireNonNull(listener, "listener");
                return () -> {};
            }
            broker = subscriptionBroker;
        }
        return subscribe(broker, owner, listener);
    }

    /**
     * Registers a plugin-owned log listener directly on {@code broker} under {@code owner}.
     * Delivered {@link LogEntry} messages are redacted and length-bounded consistently with
     * {@link CubismLogBatchEvent} and dispatched asynchronously in {@code owner}'s broker mailbox
     * under {@code cubism.log.observe}. No strong reference to {@code listener} is retained by
     * this host.
     *
     * @param broker target runtime event broker owning {@code owner}
     * @param owner plugin event owner key
     * @param listener plugin callback receiving redacted log entries
     * @return registration handle detaching the broker subscription when closed
     */
    public Registration subscribe(
            final RuntimeEventBroker broker, final PluginEventOwnerKey owner, final Consumer<LogEntry> listener) {
        final RuntimeEventBroker targetBroker = Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        final Consumer<LogEntry> target = Objects.requireNonNull(listener, "listener");
        if (closed.get()) {
            return () -> {};
        }
        // Plugin-owned subscriptions are held solely by the broker's subscription registry so
        // closing either the returned Registration (via DisposableScope) or the broker Owner
        // releases all strong references to the plugin listener immediately.
        return targetBroker.subscribeInternal(
                ownerKey,
                RedactedPluginLogEntryEvent.class,
                EventPriority.NORMAL,
                PLUGIN_LISTENER_OPERATION_ID,
                event -> {
                    if (event.source() == this) {
                        target.accept(event.entry());
                    }
                });
    }

    private ListenerBinding bindListenerLocked(final Consumer<LogEntry> listener) {
        final Registration registration = subscriptionBroker.subscribeInternal(
                internalOwner, LogEntryEvent.class, EventPriority.NORMAL, event -> {
                    try {
                        listener.accept(event.entry());
                    } catch (RuntimeException ignored) {
                        // A misbehaving subscriber must not break the log stream.
                    }
                });
        return new ListenerBinding(listener, registration);
    }

    @Override
    public void setFilter(final LogFilter filter) {
        final LogFilter target = Objects.requireNonNull(filter, "filter");
        synchronized (filterLock) {
            baseFilter = target;
            pluginFilterOverrides.clear();
            this.filter.set(target);
        }
    }

    /**
     * Applies a plugin-owned pre-render filter override that can be restored via
     * {@link #clearPluginFilter(PluginEventOwnerKey)} when the plugin scope closes.
     *
     * @param owner plugin event owner key applying the filter
     * @param filter pre-render filter to apply
     */
    public void setPluginFilter(final PluginEventOwnerKey owner, final LogFilter filter) {
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        final LogFilter target = Objects.requireNonNull(filter, "filter");
        synchronized (filterLock) {
            pluginFilterOverrides.remove(ownerKey);
            pluginFilterOverrides.put(ownerKey, target);
            this.filter.set(target);
        }
    }

    /**
     * Removes any pre-render filter override previously applied by {@code owner} and restores
     * either the most recent remaining plugin override or the host's base filter.
     *
     * @param owner plugin event owner key whose filter override should be cleared
     */
    public void clearPluginFilter(final PluginEventOwnerKey owner) {
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        synchronized (filterLock) {
            if (pluginFilterOverrides.remove(ownerKey) == null) {
                return;
            }
            LogFilter effective = baseFilter;
            for (final LogFilter override : pluginFilterOverrides.values()) {
                effective = override;
            }
            this.filter.set(effective);
        }
    }

    @Override
    public LogFilter filter() {
        return filter.get();
    }

    /**
     * Publishes one entry to subscribers and batched observations via the single event broker.
     *
     * @param level the level
     * @param message the message
     * @param timestampNanos the timestamp nanos
     */
    public void publish(final LogLevel level, final String message, final long timestampNanos) {
        if (closed.get()) {
            return;
        }
        final LogEntry entry = new LogEntry(level, message, timestampNanos);
        final RuntimeEventBroker broker;
        synchronized (eventLock) {
            if (closed.get()) {
                return;
            }
            broker = subscriptionBroker;
        }
        if (broker != null) {
            broker.publishRuntimeSync(new LogEntryEvent(entry));
            if (broker.hasExactObserversFor(RedactedPluginLogEntryEvent.class)) {
                final LogEntry redactedEntry =
                        new LogEntry(entry.level(), redactAndBound(entry.message()), entry.timestampNanos());
                broker.publishRuntime(new RedactedPluginLogEntryEvent(this, redactedEntry));
            }
        }
    }

    private void enqueueEventObservation(final LogEntry entry) {
        synchronized (eventLock) {
            if (closed.get() || eventBroker == null || eventScheduler == null) {
                return;
            }
            if (eventQueue.size() >= eventQueueCapacity) {
                droppedEventEntries++;
                scheduleEventFlushLocked();
                return;
            }
            eventQueue.addLast(new CubismLogBatchEvent.Entry(
                    entry.level(), redactAndBound(entry.message()), Math.max(0L, entry.timestampNanos())));
            scheduleEventFlushLocked();
        }
    }

    private void scheduleEventFlushLocked() {
        if (eventFlushTimer != null || eventScheduler == null) {
            return;
        }
        // ast-grep-ignore: no-fixed-delay-polling, no-self-rescheduling-timer (coalesced log-burst flush delay)
        final RuntimeTimerSubmission submission = eventScheduler.schedule(eventFlushDelay, this::flushEventBatch);
        if (submission.accepted()) {
            eventFlushTimer = submission.handle();
        } else {
            droppedEventEntries += eventQueue.size();
            eventQueue.clear();
        }
    }

    private void flushEventBatch() {
        final CubismLogBatchEvent batch;
        synchronized (eventLock) {
            eventFlushTimer = null;
            if (closed.get() || eventBroker == null) {
                eventQueue.clear();
                droppedEventEntries = 0L;
                return;
            }
            batch = drainEventBatchLocked();
            if (!eventQueue.isEmpty() || droppedEventEntries > 0L) {
                scheduleEventFlushLocked();
            }
        }
        publishEventBatch(batch);
    }

    private CubismLogBatchEvent drainEventBatchLocked() {
        if (eventQueue.isEmpty() && droppedEventEntries == 0L) {
            return null;
        }
        final int count = Math.min(eventBatchSize, eventQueue.size());
        final List<CubismLogBatchEvent.Entry> entries = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            entries.add(eventQueue.removeFirst());
        }
        final long dropped = droppedEventEntries;
        droppedEventEntries = 0L;
        cancelEventFlushLocked();
        return new CubismLogBatchEvent(entries, dropped);
    }

    private void publishEventBatch(final CubismLogBatchEvent batch) {
        if (batch == null || closed.get()) {
            return;
        }
        final RuntimeEventBroker broker;
        synchronized (eventLock) {
            broker = eventBroker;
        }
        if (broker != null) {
            try {
                broker.publishRuntime(batch);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Observation delivery cannot break Cubism's host log stream.
            }
        }
    }

    private void cancelEventFlushLocked() {
        final RuntimeTimerHandle timer = eventFlushTimer;
        eventFlushTimer = null;
        if (timer != null) {
            timer.cancel();
        }
    }

    private static String redactAndBound(final String message) {
        String sanitized = Objects.requireNonNull(message, "message");
        // Gate each pattern on its mandatory trigger bytes: every check is a
        // strict superset of what the pattern requires, so a skipped pattern
        // could not have matched. Most host log lines contain none of these
        // triggers, avoiding ~7 Matcher+StringBuilder allocations per entry.
        if (sanitized.indexOf("://") >= 0) {
            sanitized = URI.matcher(sanitized).replaceAll(REDACTED_URI);
        }
        if (sanitized.indexOf("\\\\") >= 0) {
            sanitized = UNC_PATH.matcher(sanitized).replaceAll(REDACTED_PATH);
        }
        if (containsWindowsDrivePrefix(sanitized)) {
            sanitized = WINDOWS_PATH.matcher(sanitized).replaceAll(REDACTED_PATH);
        }
        if (sanitized.indexOf('~') >= 0) {
            sanitized = HOME_PATH.matcher(sanitized).replaceAll(REDACTED_PATH);
        }
        if (sanitized.indexOf('/') >= 0) {
            sanitized = UNIX_PATH.matcher(sanitized).replaceAll(REDACTED_PATH);
        }
        if (containsIgnoreCase(sanitized, "authorization") || containsIgnoreCase(sanitized, "bearer")) {
            sanitized = AUTHORIZATION.matcher(sanitized).replaceAll(REDACTED_SECRET);
        }
        if (containsIgnoreCase(sanitized, "token")
                || containsIgnoreCase(sanitized, "secret")
                || containsIgnoreCase(sanitized, "password")) {
            sanitized = SECRET_ASSIGNMENT.matcher(sanitized).replaceAll(REDACTED_SECRET);
        }
        return sanitized.length() <= MAX_EVENT_MESSAGE_LENGTH
                ? sanitized
                : sanitized.substring(0, MAX_EVENT_MESSAGE_LENGTH);
    }

    private static boolean containsWindowsDrivePrefix(final String text) {
        for (int index = 0; index + 2 < text.length(); index++) {
            final char letter = text.charAt(index);
            if (((letter >= 'a' && letter <= 'z') || (letter >= 'A' && letter <= 'Z'))
                    && text.charAt(index + 1) == ':'
                    && (text.charAt(index + 2) == '/' || text.charAt(index + 2) == '\\')) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIgnoreCase(final String text, final String needle) {
        final int length = needle.length();
        for (int index = 0; index + length <= text.length(); index++) {
            if (text.regionMatches(true, index, needle, 0, length)) {
                return true;
            }
        }
        return false;
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Cubism log service is closed");
        }
    }

    @Override
    public synchronized void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final List<Registration> toClose = new ArrayList<>();
        synchronized (eventLock) {
            for (ListenerBinding binding : listenerBindings) {
                toClose.add(binding.registration());
            }
            listenerBindings.clear();
            if (observationRegistration != null) {
                toClose.add(observationRegistration);
                observationRegistration = null;
            }
            cancelEventFlushLocked();
            eventQueue.clear();
            droppedEventEntries = 0L;
            eventBroker = null;
            eventScheduler = null;
            subscriptionBroker = null;
            internalOwner = null;
        }
        for (Registration registration : toClose) {
            registration.close();
        }
        final Log4j2Bindings bindings = this.log4j2Bindings;
        if (wrappedAppender != null && originalAppender != null && bindings != null) {
            try {
                final Object context = bindings.getContext.invokeExact(false);
                final Object configuration = bindings.getConfiguration.invokeExact(context);
                final Object rootLoggerConfig = bindings.getRootLogger.invokeExact(configuration);
                final Object appenders = bindings.getAppenders.invokeExact(rootLoggerConfig);
                if (appenders instanceof java.util.Map<?, ?> map && map.get("CTextPane") == wrappedAppender) {
                    bindings.removeAppender.invokeExact(rootLoggerConfig, "CTextPane");
                    bindings.addAppender.invokeExact(rootLoggerConfig, originalAppender, (Object) null, (Object) null);
                    bindings.updateLoggers.invokeExact(context);
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Restore is best-effort on close.
            }
        }
        wrappedAppender = null;
        originalAppender = null;
        log4j2Bindings = null;
    }
}
