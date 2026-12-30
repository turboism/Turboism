package dev.turboism.plugin.psdclipmaskimport.ui;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Drawable;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;
import javax.swing.event.ChangeListener;

/** Shares small icons between visible rows without retaining atlas pixels or obsolete scroll requests. */
public final class PsdThumbnails implements AutoCloseable {
    private static final int MAX_ICONS = 256, MAX_PENDING = 64;
    private static final String WORKER = "PSD relationship thumbnails";
    private final Map<ArtMeshId, Drawable> meshes = new HashMap<>();
    private final LinkedHashMap<ArtMeshId, Optional<Icon>> cache = new LinkedHashMap<>(MAX_ICONS, 0.75f, true);
    private final LinkedHashMap<ArtMeshId, Request> pending = new LinkedHashMap<>();
    private final AtomicBoolean repaintPending = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, WORKER);
        thread.setDaemon(true);
        return thread;
    });
    private final ChangeListener viewportListener = event -> dispatchNext();
    private JViewport viewport;
    private JComponent repaintTarget;
    private ArtMeshId loading;
    private volatile boolean closed;

    /**
     * Creates a thumbnail loader indexed over the given drawables.
     *
     * @param drawables model drawables available for thumbnail rendering
     */
    public PsdThumbnails(List<Drawable> drawables) {
        for (var mesh : drawables) meshes.put(mesh.id(), mesh);
    }

    /**
     * Attaches a scroll viewport so thumbnail loading tracks visible rows.
     *
     * @param viewport scroll pane viewport
     */
    public void attach(JViewport viewport) {
        if (closed || viewport == null || this.viewport == viewport) return;
        detachViewport();
        this.viewport = viewport;
        this.viewport.addChangeListener(viewportListener);
    }

    private record Request(JList<?> list, int index) {
        boolean visible() {
            if (!list.isShowing()) return false;
            var bounds = list.getCellBounds(index, index);
            return bounds != null && list.getVisibleRect().intersects(bounds);
        }
    }

    /**
     * Returns a cached thumbnail icon or schedules asynchronous loading for a visible row.
     *
     * @param ids ArtMesh identifiers bound to the layer
     * @param list owning list component
     * @param index row index in {@code list}
     * @return cached thumbnail icon, or {@code null} if not yet loaded
     */
    public Icon icon(List<ArtMeshId> ids, JList<?> list, int index) {
        if (closed || ids.size() != 1 || index < 0) return null;
        var id = ids.get(0);
        var existing = cache.get(id);
        if (existing != null) return existing.orElse(null);
        if (!meshes.containsKey(id) || id.equals(loading)) return null;
        var request = new Request(list, index);
        if (request.visible()) {
            pending.put(id, request);
            if (pending.size() > MAX_PENDING)
                pending.remove(pending.keySet().iterator().next());
            dispatchNext();
        }
        return null;
    }

    private void dispatchNext() {
        if (closed || loading != null) return;
        while (!pending.isEmpty()) {
            var id = pending.keySet().iterator().next();
            var request = pending.remove(id);
            if (!request.visible()) continue;
            var mesh = meshes.get(id);
            if (mesh == null) continue;
            loading = id;
            try {
                CompletableFuture.supplyAsync(() -> load(mesh), worker)
                        .whenComplete((icon, failure) -> SwingUtilities.invokeLater(() -> {
                            if (closed) return;
                            loading = null;
                            var resolved = failure == null && icon != null ? icon : Optional.<Icon>empty();
                            cache.put(id, resolved);
                            if (cache.size() > MAX_ICONS)
                                cache.remove(cache.keySet().iterator().next());
                            if (resolved.isPresent()) requestRepaint(request.list());
                            dispatchNext();
                        }));
            } catch (RejectedExecutionException rejected) {
                loading = null;
            }
            return;
        }
    }

    private void requestRepaint(JList<?> list) {
        if (viewport != null) {
            repaintTarget = viewport;
        } else {
            var ancestor = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, list);
            repaintTarget = ancestor != null ? ancestor : list;
        }
        if (repaintPending.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                repaintPending.set(false);
                if (!closed && repaintTarget != null) repaintTarget.repaint();
            });
        }
    }

    private static Optional<Icon> load(Drawable mesh) {
        try {
            return mesh.textureThumbnail().map(pixels -> {
                var bitmap = new BufferedImage(pixels.width(), pixels.height(), BufferedImage.TYPE_INT_ARGB);
                bitmap.setRGB(0, 0, pixels.width(), pixels.height(), pixels.argb(), 0, pixels.width());
                return new ImageIcon(bitmap);
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private void detachViewport() {
        if (viewport != null) {
            viewport.removeChangeListener(viewportListener);
            viewport = null;
        }
    }

    @Override
    public void close() {
        closed = true;
        detachViewport();
        repaintTarget = null;
        worker.shutdownNow();
        cache.clear();
        pending.clear();
        meshes.clear();
    }
}
