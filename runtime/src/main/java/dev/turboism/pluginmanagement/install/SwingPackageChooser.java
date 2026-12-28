package dev.turboism.pluginmanagement.install;

import dev.turboism.ui.host.EdtDispatch;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Swing-backed asynchronous and synchronous plugin package file chooser. */
public class SwingPackageChooser implements PackageChooser {
    private final Object lifecycleLock = new Object();
    private final Supplier<JFileChooser> chooserFactory;
    private final Runnable afterInitialActiveCheck;
    private final Runnable afterCloseDeactivated;
    private boolean active = true;
    private Consumer<Optional<Path>> pending;
    private JFileChooser visible;

    /** Creates a chooser using {@link TurboismFileChooser} with no lifecycle hooks. */
    public SwingPackageChooser() {
        this(TurboismFileChooser::new, () -> {}, () -> {});
    }

    /**
     * Creates a chooser with custom factory and lifecycle hooks for deterministic concurrency tests.
     *
     * @param chooserFactory factory supplying the Swing file chooser instance
     * @param afterInitialActiveCheck hook invoked after the initial active check on EDT
     * @param afterCloseDeactivated hook invoked after close marks the chooser inactive
     */
    public SwingPackageChooser(
            final Supplier<JFileChooser> chooserFactory,
            final Runnable afterInitialActiveCheck,
            final Runnable afterCloseDeactivated) {
        this.chooserFactory = Objects.requireNonNull(chooserFactory, "chooserFactory");
        this.afterInitialActiveCheck = Objects.requireNonNull(afterInitialActiveCheck, "afterInitialActiveCheck");
        this.afterCloseDeactivated = Objects.requireNonNull(afterCloseDeactivated, "afterCloseDeactivated");
    }

    /**
     * Configures a {@link JFileChooser} to accept only {@code .jar} and {@code .zip} Turboism plugin packages.
     *
     * @param chooser file chooser to configure
     */
    public static void configurePluginJarChooser(final JFileChooser chooser) {
        chooser.setDialogTitle("Install Turboism plugin");
        chooser.resetChoosableFileFilters();
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("Turboism plugin (*.jar, *.zip)", "jar", "zip"));
    }

    /**
     * Synchronously prompts the user on the EDT to pick a plugin package file.
     *
     * @return selected package path, or {@link Optional#empty()} if cancelled or interrupted
     */
    public static Optional<Path> choosePluginPackage() {
        final AtomicReference<JFileChooser> activeChooser = new AtomicReference<>();
        try {
            return EdtDispatch.call(
                    "plugin-package chooser",
                    EdtDispatch.DEFAULT_ACCEPT_TIMEOUT,
                    () -> {
                        final JFileChooser chooser = new TurboismFileChooser();
                        activeChooser.set(chooser);
                        configurePluginJarChooser(chooser);
                        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            return Optional.of(chooser.getSelectedFile().toPath());
                        }
                        return Optional.<Path>empty();
                    },
                    () -> {
                        // Post-start interrupt: cancelSelection releases the modal pump so the
                        // caller stops waiting instead of leaving an orphaned chooser behind.
                        final JFileChooser chooser = activeChooser.get();
                        if (chooser != null) {
                            chooser.cancelSelection();
                        }
                    });
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    @Override
    public void choose(final Consumer<Optional<Path>> completion) {
        final Consumer<Optional<Path>> requested = Objects.requireNonNull(completion, "completion");
        synchronized (lifecycleLock) {
            if (!active) {
                requested.accept(Optional.empty());
                return;
            }
            pending = requested;
        }
        final Runnable choose = () -> {
            synchronized (lifecycleLock) {
                if (!active) {
                    return;
                }
            }
            afterInitialActiveCheck.run();
            final JFileChooser chooser;
            synchronized (lifecycleLock) {
                if (!active) {
                    return;
                }
                chooser = chooserFactory.get();
                visible = chooser;
            }
            configurePluginJarChooser(chooser);
            final Optional<Path> selected = chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION
                    ? Optional.of(chooser.getSelectedFile().toPath())
                    : Optional.empty();
            final Consumer<Optional<Path>> terminal;
            synchronized (lifecycleLock) {
                visible = null;
                terminal = pending;
                pending = null;
            }
            if (terminal != null) {
                terminal.accept(selected);
            }
        };
        EdtDispatch.post("plugin file chooser", choose);
    }

    @Override
    public void close() {
        final Consumer<Optional<Path>> terminal;
        synchronized (lifecycleLock) {
            if (!active) {
                return;
            }
            active = false;
            terminal = pending;
            pending = null;
        }
        afterCloseDeactivated.run();
        // Cleanup semantics: the cancel must not be dropped on acceptance timeout —
        // it stays queued and runs when the EDT drains, while close() returns promptly.
        EdtDispatch.runEventually("plugin-package-chooser close", () -> {
            final JFileChooser chooser;
            synchronized (lifecycleLock) {
                chooser = visible;
            }
            if (chooser != null) {
                chooser.cancelSelection();
            }
        });
        if (terminal != null) {
            terminal.accept(Optional.empty());
        }
    }
}
