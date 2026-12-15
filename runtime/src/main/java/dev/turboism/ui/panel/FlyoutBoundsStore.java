package dev.turboism.ui.panel;

import java.awt.Component;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * Persists per-flyout floating window bounds under {@code <turboism.home>/state/runtime/}.
 *
 * <p>Reads directly from disk before a flyout opens and writes atomically whenever a user
 * moves or resizes a floating flyout.</p>
 */
final class FlyoutBoundsStore {

    static final int MIN_WIDTH = 220;
    static final int MIN_HEIGHT = 180;

    private static final String TURBOISM_HOME_PROPERTY = "turboism.home";
    private static final String STATE_RELATIVE_DIR = "state/runtime";
    private static final String BOUNDS_FILE_NAME = "flyout-bounds.properties";
    private static final String TEMP_SUFFIX = ".tmp";
    private static final String FIELD_SEPARATOR = ",";
    private static final int FIELD_COUNT = 4;
    private static final int MIN_VISIBLE_OVERLAP = 48;
    private static final String FILE_HEADER = "Turboism floating flyout bounds (x,y,width,height)";

    private final Path file;

    private FlyoutBoundsStore(final Path file) {
        this.file = file;
    }

    /** Creates the runtime store under {@code turboism.home}, or a no-op store when unset. */
    static FlyoutBoundsStore defaultStore() {
        final String home = System.getProperty(TURBOISM_HOME_PROPERTY);
        if (home == null || home.isBlank()) {
            return new FlyoutBoundsStore(null);
        }
        return new FlyoutBoundsStore(Path.of(home)
                .toAbsolutePath()
                .normalize()
                .resolve(STATE_RELATIVE_DIR)
                .resolve(BOUNDS_FILE_NAME));
    }

    /** Creates a store backed by the given properties file. */
    static FlyoutBoundsStore forFile(final Path file) {
        return new FlyoutBoundsStore(
                Objects.requireNonNull(file, "file").toAbsolutePath().normalize());
    }

    /** Reads persisted bounds for the given flyout key before displaying the window. */
    synchronized Optional<Rectangle> read(final String key) {
        if (file == null || key == null || key.isBlank() || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        final Properties properties = loadProperties();
        return parseBounds(properties.getProperty(key));
    }

    /** Persists updated bounds for the given flyout key immediately after a move or resize. */
    synchronized void write(final String key, final Rectangle bounds) {
        if (file == null || key == null || key.isBlank() || bounds == null) {
            return;
        }
        if (bounds.width < MIN_WIDTH || bounds.height < MIN_HEIGHT) {
            return;
        }
        final Properties properties = loadProperties();
        properties.setProperty(key, formatBounds(bounds));
        saveProperties(properties);
    }

    /** Clamps saved bounds to an active display so disconnected monitors never trap windows off-screen. */
    static Rectangle clampToVisibleScreen(final Rectangle saved, final Component reference) {
        final Rectangle target = new Rectangle(saved);
        target.width = Math.max(MIN_WIDTH, target.width);
        target.height = Math.max(MIN_HEIGHT, target.height);

        final Rectangle usable = resolveUsableBounds(target, reference);
        if (usable == null) {
            return target;
        }
        final int width = Math.min(target.width, Math.max(MIN_WIDTH, usable.width));
        final int height = Math.min(target.height, Math.max(MIN_HEIGHT, usable.height));
        final int maxX = Math.max(usable.x, usable.x + usable.width - width);
        final int maxY = Math.max(usable.y, usable.y + usable.height - height);
        final int x = Math.max(usable.x, Math.min(target.x, maxX));
        final int y = Math.max(usable.y, Math.min(target.y, maxY));
        return new Rectangle(x, y, width, height);
    }

    private static Rectangle resolveUsableBounds(final Rectangle saved, final Component reference) {
        if (!GraphicsEnvironment.isHeadless()) {
            for (final GraphicsDevice device :
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                final GraphicsConfiguration config = device.getDefaultConfiguration();
                final Rectangle usable = usableArea(config);
                final Rectangle intersection = usable.intersection(saved);
                if (intersection.width >= MIN_VISIBLE_OVERLAP && intersection.height >= MIN_VISIBLE_OVERLAP) {
                    return usable;
                }
            }
        }
        if (reference != null && reference.getGraphicsConfiguration() != null) {
            return usableArea(reference.getGraphicsConfiguration());
        }
        return null;
    }

    private static Rectangle usableArea(final GraphicsConfiguration config) {
        final Rectangle bounds = config.getBounds();
        final Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
        return new Rectangle(
                bounds.x + insets.left,
                bounds.y + insets.top,
                Math.max(MIN_WIDTH, bounds.width - insets.left - insets.right),
                Math.max(MIN_HEIGHT, bounds.height - insets.top - insets.bottom));
    }

    private Properties loadProperties() {
        final Properties properties = new Properties();
        if (!Files.isRegularFile(file)) {
            return properties;
        }
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (IOException ignored) {
            // Fall back to empty state when the local bounds file is unreadable.
        }
        return properties;
    }

    private void saveProperties(final Properties properties) {
        try {
            final Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            final Path temp = file.resolveSibling(file.getFileName() + TEMP_SUFFIX);
            try (OutputStream out = Files.newOutputStream(temp)) {
                properties.store(out, FILE_HEADER);
            }
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // Best-effort persistence: never block UI interaction on filesystem errors.
        }
    }

    private static Optional<Rectangle> parseBounds(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        final String[] parts = raw.trim().split(FIELD_SEPARATOR);
        if (parts.length != FIELD_COUNT) {
            return Optional.empty();
        }
        try {
            final int x = Integer.parseInt(parts[0].trim());
            final int y = Integer.parseInt(parts[1].trim());
            final int width = Integer.parseInt(parts[2].trim());
            final int height = Integer.parseInt(parts[3].trim());
            if (width < MIN_WIDTH || height < MIN_HEIGHT) {
                return Optional.empty();
            }
            return Optional.of(new Rectangle(x, y, width, height));
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    private static String formatBounds(final Rectangle bounds) {
        return bounds.x + FIELD_SEPARATOR + bounds.y + FIELD_SEPARATOR + bounds.width + FIELD_SEPARATOR + bounds.height;
    }
}
