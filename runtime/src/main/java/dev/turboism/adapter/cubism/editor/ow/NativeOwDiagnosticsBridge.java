package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * On-demand runtime bridge for {@link OwDiagnosticsService} backed by {@link OwViewerSessionKernel}
 * and {@link OwPreviewDiagnosticsHostProfile}.
 *
 * <p>Reads model statistics via {@code OWStatisticsSelectionWidget#getStatistics()} (transparently
 * handling both {@code public} and {@code private} visibility across Cubism releases) and
 * structured render order directly from {@code OWData_ModelSDK#getSdkModel()} without ever
 * invoking {@code OWRenderOrderWidget} refresh loops.</p>
 */
public final class NativeOwDiagnosticsBridge implements OwDiagnosticsService {

    private static final String SERVICE_NAME = "owDiagnostics";
    private static final String OP_CAPABILITIES = "owDiagnostics.capabilities";
    private static final String OP_READ_STATISTICS = "owDiagnostics.readStatistics";
    private static final String OP_READ_RENDER_ORDER = "owDiagnostics.readRenderOrder";

    private static final String ERR_RENDER_ORDER_UNSUPPORTED =
            "OWRenderOrderWidget and offscreen render-order diagnostics are not available in this Cubism Editor release.";

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwPreviewDiagnosticsHostProfile profile;
    private final Function<NativeOwWindowController.LiveOwSession, Object> statisticsWidgetResolver;

    NativeOwDiagnosticsBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwPreviewDiagnosticsHostProfile profile) {
        this(sessionSupplier, profile, session -> resolveStatisticsWidget(session, profile));
    }

    NativeOwDiagnosticsBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwPreviewDiagnosticsHostProfile profile,
            final Function<NativeOwWindowController.LiveOwSession, Object> statisticsWidgetResolver) {
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.statisticsWidgetResolver = Objects.requireNonNull(statisticsWidgetResolver, "statisticsWidgetResolver");
    }

    /**
     * Creates a live runtime bridge for a reviewed Cubism version and host class loader.
     *
     * @param cubismVersion reviewed Cubism version string
     * @param hostLoader Cubism host class loader
     * @return optional bridge when both session and preview/diagnostics profiles are reviewed
     */
    public static Optional<OwDiagnosticsService> createForHost(
            final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwPreviewDiagnosticsHostProfile> diagnosticsProfile =
                OwPreviewDiagnosticsHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || diagnosticsProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwDiagnosticsBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), diagnosticsProfile.get()));
    }

    /**
     * Creates a live delegating {@link OwDiagnosticsService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating diagnostics service
     */
    public static OwDiagnosticsService createLiveService() {
        return new LiveDelegatingDiagnosticsService();
    }

    private static final class LiveDelegatingDiagnosticsService implements OwDiagnosticsService {

        private OwDiagnosticsService resolve() {
            return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                    .orElseGet(OwDiagnosticsService::unavailable);
        }

        @Override
        public DiagnosticsCapabilities capabilities() {
            return resolve().capabilities();
        }

        @Override
        public ModelStatisticsSnapshot readStatistics() {
            return resolve().readStatistics();
        }

        @Override
        public RenderOrderSnapshot readRenderOrder() {
            return resolve().readRenderOrder();
        }
    }

    @Override
    public DiagnosticsCapabilities capabilities() {
        return OwViewerSessionKernel.onHostThread(OP_CAPABILITIES, () -> {
            OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final boolean renderOrderSupported = profile.renderOrderSupported();
            final boolean offscreenDepthSupported = profile.offscreenDepthSupported();
            final String reason = (renderOrderSupported && offscreenDepthSupported) ? "" : ERR_RENDER_ORDER_UNSUPPORTED;
            return new DiagnosticsCapabilities(
                    profile.statisticsSupported(), offscreenDepthSupported, renderOrderSupported, reason);
        });
    }

    @Override
    public ModelStatisticsSnapshot readStatistics() {
        return OwViewerSessionKernel.onHostThread(OP_READ_STATISTICS, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final int canvasWidth =
                    intOrZero(OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelCanvasWidthGetter()));
            final int canvasHeight =
                    intOrZero(OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelCanvasHeightGetter()));
            final Object sdkModel =
                    OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelSdkGetCoreModelMethod());
            final int parameterCount = arrayLength(
                    sdkModel == null
                            ? null
                            : OwViewerSessionKernel.invokeZeroArgOrNull(
                                    sdkModel, profile.coreModelGetParametersMethod()));
            final Object parts = sdkModel == null
                    ? null
                    : OwViewerSessionKernel.invokeZeroArgOrNull(sdkModel, profile.coreModelGetPartsMethod());
            final int partCount = arrayLength(parts);
            final int drawableCount = arrayLength(
                    sdkModel == null
                            ? null
                            : OwViewerSessionKernel.invokeZeroArgOrNull(
                                    sdkModel, profile.coreModelGetDrawablesMethod()));
            final Object offscreenViews = (sdkModel != null
                            && profile.offscreenDepthSupported()
                            && profile.coreModelGetOffscreenViewsMethod() != null)
                    ? OwViewerSessionKernel.invokeZeroArgOrNull(sdkModel, profile.coreModelGetOffscreenViewsMethod())
                    : null;
            final int offscreenCount = arrayLength(offscreenViews);

            final Object statsWidget = statisticsWidgetResolver.apply(session);
            String statsText = "";
            if (statsWidget != null) {
                final Object rawStats = OwViewerSessionKernel.invokeOptional(
                        statsWidget, profile.statisticsGetMethod(), new Class<?>[0], new Object[0]);
                statsText = OwViewerSessionKernel.asString(rawStats);
            }
            if (statsText.isBlank()) {
                statsText = formatFallbackStatistics(
                        canvasWidth, canvasHeight, parameterCount, partCount, drawableCount, offscreenCount);
            }

            Integer maxOffscreenDepth = null;
            if (profile.offscreenDepthSupported()) {
                maxOffscreenDepth = resolveMaxOffscreenDepth(statsWidget, parts, offscreenViews, offscreenCount);
            }
            return new ModelStatisticsSnapshot(
                    statsText,
                    canvasWidth,
                    canvasHeight,
                    parameterCount,
                    partCount,
                    drawableCount,
                    offscreenCount,
                    maxOffscreenDepth,
                    profile.offscreenDepthSupported());
        });
    }

    @Override
    public RenderOrderSnapshot readRenderOrder() {
        return OwViewerSessionKernel.onHostThread(OP_READ_RENDER_ORDER, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            if (!profile.renderOrderSupported() || profile.coreModelGetRenderOrdersMethod() == null) {
                return new RenderOrderSnapshot(false, List.of(), ERR_RENDER_ORDER_UNSUPPORTED);
            }
            final Object sdkModel =
                    OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelSdkGetCoreModelMethod());
            if (sdkModel == null) {
                return new RenderOrderSnapshot(true, List.of(), "");
            }
            final Object rawRenderOrders =
                    OwViewerSessionKernel.invokeZeroArgOrNull(sdkModel, profile.coreModelGetRenderOrdersMethod());
            if (!(rawRenderOrders instanceof int[] renderOrders)) {
                return new RenderOrderSnapshot(true, List.of(), "");
            }
            final Object drawables =
                    OwViewerSessionKernel.invokeZeroArgOrNull(sdkModel, profile.coreModelGetDrawablesMethod());
            final Object offscreens = profile.coreModelGetOffscreenViewsMethod() == null
                    ? null
                    : OwViewerSessionKernel.invokeZeroArgOrNull(sdkModel, profile.coreModelGetOffscreenViewsMethod());
            final Object parts = OwViewerSessionKernel.invokeZeroArgOrNull(sdkModel, profile.coreModelGetPartsMethod());

            final int drawableLen = arrayLength(drawables);
            final int offscreenLen = arrayLength(offscreens);
            final int partLen = arrayLength(parts);
            final List<RenderOrderEntry> entries = new ArrayList<>(renderOrders.length);
            for (int index = 0; index < renderOrders.length; index++) {
                final int order = renderOrders[index];
                if (index < drawableLen) {
                    final Object drawable = Array.get(drawables, index);
                    final String id = drawable == null
                            ? ""
                            : OwViewerSessionKernel.asString(
                                    OwViewerSessionKernel.invokeZeroArgOrNull(drawable, profile.coreItemGetIdMethod()));
                    entries.add(new RenderOrderEntry(index, id, RenderOrderItemType.DRAWABLE, order));
                } else {
                    final int offscreenIndex = index - drawableLen;
                    String partId = "";
                    if (offscreenIndex >= 0 && offscreenIndex < offscreenLen && offscreens != null) {
                        final Object offscreen = Array.get(offscreens, offscreenIndex);
                        final Integer partIndex =
                                offscreen == null || profile.coreOffscreenGetRefPartIndexMethod() == null
                                        ? null
                                        : OwViewerSessionKernel.asInteger(OwViewerSessionKernel.invokeZeroArgOrNull(
                                                offscreen, profile.coreOffscreenGetRefPartIndexMethod()));
                        if (partIndex != null && partIndex >= 0 && partIndex < partLen && parts != null) {
                            final Object part = Array.get(parts, partIndex);
                            partId = part == null
                                    ? ""
                                    : OwViewerSessionKernel.asString(OwViewerSessionKernel.invokeZeroArgOrNull(
                                            part, profile.coreItemGetIdMethod()));
                        }
                    }
                    entries.add(new RenderOrderEntry(index, partId, RenderOrderItemType.OFFSCREEN, order));
                }
            }
            return new RenderOrderSnapshot(true, entries, "");
        });
    }

    static Object resolveStatisticsWidget(
            final NativeOwWindowController.LiveOwSession session, final OwPreviewDiagnosticsHostProfile profile) {
        if (session == null || session.viewer() == null) {
            return null;
        }
        final Object mainFrame =
                OwViewerSessionKernel.invokeZeroArgOrNull(session.viewer(), profile.viewerMainFrameGetter());
        final Object settingWidget =
                OwViewerSessionKernel.invokeZeroArgOrNull(mainFrame, profile.mainFrameSettingGetter());
        final Object curSetting =
                OwViewerSessionKernel.invokeZeroArgOrNull(settingWidget, profile.settingWidgetCurSettingGetter());
        final Object settingView =
                OwViewerSessionKernel.invokeZeroArgOrNull(curSetting, profile.settingHolderWidgetGetter());
        if (settingView == null) {
            return null;
        }
        final Object fromGetter = profile.modelSettingStatisticsGetter() == null
                ? null
                : OwViewerSessionKernel.invokeZeroArgOrNull(settingView, profile.modelSettingStatisticsGetter());
        if (fromGetter != null) {
            return fromGetter;
        }
        return OwViewerSessionKernel.readFieldOrNull(settingView, profile.modelSettingStatisticsField());
    }

    private int resolveMaxOffscreenDepth(
            final Object statsWidget, final Object parts, final Object offscreenViews, final int offscreenCount) {
        if (offscreenViews == null || !offscreenViews.getClass().isArray() || offscreenCount <= 0) {
            return 0;
        }
        if (statsWidget != null && profile.statisticsGetOffscreenDepthMethod() != null) {
            int maxDepth = 0;
            for (int i = 0; i < offscreenCount; i++) {
                final Object view = Array.get(offscreenViews, i);
                if (view == null) {
                    continue;
                }
                final Object depthRaw = OwViewerSessionKernel.invokeSingleArgByName(
                        statsWidget, profile.statisticsGetOffscreenDepthMethod(), view);
                if (depthRaw instanceof Number n) {
                    maxDepth = Math.max(maxDepth, n.intValue());
                }
            }
            return maxDepth;
        }
        return computeOffscreenDepthFromCore(parts, offscreenViews, offscreenCount);
    }

    private int computeOffscreenDepthFromCore(
            final Object parts, final Object offscreenViews, final int offscreenCount) {
        if (parts == null
                || !parts.getClass().isArray()
                || profile.coreOffscreenGetRefPartIndexMethod() == null
                || profile.corePartGetOffscreenIndicesMethod() == null) {
            return 0;
        }
        final int partCount = Array.getLength(parts);
        if (partCount <= 0) {
            return 0;
        }
        int maxDepth = 0;
        for (int i = 0; i < offscreenCount; i++) {
            final Object view = Array.get(offscreenViews, i);
            if (view == null) {
                continue;
            }
            final Integer refPartIndex = OwViewerSessionKernel.asInteger(
                    OwViewerSessionKernel.invokeZeroArgOrNull(view, profile.coreOffscreenGetRefPartIndexMethod()));
            if (refPartIndex == null || refPartIndex < 0 || refPartIndex >= partCount) {
                continue;
            }
            final boolean[] visited = new boolean[partCount];
            int depth = 0;
            int current = refPartIndex;
            while (current >= 0 && current < partCount && !visited[current]) {
                visited[current] = true;
                final Object part = Array.get(parts, current);
                if (part == null) {
                    break;
                }
                final Integer offscreenIndex = OwViewerSessionKernel.asInteger(
                        OwViewerSessionKernel.invokeZeroArgOrNull(part, profile.corePartGetOffscreenIndicesMethod()));
                if (offscreenIndex != null && offscreenIndex >= 0) {
                    depth++;
                }
                final Integer parentIndex = OwViewerSessionKernel.asInteger(
                        OwViewerSessionKernel.invokeZeroArgOrNull(part, profile.corePartGetParentPartIndexMethod()));
                current = parentIndex == null ? -1 : parentIndex;
            }
            maxDepth = Math.max(maxDepth, depth);
        }
        return maxDepth;
    }

    private static int intOrZero(final Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static int arrayLength(final Object array) {
        return array != null && array.getClass().isArray() ? Array.getLength(array) : 0;
    }

    private static String formatFallbackStatistics(
            final int canvasWidth,
            final int canvasHeight,
            final int parameterCount,
            final int partCount,
            final int drawableCount,
            final int offscreenCount) {
        return "Canvas: "
                + canvasWidth
                + "x"
                + canvasHeight
                + "\nParameters: "
                + parameterCount
                + "\nParts: "
                + partCount
                + "\nDrawables: "
                + drawableCount
                + "\nOffscreen: "
                + offscreenCount;
    }
}
