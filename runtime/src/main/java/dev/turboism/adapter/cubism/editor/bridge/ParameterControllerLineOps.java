package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Validation, pre-flight resolution, and native host mutation helpers for Parameter Controller
 * line operations ({@code convert-to-line}, {@code split-line}, {@code reverse-line-direction}).
 */
final class ParameterControllerLineOps {

    record PreparedConvertToLine(
            Object groupSet,
            Object startMarker,
            Object endMarker,
            Object trackGuid,
            Object startPoint,
            Object endPoint,
            String name,
            boolean standAlone,
            List<ParameterId> desiredParams) {}

    record PreparedSplitLine(
            Object groupSet,
            Object lineMarker,
            Object trackGuid,
            Object startPoint,
            Object endPoint,
            String baseName,
            boolean standAlone,
            List<ParameterId> controlParams) {}

    record PreparedReverseLine(
            Object groupSet,
            Object lineMarker,
            Object trackGuid,
            Object startPoint,
            Object endPoint,
            String name,
            boolean standAlone,
            List<ParameterId> controlParams,
            Optional<Color> pointColor,
            Boolean selectLock,
            ParameterControllerTargetTracking existingTracking,
            Object targetMarker) {}

    private final ParameterControllerHostSupport bridge;

    ParameterControllerLineOps(final ParameterControllerHostSupport hostSupport) {
        this.bridge = Objects.requireNonNull(hostSupport, "hostSupport");
    }

    void validateConvertToLineArgs(
            final String startControllerGuid,
            final String endControllerGuid,
            final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(startControllerGuid, "startControllerGuid");
        Objects.requireNonNull(endControllerGuid, "endControllerGuid");
        if (startControllerGuid.isBlank() || endControllerGuid.isBlank()) {
            throw new IllegalArgumentException("startControllerGuid and endControllerGuid must be non-blank.");
        }
        if (startControllerGuid.equals(endControllerGuid)) {
            throw new IllegalArgumentException(
                    "startControllerGuid and endControllerGuid must reference two distinct controllers.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedConvertToLine prepareConvertToLine(
            final VerifiedMemberResolver resolver,
            final Object track,
            final String startControllerGuid,
            final String endControllerGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object startMarker = bridge.findMarkerByGuid(resolver, groupSet, startControllerGuid);
        if (startMarker == null) {
            throw new NoSuchElementException("Start parameter controller marker not found: " + startControllerGuid);
        }
        final Object endMarker = bridge.findMarkerByGuid(resolver, groupSet, endControllerGuid);
        if (endMarker == null) {
            throw new NoSuchElementException("End parameter controller marker not found: " + endControllerGuid);
        }
        if (!bridge.handles().paramCtrlSingleMarkerClass().isInstance(startMarker)
                || !bridge.handles().paramCtrlSingleMarkerClass().isInstance(endMarker)) {
            throw new IllegalArgumentException(
                    "Converting to a line controller requires two SINGLE_POINT controllers.");
        }
        final Object trackGuid = bridge.handles().paramCtrlMarkerTrackGuid().invoke(startMarker);
        final Object startPointGuid =
                bridge.handles().paramCtrlSingleMarkerPointGuid().invoke(startMarker);
        final Object endPointGuid =
                bridge.handles().paramCtrlSingleMarkerPointGuid().invoke(endMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint = endPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException(
                    "Unable to resolve native start/end controller points for line conversion.");
        }
        final String name =
                bridge.stringOrEmpty(bridge.handles().paramCtrlMarkerName().invoke(startMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(bridge.handles().paramCtrlMarkerStandAlone().invoke(startMarker));
        final Set<ParameterId> mergedParams = new LinkedHashSet<>(bridge.readControlParamIds(resolver, startMarker));
        mergedParams.addAll(bridge.readControlParamIds(resolver, endMarker));
        return new PreparedConvertToLine(
                groupSet,
                startMarker,
                endMarker,
                trackGuid,
                startPoint,
                endPoint,
                name,
                standAlone,
                List.copyOf(mergedParams));
    }

    String admitConvertToLine(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedConvertToLine prepared) {
        final Object lineMarker = bridge.handles()
                .paramCtrlLineMarkerCreateWithPoints()
                .construct(prepared.trackGuid(), prepared.startPoint(), prepared.endPoint(), prepared.name());
        bridge.removeMarkerAndAttrs(
                resolver, edit, track, prepared.groupSet(), prepared.startMarker(), transactionLabel);
        bridge.removeMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), prepared.endMarker(), transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), lineMarker, transactionLabel);
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles()
                        .paramCtrlMarkerSetStandAlone()
                        .invoke(lineMarker, Boolean.valueOf(prepared.standAlone())),
                transactionLabel);
        bridge.reconcileControlParameters(resolver, edit, lineMarker, prepared.desiredParams(), transactionLabel);
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        return bridge.guidValue(resolver, bridge.handles().paramCtrlMarkerGuid().invoke(lineMarker));
    }

