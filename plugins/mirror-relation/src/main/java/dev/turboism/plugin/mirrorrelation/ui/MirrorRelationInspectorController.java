package dev.turboism.plugin.mirrorrelation.ui;

import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper.ActiveRelation;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import java.util.List;
import java.util.Optional;
import javax.swing.SwingUtilities;

/** Handles inspector rendering and interactive field updates for mirror relations. */
public final class MirrorRelationInspectorController {

    /** Callbacks into plugin state and actions needed by the inspector controller. */
    public interface Host {
        /**
         * Looks up an active relation by model and relation identifier.
         *
         * @param modelGuid model identifier
         * @param relationId relation identifier
         * @return matching active relation, or {@code null} if not found
         */
        ActiveRelation findActive(String modelGuid, String relationId);

        /**
         * Returns the mirror relation service.
         *
         * @return object mirror relation service
         */
        ObjectMirrorRelationService mirrorService();

        /**
         * Returns the plugin localization bundle.
         *
         * @return localization helper
         */
        PluginLocalization i18n();

        /**
         * Enables or disables synchronization for the specified relation.
         *
         * @param modelGuid model identifier
         * @param relationId relation identifier
         * @param enabled {@code true} to enable, {@code false} to pause
         */
        void setRelationEnabled(String modelGuid, String relationId, boolean enabled);

        /**
         * Runs an explicit one-shot mirror sync in the given direction.
         *
         * @param modelGuid model identifier
         * @param relationId relation identifier
         * @param direction synchronization direction
         */
        void runExplicitSync(String modelGuid, String relationId, MirrorDirection direction);

        /**
         * Opens the edit dialog for the specified relation.
         *
         * @param modelGuid model identifier
         * @param relationId relation identifier
         */
        void openEditDialog(String modelGuid, String relationId);

        /**
         * Prompts for confirmation and unbinds the specified relation.
         *
         * @param modelGuid model identifier
         * @param relationId relation identifier
         */
        void confirmAndUnbind(String modelGuid, String relationId);

        /**
         * Applies and persists an updated relation definition.
         *
         * @param active active relation entry to update
         * @param updated replacement relation definition
         */
        void commitDefinitionUpdate(ActiveRelation active, MirrorRelationDefinition updated);

        /**
         * Remembers the user's preferred mirror axis for future dialogs.
         *
         * @param axis mirror axis specification to remember
         */
        void rememberAxisPreference(MirrorAxisSpec axis);
    }

    private final Host host;

    /**
     * Creates an inspector controller backed by the given host callbacks.
     *
     * @param host callbacks into plugin state and actions
     */
    public MirrorRelationInspectorController(final Host host) {
        this.host = host;
    }

    /**
     * Builds the declarative inspector view for the given relation.
     *
     * @param modelGuid model identifier
     * @param relationId relation identifier
     * @return inspector panel view, or empty if the relation is not active
     */
    public Optional<PanelView> buildRelationInspector(final String modelGuid, final String relationId) {
        final ActiveRelation active = host.findActive(modelGuid, relationId);
        if (active == null) {
            return Optional.empty();
        }
        final MirrorRelationDefinition def = active.definition;
        final String leftName = MirrorRelationModelHelper.resolveEndpointName(
                host.mirrorService(), modelGuid, def.kind(), def.leftGuid(), def.leftId());
        final String rightName = MirrorRelationModelHelper.resolveEndpointName(
                host.mirrorService(), modelGuid, def.kind(), def.rightGuid(), def.rightId());
        return Optional.of(MirrorRelationInspectorView.build(
                def, active.health, active.healthMessage, leftName, rightName, host.i18n()));
    }

