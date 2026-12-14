package dev.turboism.plugin.frameanimation.ui;

import dev.turboism.plugin.frameanimation.service.FrameProgress;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import java.util.concurrent.TimeUnit;

/** Limits synchronous paints during host writes. Stage weights represent work, not elapsed time. */
final class ImportProgress implements FrameProgress {
    private static final long PAINT_INTERVAL = TimeUnit.MILLISECONDS.toNanos(60);
    private static final int MESHES = 40;
    private static final int TEXTURES = 50;
    private static final int KEYS = 75;
    private static final int COMMIT = 99;
    private static final int DONE = 100;
    private static final String PREPARING = "progress.prepare";
    private static final String CREATING = "progress.meshes";
    private static final String BINDING = "progress.textures";
    private static final String WRITING = "progress.keys";
    private static final String COMMITTING = "progress.commit";
    private static final String FINISHED = "progress.done";
    private final PluginLocalization loc;
    private final TurboismProgressDialog window;
    private long lastPaint;
    private Stage previous;

    ImportProgress(PluginLocalization loc, TurboismProgressDialog window) {
        this.loc = loc;
        this.window = window;
    }

    @Override
    public void update(Stage stage, int completed, int total) {
        final long now = System.nanoTime();
        if (stage == previous && completed < total && now - lastPaint < PAINT_INTERVAL) return;
        previous = stage;
        lastPaint = now;
        final int percent =
                switch (stage) {
                    case PREPARE -> completed * MESHES / total;
                    case MESHES -> MESHES;
                    case TEXTURES -> TEXTURES + completed * (KEYS - TEXTURES) / total;
                    case KEYS -> KEYS + completed * (COMMIT - KEYS) / total;
                    case COMMIT -> COMMIT;
                    case DONE -> DONE;
                };
        window.setMessage(
                switch (stage) {
                    case PREPARE -> loc.format(PREPARING, completed, total);
                    case MESHES -> loc.format(CREATING, total);
                    case TEXTURES -> loc.format(BINDING, completed, total);
                    case KEYS -> loc.format(WRITING, completed, total);
                    case COMMIT -> loc.text(COMMITTING);
                    case DONE -> loc.text(FINISHED);
                });
        window.setProgress(percent, DONE);
        if (stage != Stage.PREPARE) window.flush();
    }
}
