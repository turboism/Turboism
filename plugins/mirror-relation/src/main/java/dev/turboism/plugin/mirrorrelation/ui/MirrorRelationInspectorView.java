package dev.turboism.plugin.mirrorrelation.ui;

import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Builds the declarative Inspector palette panel shown when a Mirror Relation node is selected in
 * Cubism's Parts tree.
 */
public final class MirrorRelationInspectorView {

    /** Inspector action ID for renaming the mirror relation. */
    public static final String ACTION_RENAME = "inspector.rename";
    /** Inspector action ID for toggling whether the relation is enabled. */
    public static final String ACTION_TOGGLE_ENABLED = "inspector.toggle-enabled";
    /** Inspector action ID for selecting the left endpoint object. */
    public static final String ACTION_SELECT_LEFT = "inspector.select-left";
    /** Inspector action ID for selecting the right endpoint object. */
    public static final String ACTION_SELECT_RIGHT = "inspector.select-right";
    /** Inspector action ID for selecting both endpoint objects. */
    public static final String ACTION_SELECT_BOTH = "inspector.select-both";
    /** Inspector action ID for changing the mirror axis mode. */
    public static final String ACTION_AXIS_MODE = "inspector.axis-mode";
    /** Inspector action ID for toggling position mirroring along the axis. */
    public static final String ACTION_MIRROR_POSITION = "inspector.mirror-position";
    /** Inspector action ID for editing the custom axis pivot X coordinate. */
    public static final String ACTION_AXIS_PIVOT_X = "inspector.axis-pivot-x";
    /** Inspector action ID for editing the custom axis pivot Y coordinate. */
    public static final String ACTION_AXIS_PIVOT_Y = "inspector.axis-pivot-y";
    /** Inspector action ID for editing the custom axis angle in degrees. */
    public static final String ACTION_AXIS_ANGLE = "inspector.axis-angle";
    /** Inspector action ID for toggling geometry channel synchronization. */
    public static final String ACTION_CHANNEL_GEOMETRY = "inspector.channel-geometry";
    /** Inspector action ID for toggling opacity channel synchronization. */
    public static final String ACTION_CHANNEL_OPACITY = "inspector.channel-opacity";
    /** Inspector action ID for toggling draw-order channel synchronization. */
    public static final String ACTION_CHANNEL_DRAW_ORDER = "inspector.channel-draw-order";
    /** Inspector action ID for toggling blend-shape channel synchronization. */
    public static final String ACTION_CHANNEL_BLENDSHAPES = "inspector.channel-blendshapes";
    /** Inspector action ID for changing the default parameter mapping policy. */
    public static final String ACTION_DEFAULT_POLICY = "inspector.default-policy";
    /** Inspector action ID for syncing from endpoint A to endpoint B. */
    public static final String ACTION_SYNC_AB = "inspector.sync-a-to-b";
    /** Inspector action ID for syncing from endpoint B to endpoint A. */
    public static final String ACTION_SYNC_BA = "inspector.sync-b-to-a";
    /** Inspector action ID for opening the full mirror relation edit dialog. */
    public static final String ACTION_OPEN_DIALOG = "inspector.open-dialog";
    /** Inspector action ID for unbinding the mirror relation. */
    public static final String ACTION_UNBIND = "inspector.unbind";