    /**
     * Handles an interactive action triggered from the mirror relation inspector.
     *
     * @param modelGuid model identifier
     * @param relationId relation identifier
     * @param actionId inspector action identifier
     * @param event optional UI action event payload
     */
    public void handleInspectorAction(
            final String modelGuid,
            final String relationId,
            final String actionId,
            final Optional<UiActionEvent> event) {
        final ActiveRelation active = host.findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        final MirrorRelationDefinition def = active.definition;
        final ObjectMirrorRelationService mirrorService = host.mirrorService();
        switch (actionId) {
            case MirrorRelationInspectorView.ACTION_RENAME -> {
                final String nextName =
                        MirrorRelationModelHelper.textPayload(event).trim();
                if (!nextName.isEmpty() && !nextName.equals(def.displayName())) {
                    host.commitDefinitionUpdate(
                            active,
                            MirrorRelationModelHelper.withUpdatedFields(
                                    def,
                                    nextName,
                                    def.axis(),
                                    def.vertexMapAtoB(),
                                    def.defaultParamPolicy(),
                                    def.channels(),
                                    def.enabled()));
                }
            }
            case MirrorRelationInspectorView.ACTION_TOGGLE_ENABLED ->
                host.setRelationEnabled(
                        modelGuid, relationId, MirrorRelationModelHelper.togglePayload(event, !def.enabled()));
            case MirrorRelationInspectorView.ACTION_SELECT_LEFT -> {
                if (mirrorService.isAvailable()) {
                    mirrorService.selectTargets(modelGuid, List.of(def.leftGuid()));
                }
            }
            case MirrorRelationInspectorView.ACTION_SELECT_RIGHT -> {
                if (mirrorService.isAvailable()) {
                    mirrorService.selectTargets(modelGuid, List.of(def.rightGuid()));
                }
            }
            case MirrorRelationInspectorView.ACTION_SELECT_BOTH -> {
                if (mirrorService.isAvailable()) {
                    mirrorService.selectTargets(modelGuid, List.of(def.leftGuid(), def.rightGuid()));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_MODE -> {
                final MirrorAxisMode nextMode =
                        MirrorRelationModelHelper.parseAxisMode(MirrorRelationModelHelper.selectionPayload(event));
                if (nextMode != null && nextMode != def.axis().mode()) {
                    final boolean mirrorPos = def.axis().mirrorPosition();
                    final MirrorAxisSpec nextAxis =
                            switch (nextMode) {
                                case CANVAS_X_ZERO -> MirrorAxisSpec.canvasVertical();
                                case CANVAS_Y_ZERO -> MirrorAxisSpec.canvasHorizontal();
                                case OBJECT_MIDPOINT_X -> MirrorAxisSpec.midpointVertical();
                                case OBJECT_MIDPOINT_Y -> MirrorAxisSpec.midpointHorizontal();
                                case CUSTOM ->
                                    MirrorAxisSpec.custom(
                                            def.axis().pivotX(),
                                            def.axis().pivotY(),
                                            def.axis().angleRadians());
                            };
                    applyAxisChange(active, nextAxis.withMirrorPosition(mirrorPos));
                }
            }
            case MirrorRelationInspectorView.ACTION_MIRROR_POSITION -> {
                final boolean nextMirrorPos = MirrorRelationModelHelper.togglePayload(
                        event, !def.axis().mirrorPosition());
                if (nextMirrorPos != def.axis().mirrorPosition()) {
                    applyAxisChange(active, def.axis().withMirrorPosition(nextMirrorPos));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_PIVOT_X -> {
                final Float parsed =
                        MirrorRelationModelHelper.parseFiniteFloat(MirrorRelationModelHelper.textPayload(event));
                if (parsed != null) {
                    applyAxisChange(
                            active,
                            MirrorAxisSpec.custom(
                                            parsed,
                                            def.axis().pivotY(),
                                            def.axis().angleRadians())
                                    .withMirrorPosition(def.axis().mirrorPosition()));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_PIVOT_Y -> {
                final Float parsed =
                        MirrorRelationModelHelper.parseFiniteFloat(MirrorRelationModelHelper.textPayload(event));
                if (parsed != null) {
                    applyAxisChange(
                            active,
                            MirrorAxisSpec.custom(
                                            def.axis().pivotX(),
                                            parsed,
                                            def.axis().angleRadians())
                                    .withMirrorPosition(def.axis().mirrorPosition()));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_ANGLE -> {
                final Float parsed =
                        MirrorRelationModelHelper.parseFiniteFloat(MirrorRelationModelHelper.textPayload(event));
                if (parsed != null) {
                    applyAxisChange(
                            active,
                            MirrorAxisSpec.custom(
                                            def.axis().pivotX(), def.axis().pivotY(), Math.toRadians(parsed))
                                    .withMirrorPosition(def.axis().mirrorPosition()));
                }
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_GEOMETRY -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = MirrorRelationModelHelper.togglePayload(event, !ch.geometry());
                host.commitDefinitionUpdate(
                        active,
                        MirrorRelationModelHelper.withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(next, ch.opacity(), ch.drawOrder(), ch.blendShapes()),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_OPACITY -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = MirrorRelationModelHelper.togglePayload(event, !ch.opacity());
                host.commitDefinitionUpdate(
                        active,
                        MirrorRelationModelHelper.withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(ch.geometry(), next, ch.drawOrder(), ch.blendShapes()),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_DRAW_ORDER -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = MirrorRelationModelHelper.togglePayload(event, !ch.drawOrder());
                host.commitDefinitionUpdate(
                        active,
                        MirrorRelationModelHelper.withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(ch.geometry(), ch.opacity(), next, ch.blendShapes()),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_BLENDSHAPES -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = MirrorRelationModelHelper.togglePayload(event, !ch.blendShapes());
                host.commitDefinitionUpdate(
                        active,
                        MirrorRelationModelHelper.withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(ch.geometry(), ch.opacity(), ch.drawOrder(), next),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_DEFAULT_POLICY -> {
                final MirrorDefaultParamPolicy nextPolicy =
                        MirrorRelationModelHelper.parseDefaultPolicy(MirrorRelationModelHelper.selectionPayload(event));
                if (nextPolicy != null && nextPolicy != def.defaultParamPolicy()) {
                    host.commitDefinitionUpdate(
                            active,
                            MirrorRelationModelHelper.withUpdatedFields(
                                    def,
                                    def.displayName(),
                                    def.axis(),
                                    def.vertexMapAtoB(),
                                    nextPolicy,
                                    def.channels(),
                                    def.enabled()));
                }
            }
            case MirrorRelationInspectorView.ACTION_SYNC_AB ->
                host.runExplicitSync(modelGuid, relationId, MirrorDirection.LEFT_TO_RIGHT);
            case MirrorRelationInspectorView.ACTION_SYNC_BA ->
                host.runExplicitSync(modelGuid, relationId, MirrorDirection.RIGHT_TO_LEFT);
            case MirrorRelationInspectorView.ACTION_OPEN_DIALOG ->
                SwingUtilities.invokeLater(() -> host.openEditDialog(modelGuid, relationId));
            case MirrorRelationInspectorView.ACTION_UNBIND ->
                SwingUtilities.invokeLater(() -> host.confirmAndUnbind(modelGuid, relationId));
            default -> {}
        }
    }

    private void applyAxisChange(final ActiveRelation active, final MirrorAxisSpec nextAxis) {
        final MirrorRelationDefinition def = active.definition;
        final ObjectMirrorRelationService mirrorService = host.mirrorService();
        List<Integer> nextVertexMap = def.vertexMapAtoB();
        if (mirrorService.isAvailable()) {
            final MirrorRelationTarget left = MirrorRelationModelHelper.resolveTargetOrPlaceholder(
                    mirrorService, def.modelGuid(), def.kind(), def.leftGuid(), def.leftId());
            final MirrorRelationTarget right = MirrorRelationModelHelper.resolveTargetOrPlaceholder(
                    mirrorService, def.modelGuid(), def.kind(), def.rightGuid(), def.rightId());
            final TopologyCheckResult check = mirrorService.validateTopology(def.modelGuid(), left, right, nextAxis);
            if (check.compatible() && !check.vertexMapAtoB().isEmpty()) {
                nextVertexMap = check.vertexMapAtoB();
            }
        }
        host.commitDefinitionUpdate(
                active,
                MirrorRelationModelHelper.withUpdatedFields(
                        def,
                        def.displayName(),
                        nextAxis,
                        nextVertexMap,
                        def.defaultParamPolicy(),
                        def.channels(),
                        def.enabled()));
        host.rememberAxisPreference(nextAxis);
    }
}
