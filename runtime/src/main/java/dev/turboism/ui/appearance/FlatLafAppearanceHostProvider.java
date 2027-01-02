package dev.turboism.ui.appearance;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearancePalette;
import dev.turboism.sdk.appearance.AppearanceRequest;
import dev.turboism.sdk.appearance.AppearanceStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Exact-host appearance provider using the reviewed legacy FlatLaf refresh path. */
public final class FlatLafAppearanceHostProvider implements AppearanceHostProvider {

    private final String hostVersion;
    private final HostOperations host;
    private AppearanceStatus status;
    private AppearanceRequest lastRequest;

    /**
     * Creates a new {@code FlatLafAppearanceHostProvider} instance.
     *
     * @param hostVersion the host version
     * @param host the host
     */
    public FlatLafAppearanceHostProvider(final String hostVersion, final HostOperations host) {
        this.hostVersion = requireVersion(hostVersion);
        this.host = Objects.requireNonNull(host, "host");
        this.status = nativeStatus(0);
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public synchronized AppearanceStatus readStatus() {
        return status;
    }

    @Override
    public synchronized RestorePoint captureRestorePoint() {
        return new Point(host.capture(), host.capturedBaselineCanBeRestored());
    }

    @Override
    public synchronized ApplyOutcome apply(final AppearanceRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.equals(lastRequest)) {
            return ApplyOutcome.NO_CHANGE;
        }
        if (request.usesNativeInterface()) {
            if (lastRequest != null && !lastRequest.usesNativeInterface()) host.restoreNative();
        } else {
            host.replace(defaults(request.palette()));
            host.refresh();
        }
        DeformerPalette.theme(request.deformerColors());
        lastRequest = request;
        status = new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.PLUGIN_OVERLAY,
                Optional.of(request.appearanceId()),
                request.base(),
                status.revision() + 1,
                Optional.empty());
        return ApplyOutcome.APPLIED;
    }

    @Override
    public synchronized void restore(final RestorePoint restorePoint) {
        if (!(restorePoint instanceof Point point)) {
            throw new IllegalArgumentException("restore point was not created by this provider");
        }
        if (lastRequest == null || !lastRequest.usesNativeInterface()) {
            restoreInterface(point);
        }
        DeformerPalette.theme(java.util.Map.of());
        lastRequest = null;
        status = nativeStatus(status.revision() + 1);
    }

    private void restoreInterface(Point point) {
        if (point.restorable()) {
            host.restore(point.defaults());
        } else {
            // Native restore drops owned overrides and deletes the shared
            // custom-defaults source file; captured baseline values are unreliable
            // when the early bootstrap may already have injected the theme.
            host.restoreNative();
        }
    }

    /**
     * @return the exact Cubism host version this provider was built for; ordinary runtime
     *     admission remains independently gated by the connector
     */
    public String hostVersion() {
        return hostVersion;
    }

    static java.util.Set<String> ownedKeys() {
        return defaults(new AppearancePalette(
                        "#000000", "#000000", "#000000", "#000000", "#000000", "#000000", "#000000", "#000000",
                        "#000000", "#000000"))
                .keySet();
    }

    private static Map<String, String> defaults(final AppearancePalette palette) {
        final LinkedHashMap<String, String> values = new LinkedHashMap<>();
        put(
                values,
                palette.accent(),
                "CubismCommon.blue",
                "CubismCommon.selectedColor",
                "CubismCommon.progressColor",
                "Component.accentColor",
                "ToggleButton.selectedBackground");
        put(
                values,
                palette.selectionBackground(),
                "CubismCommon.activeColor",
                "CubismCommon.selectionBackground",
                "Table.selectionBackground",
                "List.selectionBackground",
                "Button.hoverBackground");
        put(
                values,
                palette.background(),
                "CubismCommon.background",
                "Panel.background",
                "Viewport.background",
                "ScrollBar.track",
                "CubismCommon.editor.background");
        put(
                values,
                palette.surface(),
                "CubismCommon.surface",
                "ScrollBar.background",
                "CubismCommon.toolbar.background",
                "ToolBar.background",
                "TabbedPane.background",
                "Table.background",
                "Tree.background",
                "List.background");
        put(
                values,
                palette.inputBackground(),
                "CubismCommon.inputBackground",
                "Button.background",
                "TextField.background",
                "TextArea.background",
                "ComboBox.background");
        put(
                values,
                palette.foreground(),
                "CubismCommon.foreground",
                "ToolBar.foreground",
                "TabbedPane.foreground",
                "Table.foreground");
        put(values, palette.mutedForeground(), "CubismCommon.mutedForeground");
        put(
                values,
                palette.selectionForeground(),
                "CubismCommon.selectionForeground",
                "Table.selectionForeground",
                "List.selectionForeground");
        put(
                values,
                palette.border(),
                "CubismCommon.border",
                "Component.borderColor",
                "Separator.foreground",
                "Table.gridColor",
                "ScrollBar.thumb");
        put(values, palette.viewportBackground(), "CubismCommon.gl.viewArea.background");
        return Map.copyOf(values);
    }

    private static void put(final Map<String, String> target, final String value, final String... keys) {
        for (String key : keys) {
            target.put(key, value);
        }
    }

    private static AppearanceStatus nativeStatus(final long revision) {
        return new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.NATIVE,
                Optional.empty(),
                AppearanceBase.NATIVE,
                revision,
                Optional.empty());
    }

    private static String requireVersion(final String value) {
        Objects.requireNonNull(value, "hostVersion");
        if (!ReviewedHostArtifacts.reviewedCubismVersions().contains(value)) {
            throw new IllegalArgumentException("unsupported appearance host version");
        }
        return value;
    }

    private record Point(Map<String, String> defaults, boolean restorable) implements RestorePoint {
        private Point {
            defaults = Map.copyOf(defaults);
        }
    }

    /** Narrow host-side operations the provider needs: snapshot, swap, and refresh of UI defaults. */
    public interface HostOperations {
        /**
         * @return a copy of the host's current appearance defaults, for later comparison or
         *         restoration
         */
        Map<String, String> capture();

        /**
         * @return whether a {@link #capture()} baseline can later be restored through
         *         {@link #restore(Map)}; defaults to {@code false}
         */
        default boolean capturedBaselineCanBeRestored() {
            return false;
        }

        /**
         * Replaces the host's appearance defaults with {@code defaults}.
         *
         * @param defaults the complete defaults map to install
         */
        void replace(Map<String, String> defaults);

        /**
         * Restores a previously captured baseline.
         *
         * <p>The default throws because not every host generation can restore; check
         * {@link #capturedBaselineCanBeRestored()} before relying on this.</p>
         *
         * @param defaults a map previously returned by {@link #capture()}
         * @throws UnsupportedOperationException when restoration is not supported
         */
        default void restore(final Map<String, String> defaults) {
            throw new UnsupportedOperationException("captured appearance baseline is not restorable");
        }

        /** Restores the host's own original appearance defaults. */
        void restoreNative();

        /** Asks the host to re-read its appearance and repaint. */
        void refresh();
    }
}