    void validateLineControllerGuidArgs(
            final String lineControllerGuid, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        if (lineControllerGuid.isBlank()) {
            throw new IllegalArgumentException("lineControllerGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedSplitLine prepareSplitLine(
            final VerifiedMemberResolver resolver, final Object track, final String lineControllerGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object lineMarker = bridge.findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!bridge.handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Splitting requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = bridge.handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                bridge.handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid =
                bridge.handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint = endPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line controller split.");
        }
        final String baseName =
                bridge.stringOrEmpty(bridge.handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(bridge.handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = bridge.readControlParamIds(resolver, lineMarker);
        return new PreparedSplitLine(
                groupSet, lineMarker, trackGuid, startPoint, endPoint, baseName, standAlone, controlParams);
    }

    void admitSplitLine(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedSplitLine prepared,
            final String[] createdGuids) {
        final Object startSingle = bridge.handles()
                .paramCtrlSingleMarkerCreateWithPoint()
                .construct(prepared.trackGuid(), prepared.startPoint(), prepared.baseName());
        final Object endSingle = bridge.handles()
                .paramCtrlSingleMarkerCreateWithPoint()
                .construct(prepared.trackGuid(), prepared.endPoint(), prepared.baseName());
        bridge.removeMarkerAndAttrs(
                resolver, edit, track, prepared.groupSet(), prepared.lineMarker(), transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), startSingle, transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), endSingle, transactionLabel);
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles()
                        .paramCtrlMarkerSetStandAlone()
                        .invoke(startSingle, Boolean.valueOf(prepared.standAlone())),
                transactionLabel);
        bridge.reconcileControlParameters(resolver, edit, startSingle, prepared.controlParams(), transactionLabel);
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        createdGuids[0] = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(startSingle));
        createdGuids[1] = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(endSingle));
    }

    PreparedReverseLine prepareReverseLine(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object track,
            final String lineControllerGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object lineMarker = bridge.findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!bridge.handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Reversing direction requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = bridge.handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                bridge.handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid =
                bridge.handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint = endPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line direction reversal.");
        }
        final String name =
                bridge.stringOrEmpty(bridge.handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(bridge.handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = bridge.readControlParamIds(resolver, lineMarker);
        final Optional<Color> pointColor = bridge.readPointColor(resolver, lineMarker);
        final boolean canSelectLock = bridge.supportsSelectLock(resolver);
        final Boolean selectLock = canSelectLock
                ? Boolean.valueOf(Boolean.TRUE.equals(
                        bridge.handles().paramCtrlMarkerSelectLock().invoke(lineMarker)))
                : null;
        final Map<String, Double> weights = bridge.readGroupWeights(resolver, track);
        final Object existingAssessor =
                bridge.handles().paramCtrlMarkerTargetAssessor().invoke(lineMarker);
        final ParameterControllerTargetTracking existingTracking = bridge.readTargetTracking(
                resolver, existingAssessor, bridge.resolveMarkerWeight(weights, lineControllerGuid));
        final Object targetMarker = existingTracking == null
                ? null
                : bridge.findTargetMarkerInSceneOrNull(
                        resolver,
                        scene,
                        track,
                        existingTracking.targetControllerGuid(),
                        existingTracking.targetTrackGuid());
        return new PreparedReverseLine(
                groupSet,
                lineMarker,
                trackGuid,
                startPoint,
                endPoint,
                name,
                standAlone,
                controlParams,
                pointColor,
                selectLock,
                existingTracking,
                targetMarker);
    }

    String admitReverseLine(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedReverseLine prepared) {
        final Object reversed = bridge.handles()
                .paramCtrlLineMarkerCreateWithPoints()
                .construct(prepared.trackGuid(), prepared.endPoint(), prepared.startPoint(), prepared.name());
        bridge.removeMarkerAndAttrs(
                resolver, edit, track, prepared.groupSet(), prepared.lineMarker(), transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), reversed, transactionLabel);
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles()
                        .paramCtrlMarkerSetStandAlone()
                        .invoke(reversed, Boolean.valueOf(prepared.standAlone())),
                transactionLabel);
        bridge.reconcileControlParameters(resolver, edit, reversed, prepared.controlParams(), transactionLabel);
        if (prepared.pointColor().isPresent()) {
            bridge.applyPointColor(
                    resolver,
                    edit,
                    authoringRuntime,
                    reversed,
                    prepared.pointColor().get(),
                    false,
                    transactionLabel);
        }
        if (prepared.selectLock() != null) {
            bridge.handles().paramCtrlMarkerSetSelectLock().invoke(reversed, prepared.selectLock());
        }
        final String newGuid = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(reversed));
        if (prepared.targetMarker() != null && prepared.existingTracking() != null) {
            final Object assessor = bridge.buildTargetAssessor(
                    resolver, reversed, prepared.targetMarker(), prepared.existingTracking());
            bridge.admitUndoIfPresent(
                    resolver,
                    edit,
                    bridge.handles().paramCtrlMarkerSetTargetAssessor().invoke(reversed, assessor),
                    transactionLabel);
            if (newGuid != null) {
                bridge.applyWeightAttribute(
                        resolver,
                        edit,
                        track,
                        newGuid,
                        prepared.existingTracking().weight(),
                        transactionLabel);
            }
        }
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        return newGuid;
    }
}
