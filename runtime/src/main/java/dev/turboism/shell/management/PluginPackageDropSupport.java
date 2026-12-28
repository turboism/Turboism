package dev.turboism.shell.management;

import java.awt.Color;
import java.awt.Component;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TooManyListenersException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.TransferHandler;
import javax.swing.border.Border;

/**
 * Installs drag-and-drop support for local plugin package archives ({@code .jar} / {@code .zip})
 * on the installed-plugins table and manages drop-target highlight state.
 */
public final class PluginPackageDropSupport {

    private final BooleanSupplier canAcceptDrop;
    private final Function<JComponent, Color> accentColorProvider;
    private final Runnable onDragHint;
    private final Runnable onUnsupportedFormat;
    private final Consumer<List<Path>> onInstallPaths;

    private JComponent targetContainer;
    private Border defaultDropBorder;
    private boolean dropHighlightActive;

    /**
     * Creates drag-and-drop support for local plugin package archives.
     *
     * @param canAcceptDrop predicate indicating whether drops are currently accepted
     * @param accentColorProvider supplies the highlight border accent color for the target container
     * @param onDragHint invoked when a valid package drag enters the drop target
     * @param onUnsupportedFormat invoked when dropped content is not a supported {@code .jar}/{@code .zip} archive
     * @param onInstallPaths invoked with validated archive paths on drop
     */
    public PluginPackageDropSupport(
            final BooleanSupplier canAcceptDrop,
            final Function<JComponent, Color> accentColorProvider,
            final Runnable onDragHint,
            final Runnable onUnsupportedFormat,
            final Consumer<List<Path>> onInstallPaths) {
        this.canAcceptDrop = Objects.requireNonNull(canAcceptDrop, "canAcceptDrop");
        this.accentColorProvider = Objects.requireNonNull(accentColorProvider, "accentColorProvider");
        this.onDragHint = Objects.requireNonNull(onDragHint, "onDragHint");
        this.onUnsupportedFormat = Objects.requireNonNull(onUnsupportedFormat, "onUnsupportedFormat");
        this.onInstallPaths = Objects.requireNonNull(onInstallPaths, "onInstallPaths");
    }

    /**
     * Installs transfer handlers and drop-target highlight listeners onto the table and container hierarchy.
     *
     * @param table installed-plugins table
     * @param tableScroll scroll pane wrapping the table
     * @param emptyState container hosting the table and empty-state view
     */
    public void install(final JTable table, final JScrollPane tableScroll, final JComponent emptyState) {
        this.targetContainer = emptyState;
        this.defaultDropBorder = emptyState.getBorder();
        final TransferHandler handler = new PluginPackageTransferHandler();
        final DropTargetAdapter highlightListener = new DropTargetAdapter() {
            @Override
            public void dragEnter(final DropTargetDragEvent event) {
                if (canAcceptDropEvent(event)) {
                    setDropHighlight(true);
                }
            }

            @Override
            public void dragOver(final DropTargetDragEvent event) {
                if (canAcceptDropEvent(event)) {
                    setDropHighlight(true);
                }
            }

            @Override
            public void dragExit(final DropTargetEvent event) {
                setDropHighlight(false);
            }

            @Override
            public void drop(final DropTargetDropEvent event) {
                setDropHighlight(false);
            }
        };
        attachPackageDropTarget(table, handler, highlightListener);
        attachPackageDropTarget(tableScroll, handler, highlightListener);
        attachPackageDropTarget(tableScroll.getViewport(), handler, highlightListener);
        attachPackageDropTarget(emptyState, handler, highlightListener);
        for (Component child : emptyState.getComponents()) {
            if (child instanceof JComponent jChild && child != tableScroll) {
                attachPackageDropTarget(jChild, handler, highlightListener);
            }
        }
    }

    /**
     * Toggles the visual drop-target border highlight on the target container.
     *
     * @param active {@code true} to show the highlight border, {@code false} to restore the default border
     */
    public void setDropHighlight(final boolean active) {
        if (targetContainer == null || dropHighlightActive == active) {
            return;
        }
        dropHighlightActive = active;
        if (active) {
            final Color accent = accentColorProvider.apply(targetContainer);
            targetContainer.setBorder(BorderFactory.createLineBorder(accent, 2));
            onDragHint.run();
        } else {
            targetContainer.setBorder(defaultDropBorder);
        }
        targetContainer.revalidate();
        targetContainer.repaint();
    }

    /**
     * Returns whether the drop-target highlight border is currently active.
     *
     * @return {@code true} if the highlight is active
     */
    public boolean isDropHighlightActive() {
        return dropHighlightActive;
    }

    private static void attachPackageDropTarget(
            final JComponent component, final TransferHandler handler, final DropTargetAdapter listener) {
        component.setTransferHandler(handler);
        final DropTarget target = component.getDropTarget();
        if (target != null) {
            try {
                target.addDropTargetListener(listener);
            } catch (TooManyListenersException ignored) {
                // Swing TransferHandler already owns the drop listener on this component.
            }
        }
    }

    private boolean canAcceptDropEvent(final DropTargetDragEvent event) {
        return canAcceptDrop.getAsBoolean()
                && event != null
                && event.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
    }

    private static boolean isSupportedPackageFile(final File file) {
        if (file == null) {
            return false;
        }
        final Path path = file.toPath();
        if (Files.isDirectory(path)) {
            return false;
        }
        final String lower = file.getName().toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar") || lower.endsWith(".zip");
    }

    private final class PluginPackageTransferHandler extends TransferHandler {

        @Override
        public boolean canImport(final TransferSupport support) {
            return canAcceptDrop.getAsBoolean()
                    && support != null
                    && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }

        @Override
        public boolean importData(final TransferSupport support) {
            setDropHighlight(false);
            if (!canImport(support)) {
                return false;
            }
            final Object raw;
            try {
                raw = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
            } catch (UnsupportedFlavorException | IOException | RuntimeException failure) {
                onUnsupportedFormat.run();
                return false;
            }
            if (!(raw instanceof List<?> items) || items.isEmpty()) {
                onUnsupportedFormat.run();
                return false;
            }
            final List<Path> paths = new ArrayList<>(items.size());
            for (final Object item : items) {
                if (!(item instanceof File file) || !isSupportedPackageFile(file)) {
                    onUnsupportedFormat.run();
                    return false;
                }
                paths.add(file.toPath());
            }
            onInstallPaths.accept(paths);
            return true;
        }
    }
}
