package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.plugin.Registration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Shared fallback service placeholders and validated system-property parsers used by
 * {@code McpServerLauncher}.
 */
public final class McpServerLauncherDefaults {

    private McpServerLauncherDefaults() {}

    /**
     * Returns an empty diagnostic report.
     *
     * @return empty diagnostic report
     */
    public static DiagnosticReport emptyDiagnostics() {
        return new DiagnosticReport() {
            @Override
            public Instant createdAt() {
                return null;
            }

            @Override
            public List<Problem> problems() {
                return List.of();
            }
        };
    }

    /**
     * Returns an unavailable {@link CubismFacade} placeholder.
     *
     * @return unavailable Cubism facade
     */
    public static CubismFacade unavailableCubism() {
        return new CubismFacade() {
            @Override
            public dev.turboism.sdk.cubism.CubismRuntimeSnapshot runtime() {
                return null;
            }

            @Override
            public Optional<ProjectSnapshot> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<DocumentSnapshot> activeDocument() {
                return Optional.empty();
            }

            @Override
            public Optional<ModelSnapshot> activeModel() {
                return Optional.empty();
            }

            @Override
            public boolean isHostPresent() {
                return false;
            }
        };
    }

    /**
     * Returns a no-op {@link EventBus}.
     *
     * @return no-op event bus
     */
    public static EventBus noopEventBus() {
        return new EventBus() {
            @Override
            public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
                return () -> {};
            }

            @Override
            public <T extends TurboismEvent> void publish(final T event) {
                // No-op when no host EventBus is supplied.
            }
        };
    }

    /**
     * Parses a boolean system property, returning {@code defaultValue} when absent or blank.
     *
     * @param name system property name
     * @param defaultValue fallback value when unset
     * @return parsed boolean value
     */
    public static boolean booleanProperty(final String name, final boolean defaultValue) {
        final String configured = System.getProperty(name);
        if (configured == null || configured.isBlank()) {
            return defaultValue;
        }
        final String normalized = configured.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw new IllegalArgumentException(name + " must be true or false");
    }

    /**
     * Parses a bounded integer system property, returning {@code defaultValue} when absent or blank.
     *
     * @param name system property name
     * @param defaultValue fallback value when unset
     * @param minimum inclusive minimum bound
     * @param maximum inclusive maximum bound
     * @return parsed integer value
     */
    public static int integerProperty(final String name, final int defaultValue, final int minimum, final int maximum) {
        final String configured = System.getProperty(name);
        if (configured == null || configured.isBlank()) {
            return defaultValue;
        }
        try {
            final int value = Integer.parseInt(configured.strip());
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum);
            }
            return value;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(name + " must be an integer", failure);
        }
    }
}
