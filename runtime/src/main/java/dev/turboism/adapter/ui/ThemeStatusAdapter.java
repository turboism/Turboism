package dev.turboism.adapter.ui;

import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import java.util.Optional;

/**
 * Adapter seam for theme status reads.
 *
 * <p>Kept separate from {@link StatusToolbarAdapter} so Cubism-read theme status
 * does not depend on UI status/palette host operations.</p>
 */
public interface ThemeStatusAdapter {

    /** Capability id. */
    String CAPABILITY_ID = "cubism.theme.status.read";

    /**
     * @return an available result carrying the observed theme status (empty when the host
     *         has none to report), or an unavailable result whose diagnostic explains the
     *         failed read; never null
     */
    AdapterResult<Optional<ThemeStatusSnapshot>> themeStatus();

    /** The raw host call surface this adapter guards. */
    interface HostOperations {
        /**
         * @return {@code true} when the bound contract admitted this host's theme-status read surface
         */
        boolean supportsThemeStatusRead();

        /**
         * @return the theme status observed on the host; empty when none is reported
         */
        Optional<ThemeStatusSnapshot> themeStatus();
    }
}
