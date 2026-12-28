package dev.turboism.adapter.cubism.service.log;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.CubismLogService;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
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
    private static final String KERNEL_LOG_WRITER_THREAD_NAME = "Turboism-KernelLog-Writer";
    private static final String METHOD_GET_LEVEL = "getLevel";
    private static final String METHOD_LEVEL_NAME = "name";
    private static final String METHOD_GET_MESSAGE = "getMessage";
    private static final String METHOD_GET_FORMATTED_MESSAGE = "getFormattedMessage";
    private static final String METHOD_GET_TIME_MILLIS = "getTimeMillis";
    private static final String METHOD_GET_LOGGER_NAME = "getLoggerName";
    private static final String METHOD_GET_THROWN = "getThrown";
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
    private final List<ListenerBinding> listenerBindings = new CopyOnWriteArrayList<>();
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
    private volatile ClassLoader hostClassLoader;

    private record LogEntryEvent(LogEntry entry) implements EventBus.TurboismEvent {}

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
     * Connects to Cubism's Log4j2 context. Logs the appender topology for diagnosis.
     *
     * @param hostClassLoader the host class loader
     */
    public synchronized void connect(final ClassLoader hostClassLoader) {
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (closed.get()) {
            return;
        }
        try {
            final Class<?> logManager =
                    HostClassCache.load(hostClassLoader, "org.apache.logging.log4j.LogManager", true);
            final Object context = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(logManager, "getContext", boolean.class), null, false);
            final Class<?> loggerContextClass =
                    HostClassCache.load(hostClassLoader, "org.apache.logging.log4j.core.LoggerContext", true);
            final Object configuration = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(loggerContextClass, "getConfiguration"), context);
            final Class<?> configurationClass = configuration.getClass();
            final Object rootLoggerConfig = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(configurationClass, "getRootLogger"), configuration);
            final Object appenders = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(rootLoggerConfig.getClass(), "getAppenders"), rootLoggerConfig);
            final String topology = describeAppenders(appenders);
            RuntimeDiagnostics.debug("cubism-log", "Appender topology: " + topology);
            final Object logPaneAppender = appenders instanceof java.util.Map<?, ?> map ? map.get("CTextPane") : null;
            if (logPaneAppender == wrappedAppender) {
                return;
            }
            wrappedAppender = null;
            originalAppender = null;
            if (logPaneAppender != null) {
                wrapLogPaneAppender(context, rootLoggerConfig, logPaneAppender, hostClassLoader);
            } else {
                RuntimeDiagnostics.warn(
                        "cubism-log", "Native log appender was not found; pre-render filtering is unavailable");
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            RuntimeDiagnostics.error("cubism-log", "Cubism Log4j2 probe failed", failure);
        }
    }

    /**
     * Replaces Cubism's log-palette appender (CTextPaneAppender) with a proxy that
     * drops non-matching events before they reach the palette (pre-render filter)
     * and publishes every event to subscribers with the real log4j level.
     */
    private void wrapLogPaneAppender(
            final Object loggerContext,
            final Object rootLoggerConfig,
            final Object original,
            final ClassLoader hostClassLoader)
            throws ReflectiveOperationException {
        final Class<?> appenderInterface =
                HostClassCache.load(hostClassLoader, "org.apache.logging.log4j.core.Appender", true);
        final Object delegate = original;
        final Object proxy =
                Proxy.newProxyInstance(hostClassLoader, new Class<?>[] {appenderInterface}, (p, method, args) -> {
                    final String name = method.getName();
                    switch (name) {
                        case "append" -> {
                            final Object event = args[0];
                            if (event != null) {
                                final LogEntry entry = handleLogEvent(event);
                                if (filter.get().matches(entry)) {
                                    try {
                                        HostHandleBinder.invokeMethod(method, delegate, args);
                                    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                                        RuntimeDiagnostics.error(
                                                "cubism-log", "Native log pane append failed safely", failure);
                                    }
                                }
                            }
                            return null;
                        }
                        case "getName" -> {
                            return HostHandleBinder.invokeMethod(method, delegate, args);
                        }
                        case "getLayout",
                                "getFilter",
                                "getIgnoreExceptions",
                                "isStarted",
                                "isStopped",
                                "getState",
                                "getHandler",
                                "start",
                                "stop",
                                "setIgnoreExceptions" -> {
                            return HostHandleBinder.invokeMethod(method, delegate, args);
                        }
                        default -> {
                            return HostHandleBinder.invokeMethod(method, delegate, args);
                        }
                    }
                });
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(rootLoggerConfig.getClass(), "removeAppender", String.class),
                rootLoggerConfig,
                "CTextPane");
        final java.lang.reflect.Method addAppender = findAddAppender(rootLoggerConfig.getClass(), appenderInterface);
        HostHandleBinder.invokeMethod(addAppender, rootLoggerConfig, proxy, null, null);
        // Commit the configuration change; without this log4j2 keeps routing to the removed appender.
        final Class<?> loggerContextClass =
                HostClassCache.load(hostClassLoader, "org.apache.logging.log4j.core.LoggerContext", true);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(loggerContextClass, "updateLoggers"), loggerContext);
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
        try {
            final Object level =
                    HostHandleBinder.invokeMethod(MethodHandleCache.method(event.getClass(), METHOD_GET_LEVEL), event);
            final String levelName = String.valueOf(HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(level.getClass(), METHOD_LEVEL_NAME), level));
            final Object messageObject = HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(event.getClass(), METHOD_GET_MESSAGE), event);
            final String message = extractFormattedMessage(messageObject);
            final long timestamp = (Long) HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(event.getClass(), METHOD_GET_TIME_MILLIS), event);
            return new LogEntry(toSdkLevel(levelName), message, timestamp * 1_000_000L);
        } catch (ReflectiveOperationException | LinkageError failure) {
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

    private static String extractFormattedMessage(final Object messageObject) {
        if (messageObject == null) {
            return "";
        }
        try {
            final Object formatted = HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(messageObject.getClass(), METHOD_GET_FORMATTED_MESSAGE), messageObject);
            return formatted == null ? "" : String.valueOf(formatted);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return String.valueOf(messageObject);
        }
    }

    private static String extractLoggerName(final Object event) {
        try {
            final Object loggerName = HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(event.getClass(), METHOD_GET_LOGGER_NAME), event);
            return loggerName == null ? null : String.valueOf(loggerName);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static Throwable extractThrown(final Object event) {
        try {
            final Object thrown =
                    HostHandleBinder.invokeMethod(MethodHandleCache.method(event.getClass(), METHOD_GET_THROWN), event);
            return thrown instanceof Throwable failure ? failure : null;
        } catch (ReflectiveOperationException | LinkageError ignored) {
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
        this.filter.set(Objects.requireNonNull(filter, "filter"));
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
        if (wrappedAppender != null && originalAppender != null && hostClassLoader != null) {
            try {
                final Class<?> logManager =
                        HostClassCache.load(hostClassLoader, "org.apache.logging.log4j.LogManager", true);
                final Object context = HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(logManager, "getContext", boolean.class), null, false);
                final Class<?> loggerContextClass =
                        HostClassCache.load(hostClassLoader, "org.apache.logging.log4j.core.LoggerContext", true);
                final Object configuration = HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(loggerContextClass, "getConfiguration"), context);
                final Object rootLoggerConfig = HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(configuration.getClass(), "getRootLogger"), configuration);
                final Object appenders = HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(rootLoggerConfig.getClass(), "getAppenders"), rootLoggerConfig);
                if (appenders instanceof java.util.Map<?, ?> map && map.get("CTextPane") == wrappedAppender) {
                    HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(rootLoggerConfig.getClass(), "removeAppender", String.class),
                            rootLoggerConfig,
                            "CTextPane");
                    HostHandleBinder.invokeMethod(
                            findAddAppender(rootLoggerConfig.getClass(), appenderInterface(hostClassLoader)),
                            rootLoggerConfig,
                            originalAppender,
                            null,
                            null);
                    HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(loggerContextClass, "updateLoggers"), context);
                }
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Restore is best-effort on close.
            }
        }
        wrappedAppender = null;
        originalAppender = null;
        hostClassLoader = null;
    }

    private static Class<?> appenderInterface(final ClassLoader loader) throws ClassNotFoundException {
        return HostClassCache.load(loader, "org.apache.logging.log4j.core.Appender", true);
    }

    private static java.lang.reflect.Method findAddAppender(
            final Class<?> loggerConfigType, final Class<?> appenderInterface) throws NoSuchMethodException {
        for (java.lang.reflect.Method method : loggerConfigType.getMethods()) {
            if (!"addAppender".equals(method.getName())) {
                continue;
            }
            final Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes.length == 3 && parameterTypes[0].isAssignableFrom(appenderInterface)) {
                return method;
            }
        }
        throw new NoSuchMethodException("LoggerConfig.addAppender(Appender, Level, Filter)");
    }
}