    private static final String CONTROL_NAME = "mirror.inspector.name";
    private static final String CONTROL_ENABLED = "mirror.inspector.enabled";
    private static final String CONTROL_SELECT_LEFT = "mirror.inspector.selectLeft";
    private static final String CONTROL_SELECT_RIGHT = "mirror.inspector.selectRight";
    private static final String CONTROL_SELECT_BOTH = "mirror.inspector.selectBoth";
    private static final String CONTROL_AXIS_MODE = "mirror.inspector.axisMode";
    private static final String CONTROL_MIRROR_POSITION = "mirror.inspector.mirrorPosition";
    private static final String CONTROL_AXIS_PIVOT_X = "mirror.inspector.pivotX";
    private static final String CONTROL_AXIS_PIVOT_Y = "mirror.inspector.pivotY";
    private static final String CONTROL_AXIS_ANGLE = "mirror.inspector.angle";
    private static final String CONTROL_CH_GEOMETRY = "mirror.inspector.chGeometry";
    private static final String CONTROL_CH_OPACITY = "mirror.inspector.chOpacity";
    private static final String CONTROL_CH_DRAW_ORDER = "mirror.inspector.chDrawOrder";
    private static final String CONTROL_CH_BLENDSHAPES = "mirror.inspector.chBlendShapes";
    private static final String CONTROL_DEFAULT_POLICY = "mirror.inspector.defaultPolicy";
    private static final String CONTROL_SYNC_AB = "mirror.inspector.syncAB";
    private static final String CONTROL_SYNC_BA = "mirror.inspector.syncBA";
    private static final String CONTROL_OPEN_DIALOG = "mirror.inspector.openDialog";
    private static final String CONTROL_UNBIND = "mirror.inspector.unbind";

    private static final String COORD_FORMAT = "%.1f";

    private MirrorRelationInspectorView() {}

    /**
     * Renders an immutable Inspector view reflecting live state for one Mirror Relation.
     *
     * @param def mirror relation definition
     * @param health current relation health status
     * @param healthMessage optional diagnostic message describing the health state
     * @param leftLabel display label for the left endpoint
     * @param rightLabel display label for the right endpoint
     * @param i18n plugin localization bundle
     * @return declarative inspector panel view
     */
    public static PanelView build(
            final MirrorRelationDefinition def,
            final MirrorRelationHealthStatus health,
            final String healthMessage,
            final String leftLabel,
            final String rightLabel,
            final PluginLocalization i18n) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(health, "health");
        Objects.requireNonNull(i18n, "i18n");

        final PanelView basicSection = buildBasicSection(def, health, healthMessage, i18n);
        final PanelView objectsSection = buildObjectsSection(def, leftLabel, rightLabel, i18n);
        final PanelView axisSection = buildAxisSection(def.axis(), i18n);
        final PanelView channelsSection = buildChannelsSection(def.kind(), def.channels(), i18n);
        final PanelView paramsSection = buildParametersSection(def, i18n);
        final PanelView actionsSection = buildActionsSection(i18n);

