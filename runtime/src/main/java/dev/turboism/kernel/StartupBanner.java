package dev.turboism.kernel;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Renders and publishes the single authoritative runtime-start banner. */
final class StartupBanner {
    private static final String SCRIPT_ENGINE_DISABLED = "off";
    private static final String SCRIPT_ENGINE_ENABLED = "on";
    private static final String SCRIPT_SINGULAR = " script";
    private static final String SCRIPT_PLURAL = " scripts";
    private static final String UNAVAILABLE = "unavailable";

    private final AtomicBoolean published = new AtomicBoolean(false);

    void publish(final List<Consumer<String>> sinks, final Details details) {
        final List<Consumer<String>> targets = List.copyOf(Objects.requireNonNull(sinks, "sinks"));
        if (targets.isEmpty()) throw new IllegalArgumentException("sinks must not be empty");
        Objects.requireNonNull(details, "details");
        if (published.compareAndSet(false, true)) {
            final String rendered = render(details);
            targets.forEach(sink -> sink.accept(rendered));
        }
    }

    static String render(final Details details) {
        Objects.requireNonNull(details, "details");
        return """
             _____ _   _ ____  ____   ___ ___ ____  __  __
            |_   _| | | |  _ \\| __ ) / _ \\_ _/ ___||  \\/  |
              | | | | | | |_) |  _ \\| | | | |\\___ \\| |\\/| |
              | | | |_| |  _ <| |_) | |_| | | ___) | |  | |
              |_|  \\___/|_| \\_\\____/ \\___/___|____/|_|  |_|

                              For you, a bouquet.

              Cubism Extensibility Framework
              ------------------------------------------------
              Version   : %s
              Java      : %s
              Cubism    : %s
              Plugins   : %d
              GraalJS   : %s

              [Turboism] Runtime initialized.
            """.formatted(
                details.version(),
                details.javaRuntime(),
                details.cubismVersion(),
                details.pluginCount(),
                scriptEngine(details)).stripTrailing();
    }

    /**
     * Reports the script engine as one state word plus the installed script count.
     *
     * @param details rendered startup facts
     * @return {@code off} when the engine is disabled, otherwise {@code on (n scripts)}
     */
    private static String scriptEngine(final Details details) {
        if (!details.scriptEngineEnabled()) return SCRIPT_ENGINE_DISABLED;
        return SCRIPT_ENGINE_ENABLED
                + " ("
                + details.scriptCount()
                + (details.scriptCount() == 1 ? SCRIPT_SINGULAR : SCRIPT_PLURAL)
                + ")";
    }

    static String frameworkVersion() {
        return dev.turboism.core.FrameworkBuildInfo.current().version();
    }

    static String frameworkDisplayVersion() {
        return dev.turboism.core.FrameworkBuildInfo.current().displayVersion();
    }

    record Details(
            String version,
            String javaRuntime,
            String cubismVersion,
            int pluginCount,
            boolean scriptEngineEnabled,
            int scriptCount) {
        Details {
            version = text(version);
            javaRuntime = text(javaRuntime);
            cubismVersion = text(cubismVersion);
            if (pluginCount < 0) throw new IllegalArgumentException("pluginCount must not be negative");
            if (scriptCount < 0) throw new IllegalArgumentException("scriptCount must not be negative");
        }

        private static String text(final String value) {
            final String normalized = Objects.requireNonNullElse(value, "").trim();
            return normalized.isEmpty() ? UNAVAILABLE : normalized;
        }
    }
}
