package dev.turboism.plugin.psdclipmaskimport;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Drawable;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;

/** Shares small icons between visible rows without retaining atlas pixels or obsolete scroll requests. */
final class PsdThumbnails implements AutoCloseable {
    private static final int MAX_ICONS = 256, MAX_PENDING = 64, SCROLL_DELAY_MS = 75;
    private static final int REPAINT_INTERVAL_MS = 33;
    private static final String WORKER = "PSD relationship thumbnails";
    private final Map<ArtMeshId, Drawable> meshes = new HashMap<>();
    private final LinkedHashMap<ArtMeshId, Optional<Icon>> cache = new LinkedHashMap<>(MAX_ICONS, 0.75f, true);
    private final LinkedHashMap<ArtMeshId, Request> pending = new LinkedHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, WORKER);
        thread.setDaemon(true);
        return thread;
    });
    private final javax.swing.Timer delay = new javax.swing.Timer(SCROLL_DELAY_MS, event -> next());
    private final javax.swing.Timer refresh = new javax.swing.Timer(REPAINT_INTERVAL_MS, event -> repaintVisibleRows());
    private JViewport viewport;
    private ArtMeshId loading;
    private boolean closed;

    PsdThumbnails(List<Drawable> drawables) {
        for (var mesh : drawables) meshes.put(mesh.id(), mesh);
        delay.setRepeats(false);
        refresh.setRepeats(false);
    }

    private record Request(JList<?> list, int index) {
        boolean visible() {
            return list.isShowing() && list.getVisibleRect().intersects(list.getCellBounds(index, index));
        }
    }

    Icon icon(List<ArtMeshId> ids, JList<?> list, int index) {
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
            if (loading == null && !delay.isRunning()) delay.start();
        }
        return null;
    }

    private void next() {
        if (closed || loading != null) return;
        while (!pending.isEmpty()) {
            var id = pending.keySet().iterator().next();
            var request = pending.remove(id);
            if (!request.visible()) continue;
            loading = id;
            var mesh = meshes.get(id);
            worker.execute(() -> {
                var icon = load(mesh);
                SwingUtilities.invokeLater(() -> {
                    if (closed) return;
                    loading = null;
                    cache.put(id, icon);
                    if (cache.size() > MAX_ICONS)
                        cache.remove(cache.keySet().iterator().next());
                    if (icon.isPresent() && !refresh.isRunning()) {
                        viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, request.list());
                        refresh.start();
                    }
                    next();
                });
            });
            return;
        }
    }

    private void repaintVisibleRows() {
        if (!closed && viewport != null) viewport.repaint();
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

    @Override
    public void close() {
        closed = true;
        delay.stop();
        refresh.stop();
        worker.shutdownNow();
        cache.clear();
        pending.clear();
        meshes.clear();
    }
}