        return PanelView.column(
                basicSection, objectsSection, axisSection, channelsSection, paramsSection, actionsSection);
    }

    private static PanelView buildBasicSection(
            final MirrorRelationDefinition def,
            final MirrorRelationHealthStatus health,
            final String healthMessage,
            final PluginLocalization i18n) {
        final List<PanelView> items = new ArrayList<>();
        items.add(PanelView.textInput(CONTROL_NAME, i18n.text("dialog.displayName"), def.displayName(), ACTION_RENAME));
        items.add(PanelView.spaceBetween(
                PanelView.text(i18n.text("inspector.header.kind"), true), PanelView.text(kindLabel(def.kind(), i18n))));
        items.add(PanelView.spaceBetween(
                PanelView.text(i18n.text("inspector.header.status"), true),
                PanelView.text(statusLabel(def.enabled(), health, i18n))));
        if (healthMessage != null && !healthMessage.isBlank()) {
            items.add(PanelView.text(healthMessage, true));
        }
        items.add(PanelView.toggle(CONTROL_ENABLED, i18n.text("dialog.enabled"), def.enabled(), ACTION_TOGGLE_ENABLED));
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.basic"), true, items.toArray(PanelView[]::new));
    }

    private static PanelView buildObjectsSection(
            final MirrorRelationDefinition def,
            final String leftLabel,
            final String rightLabel,
            final PluginLocalization i18n) {
        final String leftText = formatEndpoint("A", leftLabel, def.leftId());
        final String rightText = formatEndpoint("B", rightLabel, def.rightId());
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.objects"),
                true,
                PanelView.spaceBetween(
                        PanelView.text(leftText),
                        PanelView.button(
                                CONTROL_SELECT_LEFT, i18n.text("inspector.action.selectA"), ACTION_SELECT_LEFT)),
                PanelView.spaceBetween(
                        PanelView.text(rightText),
                        PanelView.button(
                                CONTROL_SELECT_RIGHT, i18n.text("inspector.action.selectB"), ACTION_SELECT_RIGHT)),
                PanelView.button(CONTROL_SELECT_BOTH, i18n.text("inspector.action.selectBoth"), ACTION_SELECT_BOTH));
    }

    private static PanelView buildAxisSection(final MirrorAxisSpec axis, final PluginLocalization i18n) {
        final List<PanelView.Option> axisOptions = List.of(
                PanelView.option(MirrorAxisMode.OBJECT_MIDPOINT_X.name(), i18n.text("axis.midpointX")),
                PanelView.option(MirrorAxisMode.OBJECT_MIDPOINT_Y.name(), i18n.text("axis.midpointY")),
                PanelView.option(MirrorAxisMode.CUSTOM.name(), i18n.text("axis.custom")));
        final MirrorAxisMode displayMode =
                switch (axis.mode()) {
                    case CANVAS_X_ZERO -> MirrorAxisMode.OBJECT_MIDPOINT_X;
                    case CANVAS_Y_ZERO -> MirrorAxisMode.OBJECT_MIDPOINT_Y;
                    case OBJECT_MIDPOINT_X, OBJECT_MIDPOINT_Y, CUSTOM -> axis.mode();
                };
        final List<PanelView> items = new ArrayList<>();
        items.add(PanelView.select(
                CONTROL_AXIS_MODE, i18n.text("axis.label"), axisOptions, displayMode.name(), ACTION_AXIS_MODE));
        items.add(PanelView.toggle(
                CONTROL_MIRROR_POSITION,
                i18n.text("inspector.axis.mirrorPosition"),
                axis.mirrorPosition(),
                ACTION_MIRROR_POSITION));
        if (axis.mode() == MirrorAxisMode.CUSTOM) {
            items.add(PanelView.textInput(
                    CONTROL_AXIS_PIVOT_X,
                    i18n.text("axis.customPivotX"),
                    formatNumber(axis.pivotX()),
                    ACTION_AXIS_PIVOT_X));
            items.add(PanelView.textInput(
                    CONTROL_AXIS_PIVOT_Y,
                    i18n.text("axis.customPivotY"),
                    formatNumber(axis.pivotY()),
                    ACTION_AXIS_PIVOT_Y));
            items.add(PanelView.textInput(
                    CONTROL_AXIS_ANGLE,
                    i18n.text("axis.customAngle"),
                    formatNumber(Math.toDegrees(axis.angleRadians())),
                    ACTION_AXIS_ANGLE));
        }
        return PanelView.collapsibleSection(i18n.text("inspector.section.axis"), true, items.toArray(PanelView[]::new));
    }

    private static PanelView buildChannelsSection(
            final MirrorObjectKind kind, final MirrorSyncChannels channels, final PluginLocalization i18n) {
        final List<PanelView> items = new ArrayList<>();
        items.add(PanelView.toggle(
                CONTROL_CH_GEOMETRY, i18n.text("channel.geometry"), channels.geometry(), ACTION_CHANNEL_GEOMETRY));
        items.add(PanelView.toggle(
                CONTROL_CH_OPACITY, i18n.text("channel.opacity"), channels.opacity(), ACTION_CHANNEL_OPACITY));
        if (kind == MirrorObjectKind.ART_MESH) {
            items.add(PanelView.toggle(
                    CONTROL_CH_DRAW_ORDER,
                    i18n.text("channel.drawOrder"),
                    channels.drawOrder(),
                    ACTION_CHANNEL_DRAW_ORDER));
        }
        items.add(PanelView.toggle(
                CONTROL_CH_BLENDSHAPES,
                i18n.text("channel.blendShapes"),
                channels.blendShapes(),
                ACTION_CHANNEL_BLENDSHAPES));
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.channels"), true, items.toArray(PanelView[]::new));
    }

    private static PanelView buildParametersSection(final MirrorRelationDefinition def, final PluginLocalization i18n) {
        final List<PanelView.Option> policyOptions = List.of(
                PanelView.option(
                        MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME.name(), i18n.text("defaultPolicy.autoPairOrSame")),
                PanelView.option(MirrorDefaultParamPolicy.SAME_PARAMETER.name(), i18n.text("defaultPolicy.sameParam")),
                PanelView.option(
                        MirrorDefaultParamPolicy.AUTO_CREATE_COUNTERPART.name(),
                        i18n.text("defaultPolicy.autoCreate")));
        final List<PanelView> items = new ArrayList<>();
        items.add(PanelView.select(
                CONTROL_DEFAULT_POLICY,
                i18n.text("defaultPolicy.label"),
                policyOptions,
                def.defaultParamPolicy().name(),
                ACTION_DEFAULT_POLICY));
        items.add(PanelView.separator());
        if (def.parameterRules().isEmpty()) {
            items.add(PanelView.text(i18n.text("inspector.param.empty"), true));
        } else {
            for (final MirrorParameterRule rule : def.parameterRules()) {
                items.add(PanelView.text(formatRuleLine(rule, i18n), rule.mode() == MirrorParameterMode.UNMAPPED));
            }
        }
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.parameters"), true, items.toArray(PanelView[]::new));
    }

    private static PanelView buildActionsSection(final PluginLocalization i18n) {
        return PanelView.collapsibleSection(
                i18n.text("inspector.section.actions"),
                true,
                PanelView.row(
                        PanelView.button(CONTROL_SYNC_AB, i18n.text("inspector.action.syncAtoB"), ACTION_SYNC_AB),
                        PanelView.button(CONTROL_SYNC_BA, i18n.text("inspector.action.syncBtoA"), ACTION_SYNC_BA)),
                PanelView.button(CONTROL_OPEN_DIALOG, i18n.text("inspector.action.openDialog"), ACTION_OPEN_DIALOG),
                PanelView.button(CONTROL_UNBIND, i18n.text("inspector.action.unbind"), ACTION_UNBIND));
    }

    private static String formatEndpoint(final String side, final String displayName, final String objectId) {
        final String label = (displayName == null || displayName.isBlank()) ? objectId : displayName;
        if (objectId == null || objectId.isBlank() || objectId.equals(label)) {
            return side + ": " + label;
        }
        return side + ": " + label + " (" + objectId + ")";
    }

    private static String formatRuleLine(final MirrorParameterRule rule, final PluginLocalization i18n) {
        if (rule.mode() == MirrorParameterMode.UNMAPPED) {
            return rule.sourceParameterId() + " [" + i18n.text("inspector.param.unmappedTag") + "]";
        }
        final String target =
                rule.mode() == MirrorParameterMode.SAME_PARAMETER ? rule.sourceParameterId() : rule.targetParameterId();
        final String suffix = rule.invertValues() ? " [" + i18n.text("inspector.param.invertedTag") + "]" : "";
        return rule.sourceParameterId() + " <-> " + target + suffix;
    }

    private static String kindLabel(final MirrorObjectKind kind, final PluginLocalization i18n) {
        return switch (kind) {
            case ART_MESH -> i18n.text("inspector.kind.artMesh");
            case WARP_DEFORMER -> i18n.text("inspector.kind.warpDeformer");
            case ROTATION_DEFORMER -> i18n.text("inspector.kind.rotationDeformer");
        };
    }

    private static String statusLabel(
            final boolean enabled, final MirrorRelationHealthStatus health, final PluginLocalization i18n) {
        return switch (health) {
            case HEALTHY -> enabled ? i18n.text("inspector.status.active") : i18n.text("inspector.status.paused");
            case PAUSED -> i18n.text("inspector.status.paused");
            case TOPOLOGY_MISMATCH -> i18n.text("inspector.status.topologyBroken");
            case MISSING_LEFT, MISSING_RIGHT -> i18n.text("inspector.status.missing");
        };
    }

    private static String formatNumber(final double value) {
        return String.format(Locale.ROOT, COORD_FORMAT, value);
    }
}
