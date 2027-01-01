package dev.turboism.plugin.mcp.geometry.pose;

import static dev.turboism.plugin.mcp.geometry.eval.McpAnimationFrameMath.*;

import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * Pure-software offline animation frame evaluator and ordered channel write tracer.
 *
 * <p>Operates solely on an immutable {@link McpAnimationSceneSnapshot.DocumentSnapshot} and
 * baseline parameter/part values without touching live Cubism playback state, track
 * {@code soloSwitch} flags, model parameters, or Undo history.</p>
 */
public final class McpAnimationFrameEvaluator {

    /** Contribution reason: write took final effect on the target channel. */
    public static final String REASON_APPLIED = "applied";
    /** Contribution reason: write was evaluated but later superseded by a subsequent write. */
    public static final String REASON_OVERRIDDEN = "overridden";
    /** Contribution reason: owning track (or ancestor) is muted. */
    public static final String REASON_MUTED = "muted";
    /** Contribution reason: owning track (or ancestor) is hidden. */
    public static final String REASON_HIDDEN = "hidden";
    /** Contribution reason: owning track was excluded by {@code onlyTrackGuids}, {@code excludeTrackGuids}, or live solo isolation. */
    public static final String REASON_FILTERED_OUT = "filtered_out";
    /** Contribution reason: evaluated weight was zero (e.g. fade weight = 0). */
    public static final String REASON_ZERO_WEIGHT = "zero_weight";
    /** Contribution reason: attribute is marked inactive on the timeline. */
    public static final String REASON_INACTIVE_ATTRIBUTE = "inactive_attribute";
    /** Contribution reason: target frame falls outside the track's active range or work area. */
    public static final String REASON_OUT_OF_RANGE = "out_of_range";
    /** Contribution reason: effect relies on realtime audio/physics/controller evaluation not simulated offline. */
    public static final String REASON_UNSUPPORTED_DYNAMIC_EFFECT = "unsupported_dynamic_effect";
    /** Contribution reason: offline evaluation approximated a dynamic/effect channel. */
    public static final String REASON_APPROXIMATED = "approximated";

    /** Channel kind for model parameters. */
    public static final String CHANNEL_PARAMETER = "parameter";
    /** Channel kind for model part opacity. */
    public static final String CHANNEL_PART_OPACITY = "part_opacity";
    /** Channel kind for Form Animation overrides. */
    public static final String CHANNEL_FORM = "form";
    /** Channel kind for unbaked dynamic effects. */
    public static final String CHANNEL_DYNAMIC_EFFECT = "dynamic_effect";

    private static final double EPSILON = 1.0e-9;
    private static final int MAX_NESTED_SCENE_DEPTH = 32;

    private McpAnimationFrameEvaluator() {}

    /**
     * Non-mutating track selection filter supporting both bare track GUIDs and {@code /}-delimited
     * nested track paths ({@code parentTrackGuid/childTrackGuid}).
     *
     * @param onlyTrackGuids optional allow-list of track GUIDs or track paths (empty means all)
     * @param excludeTrackGuids optional deny-list of track GUIDs or track paths
     */
    public record TrackSelectionFilter(Set<String> onlyTrackGuids, Set<String> excludeTrackGuids) {

        /** Unfiltered selection that respects existing scene {@code soloSwitch} state. */
        public static final TrackSelectionFilter NONE = new TrackSelectionFilter(Set.of(), Set.of());

        /**
         * Validates and defensively copies the selection sets.
         *
         * @param onlyTrackGuids optional allow-list
         * @param excludeTrackGuids optional deny-list
         */
        public TrackSelectionFilter {
            onlyTrackGuids = onlyTrackGuids == null || onlyTrackGuids.isEmpty()
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(onlyTrackGuids));
            excludeTrackGuids = excludeTrackGuids == null || excludeTrackGuids.isEmpty()
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(excludeTrackGuids));
        }

        boolean hasOnly() {
            return !onlyTrackGuids.isEmpty();
        }

        /**
         * Returns whether this track directly matches the allow-list.
         *
         * @param trackGuid track GUID
         * @param trackPath slash-delimited track path
         * @return {@code true} if directly allow-listed
         */
        public boolean matchesOnlyDirect(final String trackGuid, final String trackPath) {
            return onlyTrackGuids.contains(trackGuid) || onlyTrackGuids.contains(trackPath);
        }

        boolean isExcluded(final String trackGuid, final String trackPath) {
            return excludeTrackGuids.contains(trackGuid) || excludeTrackGuids.contains(trackPath);
        }
    }

    /**
     * One ordered channel write contribution observed during offline frame evaluation.
     *
     * @param order 0-based evaluation order index
     * @param channelKind channel kind ({@value #CHANNEL_PARAMETER}, {@value #CHANNEL_PART_OPACITY},
     *     {@value #CHANNEL_FORM}, or {@value #CHANNEL_DYNAMIC_EFFECT})
     * @param channelId parameter ID, part ID, object GUID, or effect identifier
     * @param trackGuid GUID of the track emitting this contribution
     * @param trackName display name of the track
     * @param trackPath {@code /}-delimited track GUID path from root scene to this track
     * @param sceneGuid GUID of the scene containing the track
     * @param sceneName display name of the scene
     * @param scenePath {@code /}-delimited scene name path from root scene to this scene
     * @param effectId effect identifier owning the attribute or dynamic effect
     * @param attributeGuid attribute GUID, or {@code null} for non-attribute effects
     * @param beforeValue channel value before this write, or {@code null} if non-scalar/unapplicable
     * @param afterValue channel value after this write, or {@code null} if skipped or non-scalar
     * @param weight effective blend weight in {@code [0, 1]}
     * @param reason status/reason tag ({@value #REASON_APPLIED}, {@value #REASON_OVERRIDDEN},
     *     {@value #REASON_MUTED}, {@value #REASON_HIDDEN}, {@value #REASON_FILTERED_OUT},
     *     {@value #REASON_ZERO_WEIGHT}, {@value #REASON_INACTIVE_ATTRIBUTE},
     *     {@value #REASON_OUT_OF_RANGE}, {@value #REASON_UNSUPPORTED_DYNAMIC_EFFECT}, or
     *     {@value #REASON_APPROXIMATED})
     * @param note optional diagnostic explanation
     */
    public record Contribution(
            int order,
            String channelKind,
            String channelId,
            String trackGuid,
            String trackName,
            String trackPath,
            String sceneGuid,
            String sceneName,
            String scenePath,
            String effectId,
            String attributeGuid,
            Double beforeValue,
            Double afterValue,
            double weight,
            String reason,
            String note) {

        /**
         * Returns a copy of this contribution with an updated reason tag.
         *
         * @param newReason replacement reason tag
         * @return updated {@link Contribution}
         */
        public Contribution withReason(final String newReason) {
            return new Contribution(
                    order,
                    channelKind,
                    channelId,
                    trackGuid,
                    trackName,
                    trackPath,
                    sceneGuid,
                    sceneName,
                    scenePath,
                    effectId,
                    attributeGuid,
                    beforeValue,
                    afterValue,
                    weight,
                    newReason,
                    note);
        }

        /**
         * Projects this contribution to a JSON-serializable map.
         *
         * @return ordered map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("order", order);
            out.put("channelKind", channelKind);
            out.put("channelId", channelId);
            out.put("trackGuid", trackGuid);
            out.put("trackName", trackName);
            out.put("trackPath", trackPath);
            out.put("sceneGuid", sceneGuid);
            out.put("sceneName", sceneName);
            out.put("scenePath", scenePath);
            out.put("effectId", effectId);
            out.put("attributeGuid", attributeGuid);
            out.put("beforeValue", beforeValue);
            out.put("afterValue", afterValue);
            out.put("weight", weight);
            out.put("reason", reason);
            out.put("note", note);
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Complete result of evaluating one frame on an immutable animation snapshot.
     *
     * @param frame requested root scene frame
     * @param parameters final evaluated parameter values (baseline merged with applied writes)
     * @param partOpacities final evaluated part opacity values (baseline merged with applied writes)
     * @param formOverrides final evaluated Form Animation overrides keyed by target object GUID
     * @param contributions ordered list of all channel write contributions
     * @param diagnostics non-fatal diagnostic messages (including unbaked dynamic effect notices)
     */
    public record FrameEvaluation(
            double frame,
            Map<String, Float> parameters,
            Map<String, Float> partOpacities,
            Map<String, McpSoftwarePoseEvaluator.DrawableFormOverride> formOverrides,
            List<Contribution> contributions,
            List<String> diagnostics) {

        /**
         * Converts evaluated part opacity and Form Animation overrides into a
         * {@link McpSoftwarePoseEvaluator.PoseOverrides} instance for offline rasterization.
         *
         * @return {@link McpSoftwarePoseEvaluator.PoseOverrides}
         */
        public McpSoftwarePoseEvaluator.PoseOverrides toPoseOverrides() {
            if (partOpacities.isEmpty() && formOverrides.isEmpty()) {
                return McpSoftwarePoseEvaluator.PoseOverrides.NONE;
            }
            return new McpSoftwarePoseEvaluator.PoseOverrides(partOpacities, formOverrides);
        }
    }

    /**
     * Evaluates one scalar attribute curve at {@code frame} using
     * {@link dev.turboism.sdk.cubism.model.AnimationCurveTools#evaluateScalarSegment}.
     *
     * @param attribute immutable attribute snapshot with frame-sorted keyframes
     * @param frame target frame position
     * @return evaluated scalar value, or empty if the attribute has no scalar keyframes
     */
    public static OptionalDouble evaluateScalarAttribute(
            final McpAnimationSceneSnapshot.AttributeSnapshot attribute, final double frame) {
        Objects.requireNonNull(attribute, "attribute");
        return evaluateScalarKeyframes(attribute.keyframes(), frame);
    }

    /**
     * Evaluates the target scene of {@code document} at {@code frame} using baseline parameter and
     * part opacity maps and a non-mutating {@link TrackSelectionFilter}.
     *
     * @param document immutable animation document snapshot
     * @param frame target frame on the root scene timeline
     * @param baselineParameters baseline model parameter values keyed by parameter ID
     * @param baselinePartOpacities baseline model part opacities keyed by part ID
     * @param filter non-mutating track selection filter
     * @return immutable {@link FrameEvaluation} with final channel values and ordered trace
     */
    public static FrameEvaluation evaluateFrame(
            final McpAnimationSceneSnapshot.DocumentSnapshot document,
            final double frame,
            final Map<String, Float> baselineParameters,
            final Map<String, Float> baselinePartOpacities,
            final TrackSelectionFilter filter) {
        Objects.requireNonNull(document, "document");
        if (!Double.isFinite(frame)) {
            throw new IllegalArgumentException("frame must be finite");
        }
        final TrackSelectionFilter effectiveFilter = filter == null ? TrackSelectionFilter.NONE : filter;
        final Map<String, Float> currentParams =
                baselineParameters == null ? new LinkedHashMap<>() : new LinkedHashMap<>(baselineParameters);
        final Map<String, Float> currentParts =
                baselinePartOpacities == null ? new LinkedHashMap<>() : new LinkedHashMap<>(baselinePartOpacities);
        final Map<String, McpSoftwarePoseEvaluator.DrawableFormOverride> currentForms = new LinkedHashMap<>();
        final List<Contribution> contributions = new ArrayList<>();
        final Set<String> diagnostics = new LinkedHashSet<>();

        final McpAnimationSceneSnapshot.SceneSnapshot rootScene = document.targetScene();
        final Set<String> activeSceneStack = new HashSet<>();
        activeSceneStack.add(rootScene.guid());

        final EvalContext ctx = new EvalContext(
                document, effectiveFilter, currentParams, currentParts, currentForms, contributions, diagnostics);
        evaluateSceneTracks(
                ctx,
                rootScene,
                frame,
                rootScene.name(),
                "",
                false,
                false,
                false,
                false,
                hasAnySoloTrack(rootScene.tracks()),
                activeSceneStack,
                0);

        final List<Contribution> finalized = finalizeOverrideReasons(
                contributions,
                Contribution::reason,
                c -> c.channelKind() + ":" + c.channelId(),
                Contribution::withReason);
        return new FrameEvaluation(
                frame,
                Collections.unmodifiableMap(currentParams),
                Collections.unmodifiableMap(currentParts),
                Collections.unmodifiableMap(currentForms),
                List.copyOf(finalized),
                List.copyOf(diagnostics));
    }

    private static final class EvalContext {
        final McpAnimationSceneSnapshot.DocumentSnapshot document;
        final TrackSelectionFilter filter;
        final Map<String, Float> params;
        final Map<String, Float> parts;
        final Map<String, McpSoftwarePoseEvaluator.DrawableFormOverride> forms;
        final List<Contribution> contributions;
        final Set<String> diagnostics;
        int nextOrder;

        EvalContext(
                final McpAnimationSceneSnapshot.DocumentSnapshot document,
                final TrackSelectionFilter filter,
                final Map<String, Float> params,
                final Map<String, Float> parts,
                final Map<String, McpSoftwarePoseEvaluator.DrawableFormOverride> forms,
                final List<Contribution> contributions,
                final Set<String> diagnostics) {
            this.document = document;
            this.filter = filter;
            this.params = params;
            this.parts = parts;
            this.forms = forms;
            this.contributions = contributions;
            this.diagnostics = diagnostics;
        }

        void addContribution(
                final String channelKind,
                final String channelId,
                final McpAnimationSceneSnapshot.TrackSnapshot track,
                final String trackPath,
                final McpAnimationSceneSnapshot.SceneSnapshot scene,
                final String scenePath,
                final String effectId,
                final String attributeGuid,
                final Double beforeValue,
                final Double afterValue,
                final double weight,
                final String reason,
                final String note) {
            contributions.add(new Contribution(
                    nextOrder++,
                    channelKind,
                    channelId,
                    track.guid(),
                    track.name(),
                    trackPath,
                    scene.guid(),
                    scene.name(),
                    scenePath,
                    effectId,
                    attributeGuid,
                    beforeValue,
                    afterValue,
                    weight,
                    reason,
                    note));
        }
    }

    private static void evaluateSceneTracks(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final double sceneFrame,
            final String scenePath,
            final String parentTrackPath,
            final boolean ancestorMuted,
            final boolean ancestorHidden,
            final boolean ancestorFilteredOut,
            final boolean ancestorSelectedByOnly,
            final boolean sceneHasSolo,
            final Set<String> activeSceneStack,
            final int depth) {
        for (McpAnimationSceneSnapshot.TrackSnapshot track : scene.tracks()) {
            evaluateTrack(
                    ctx,
                    scene,
                    track,
                    sceneFrame,
                    scenePath,
                    parentTrackPath,
                    ancestorMuted,
                    ancestorHidden,
                    ancestorFilteredOut,
                    ancestorSelectedByOnly,
                    sceneHasSolo,
                    activeSceneStack,
                    depth);
        }
    }

    private static void evaluateTrack(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final double sceneFrame,
            final String scenePath,
            final String parentTrackPath,
            final boolean ancestorMuted,
            final boolean ancestorHidden,
            final boolean ancestorFilteredOut,
            final boolean ancestorSelectedByOnly,
            final boolean sceneHasSolo,
            final Set<String> activeSceneStack,
            final int depth) {
        final String trackPath = parentTrackPath.isEmpty() ? track.guid() : parentTrackPath + "/" + track.guid();
        final boolean excluded = ctx.filter.isExcluded(track.guid(), trackPath);
        final boolean selectedDirectly = ctx.filter.matchesOnlyDirect(track.guid(), trackPath);
        final boolean effectiveSelectedByOnly = ancestorSelectedByOnly || selectedDirectly;

        boolean filteredOut = ancestorFilteredOut || excluded;
        if (!filteredOut && ctx.filter.hasOnly()) {
            if (!effectiveSelectedByOnly) {
                final boolean descendantSelected = subtreeMatchesOnly(
                        guid -> {
                            final var nested = ctx.document.scenesByGuid().get(guid);
                            return nested != null ? nested.tracks() : null;
                        },
                        ctx.filter::matchesOnlyDirect,
                        track,
                        trackPath,
                        activeSceneStack);
                if (!descendantSelected) {
                    filteredOut = true;
                }
            }
        } else if (!filteredOut && !ctx.filter.hasOnly() && sceneHasSolo) {
            if (!track.soloSwitch() && !subtreeHasSolo(track)) {
                filteredOut = true;
            }
        }

        final boolean muted = ancestorMuted || track.muted();
        final boolean hidden = ancestorHidden || !track.visible();

        // For non-container leaf tracks, if filter.hasOnly() is active and neither this track nor an ancestor
        // was directly selected, mark as filtered_out.
        final boolean leafFilteredOut = filteredOut
                || (ctx.filter.hasOnly()
                        && !effectiveSelectedByOnly
                        && track.kind() != AnimationTrackKind.GROUP
                        && track.kind() != AnimationTrackKind.SCENE);

        // Compute effective local evaluation frame for this track.
        final TrackFrameMapping mapping = mapTrackFrame(track, sceneFrame);
        final String skipReason = determineSkipReason(leafFilteredOut, muted, hidden, mapping.inRange());

        // Evaluate this track's own attributes (parameters & part opacities).
        for (McpAnimationSceneSnapshot.AttributeSnapshot attr : track.attributes()) {
            evaluateAttributeContribution(
                    ctx, scene, scenePath, track, trackPath, attr, mapping.localFrame(), skipReason);
        }

        // Evaluate Form Animation object tracks (if present).
        if (track.formAnimation().isPresent()) {
            evaluateFormAnimation(
                    ctx,
                    scene,
                    scenePath,
                    track,
                    trackPath,
                    track.formAnimation().get(),
                    mapping.localFrame(),
                    skipReason);
        }

        // Emit explicit diagnostics / trace entries for dynamic or approximated effects.
        recordDynamicEffects(ctx, scene, scenePath, track, trackPath, skipReason);

        // Recurse into GROUP child tracks.
        if (!track.children().isEmpty()) {
            for (McpAnimationSceneSnapshot.TrackSnapshot child : track.children()) {
                evaluateTrack(
                        ctx,
                        scene,
                        child,
                        sceneFrame,
                        scenePath,
                        trackPath,
                        muted,
                        hidden,
                        filteredOut,
                        effectiveSelectedByOnly,
                        sceneHasSolo,
                        activeSceneStack,
                        depth);
            }
        }

        // Recurse into nested SCENE tracks.
        if (track.kind() == AnimationTrackKind.SCENE && track.linkedSceneGuid().isPresent()) {
            evaluateNestedSceneTrack(
                    ctx,
                    scene,
                    scenePath,
                    track,
                    trackPath,
                    sceneFrame,
                    muted,
                    hidden,
                    filteredOut,
                    effectiveSelectedByOnly,
                    activeSceneStack,
                    depth);
        }
    }

    private static void evaluateAttributeContribution(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final String scenePath,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final String trackPath,
            final McpAnimationSceneSnapshot.AttributeSnapshot attr,
            final double localFrame,
            final String trackSkipReason) {
        final boolean isParam = attr.parameterId().isPresent();
        final boolean isPart = attr.partId().isPresent();
        if (!isParam && !isPart) {
            return;
        }
        final String channelKind = isParam ? CHANNEL_PARAMETER : CHANNEL_PART_OPACITY;
        final String channelId =
                isParam ? attr.parameterId().get() : attr.partId().get();
        final Float currentVal = isParam ? ctx.params.get(channelId) : ctx.parts.get(channelId);
        final Double beforeValue = currentVal == null ? null : currentVal.doubleValue();

        final OptionalDouble evaluatedOpt = evaluateScalarAttribute(attr, localFrame);
        if (evaluatedOpt.isEmpty()) {
            return;
        }
        final double rawEvaluated = evaluatedOpt.getAsDouble();
        final double weight = computeFadeWeight(
                scene.framesPerSecond(),
                track.startFrame(),
                track.durationFrames(),
                attr.fadeInMillis(),
                attr.fadeOutMillis(),
                localFrame);

        if (trackSkipReason != null) {
            ctx.addContribution(
                    channelKind,
                    channelId,
                    track,
                    trackPath,
                    scene,
                    scenePath,
                    attr.effectId(),
                    attr.guid(),
                    beforeValue,
                    rawEvaluated,
                    weight,
                    trackSkipReason,
                    null);
            return;
        }
        if (!attr.active()) {
            ctx.addContribution(
                    channelKind,
                    channelId,
                    track,
                    trackPath,
                    scene,
                    scenePath,
                    attr.effectId(),
                    attr.guid(),
                    beforeValue,
                    rawEvaluated,
                    weight,
                    REASON_INACTIVE_ATTRIBUTE,
                    null);
            return;
        }
        if (weight <= EPSILON) {
            ctx.addContribution(
                    channelKind,
                    channelId,
                    track,
                    trackPath,
                    scene,
                    scenePath,
                    attr.effectId(),
                    attr.guid(),
                    beforeValue,
                    beforeValue != null ? beforeValue : rawEvaluated,
                    0.0,
                    REASON_ZERO_WEIGHT,
                    "Fade weight evaluated to 0 at frame " + localFrame);
            return;
        }
        final double blended = (weight >= 1.0 - EPSILON || beforeValue == null)
                ? rawEvaluated
                : beforeValue + weight * (rawEvaluated - beforeValue);
        final float finalFloat = isPart ? clamp01((float) blended) : (float) blended;
        if (isParam) {
            ctx.params.put(channelId, finalFloat);
        } else {
            ctx.parts.put(channelId, finalFloat);
        }
        ctx.addContribution(
                channelKind,
                channelId,
                track,
                trackPath,
                scene,
                scenePath,
                attr.effectId(),
                attr.guid(),
                beforeValue,
                (double) finalFloat,
                weight,
                REASON_APPLIED,
                null);
    }

    private static void evaluateFormAnimation(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final String scenePath,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final String trackPath,
            final McpAnimationSceneSnapshot.FormAnimationSnapshot formAnim,
            final double localFrame,
            final String trackSkipReason) {
        for (McpAnimationSceneSnapshot.FormObjectTrackSnapshot objectTrack : formAnim.objectTracks()) {
            if (objectTrack.keyframes().isEmpty()) {
                continue;
            }
            double effectiveFrame = localFrame;
            if (objectTrack.timeRemappingAttribute().isPresent()) {
                final OptionalDouble remapped = evaluateScalarAttribute(
                        objectTrack.timeRemappingAttribute().get(), localFrame);
                if (remapped.isPresent()) {
                    effectiveFrame = remapped.getAsDouble();
                }
            }
            if (trackSkipReason != null) {
                ctx.addContribution(
                        CHANNEL_FORM,
                        objectTrack.objectGuid(),
                        track,
                        trackPath,
                        scene,
                        scenePath,
                        "FormAnimation:" + objectTrack.scope().name(),
                        null,
                        null,
                        null,
                        1.0,
                        trackSkipReason,
                        "Form Animation override for " + objectTrack.objectName());
                continue;
            }
            final InterpolatedFormResult interpolated =
                    interpolateFormTrack(objectTrack.scope(), objectTrack.keyframes(), effectiveFrame);
            if (interpolated != null) {
                final McpSoftwarePoseEvaluator.DrawableFormOverride override =
                        new McpSoftwarePoseEvaluator.DrawableFormOverride(
                                interpolated.scope(),
                                interpolated.points(),
                                interpolated.drawOrder(),
                                interpolated.opacity(),
                                interpolated.multiplyColor(),
                                interpolated.screenColor());
                ctx.forms.put(objectTrack.objectGuid(), override);
                final String reason = interpolated.linearlyInterpolated() ? REASON_APPROXIMATED : REASON_APPLIED;
                final String note = interpolated.linearlyInterpolated()
                        ? "Form Animation ("
                                + objectTrack.scope().name()
                                + ") for "
                                + objectTrack.objectName()
                                + " (linearly interpolated between keyframes; SDK keyframes do not expose Bezier handles for form curves)"
                        : "Form Animation (" + objectTrack.scope().name() + ") for " + objectTrack.objectName();
                ctx.addContribution(
                        CHANNEL_FORM,
                        objectTrack.objectGuid(),
                        track,
                        trackPath,
                        scene,
                        scenePath,
                        "FormAnimation:" + objectTrack.scope().name(),
                        null,
                        null,
                        override.opacity().map(Float::doubleValue).orElse(null),
                        1.0,
                        reason,
                        note);
            }
        }
    }

    private static void recordDynamicEffects(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final String scenePath,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final String trackPath,
            final String trackSkipReason) {
        if (track.lipSyncEffect().isPresent()) {
            final AnimationLipSyncEffect lipSync = track.lipSyncEffect().get();
            if (lipSync.active()) {
                final String reason = trackSkipReason != null ? trackSkipReason : REASON_UNSUPPORTED_DYNAMIC_EFFECT;
                final String note = "Unbaked LipSync effect '" + lipSync.name()
                        + "' requires realtime audio analysis; bake keyframes first via turboism.animation.bake.";
                if (trackSkipReason == null) {
                    ctx.diagnostics.add(note);
                }
                if (lipSync.targetParameterIds().isEmpty()) {
                    ctx.addContribution(
                            CHANNEL_DYNAMIC_EFFECT,
                            lipSync.name(),
                            track,
                            trackPath,
                            scene,
                            scenePath,
                            "CMvEffect_LipSync",
                            null,
                            null,
                            null,
                            0.0,
                            reason,
                            note);
                } else {
                    for (var paramId : lipSync.targetParameterIds()) {
                        final Float cur = ctx.params.get(paramId.value());
                        ctx.addContribution(
                                CHANNEL_PARAMETER,
                                paramId.value(),
                                track,
                                trackPath,
                                scene,
                                scenePath,
                                "CMvEffect_LipSync",
                                null,
                                cur == null ? null : cur.doubleValue(),
                                cur == null ? null : cur.doubleValue(),
                                0.0,
                                reason,
                                note);
                    }
                }
            }
        }
        if (track.eyeBlinkEffect().isPresent()) {
            final AnimationEyeBlinkEffect eyeBlink = track.eyeBlinkEffect().get();
            if (eyeBlink.active()) {
                final String reason = trackSkipReason != null ? trackSkipReason : REASON_UNSUPPORTED_DYNAMIC_EFFECT;
                final String note = "Procedural EyeBlink effect '" + eyeBlink.name()
                        + "' is not simulated offline; bake keyframes first via turboism.animation.bake.";
                if (trackSkipReason == null) {
                    ctx.diagnostics.add(note);
                }
                for (var paramId : eyeBlink.targetParameterIds()) {
                    final Float cur = ctx.params.get(paramId.value());
                    ctx.addContribution(
                            CHANNEL_PARAMETER,
                            paramId.value(),
                            track,
                            trackPath,
                            scene,
                            scenePath,
                            "CMvEffect_EyeBlink",
                            null,
                            cur == null ? null : cur.doubleValue(),
                            cur == null ? null : cur.doubleValue(),
                            0.0,
                            reason,
                            note);
                }
            }
        }
        if (track.paramCtrlGroupsEffect().isPresent()) {
            final McpAnimationSceneSnapshot.ParamCtrlGroupsSnapshot pcg =
                    track.paramCtrlGroupsEffect().get();
            if (pcg.active() && !pcg.groups().isEmpty()) {
                final String reason = trackSkipReason != null ? trackSkipReason : REASON_UNSUPPORTED_DYNAMIC_EFFECT;
                final String note = "Parameter Controller groups effect '" + pcg.name()
                        + "' is evaluated dynamically by the host; bake keyframes first via turboism.animation.bake.";
                if (trackSkipReason == null) {
                    ctx.diagnostics.add(note);
                }
                ctx.addContribution(
                        CHANNEL_DYNAMIC_EFFECT,
                        pcg.name(),
                        track,
                        trackPath,
                        scene,
                        scenePath,
                        "CMvEffect_ParamCtrlGroups",
                        null,
                        null,
                        null,
                        0.0,
                        reason,
                        note);
            }
        }
        if (track.motionSyncState().isPresent()) {
            final McpAnimationSceneSnapshot.MotionSyncSnapshot ms =
                    track.motionSyncState().get();
            if (ms.accessibleSettingId().isPresent() || ms.hasTemporarySettings()) {
                final String reason = trackSkipReason != null ? trackSkipReason : REASON_UNSUPPORTED_DYNAMIC_EFFECT;
                final String settingId = ms.accessibleSettingId().orElse("temporary");
                final String note = "Dynamic MotionSync setting '" + settingId
                        + "' requires realtime audio analysis; bake keyframes first via turboism.motion_sync.apply.";
                if (trackSkipReason == null) {
                    ctx.diagnostics.add(note);
                }
                ctx.addContribution(
                        CHANNEL_DYNAMIC_EFFECT,
                        settingId,
                        track,
                        trackPath,
                        scene,
                        scenePath,
                        "MotionSync",
                        null,
                        null,
                        null,
                        0.0,
                        reason,
                        note);
            }
        }
    }

    private static void evaluateNestedSceneTrack(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot parentScene,
            final String parentScenePath,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final String trackPath,
            final double parentFrame,
            final boolean muted,
            final boolean hidden,
            final boolean filteredOut,
            final boolean selectedByOnly,
            final Set<String> activeSceneStack,
            final int depth) {
        final String linkedSceneGuid = track.linkedSceneGuid().orElse(null);
        if (linkedSceneGuid == null) {
            return;
        }
        if (depth >= MAX_NESTED_SCENE_DEPTH || activeSceneStack.contains(linkedSceneGuid)) {
            ctx.diagnostics.add("Skipped cyclic or overly deep nested scene reference: " + linkedSceneGuid);
            return;
        }
        final McpAnimationSceneSnapshot.SceneSnapshot nestedScene =
                ctx.document.scenesByGuid().get(linkedSceneGuid);
        if (nestedScene == null) {
            ctx.diagnostics.add("Nested scene not found in document snapshot: " + linkedSceneGuid);
            return;
        }
        final NestedFrameMapping nestedMapping = mapNestedSceneFrame(
                track,
                nestedScene.startFrame(),
                nestedScene.durationFrames(),
                nestedScene.workspaceStartFrame(),
                nestedScene.workspaceEndFrame(),
                parentFrame,
                remapAttrId -> {
                    for (McpAnimationSceneSnapshot.AttributeSnapshot attr : track.attributes()) {
                        if (remapAttrId.equals(attr.id())) {
                            return evaluateScalarAttribute(attr, parentFrame);
                        }
                    }
                    return OptionalDouble.empty();
                });
        if (!nestedMapping.inRange()) {
            // Record out-of-range skipped contributions recursively for visibility in trace.
            activeSceneStack.add(linkedSceneGuid);
            try {
                evaluateSceneTracksOutOfRange(
                        ctx,
                        nestedScene,
                        nestedMapping.nestedFrame(),
                        parentScenePath + "/" + nestedScene.name(),
                        trackPath,
                        activeSceneStack,
                        depth + 1);
            } finally {
                activeSceneStack.remove(linkedSceneGuid);
            }
            return;
        }
        activeSceneStack.add(linkedSceneGuid);
        try {
            evaluateSceneTracks(
                    ctx,
                    nestedScene,
                    nestedMapping.nestedFrame(),
                    parentScenePath + "/" + nestedScene.name(),
                    trackPath,
                    muted,
                    hidden,
                    filteredOut,
                    selectedByOnly,
                    hasAnySoloTrack(nestedScene.tracks()),
                    activeSceneStack,
                    depth + 1);
        } finally {
            activeSceneStack.remove(linkedSceneGuid);
        }
    }

    private static void evaluateSceneTracksOutOfRange(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final double frame,
            final String scenePath,
            final String parentTrackPath,
            final Set<String> activeSceneStack,
            final int depth) {
        for (McpAnimationSceneSnapshot.TrackSnapshot track : scene.tracks()) {
            evaluateTrackOutOfRange(ctx, scene, track, frame, scenePath, parentTrackPath, activeSceneStack, depth);
        }
    }

    private static void evaluateTrackOutOfRange(
            final EvalContext ctx,
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final double frame,
            final String scenePath,
            final String parentTrackPath,
            final Set<String> activeSceneStack,
            final int depth) {
        final String trackPath = parentTrackPath.isEmpty() ? track.guid() : parentTrackPath + "/" + track.guid();
        for (McpAnimationSceneSnapshot.AttributeSnapshot attr : track.attributes()) {
            evaluateAttributeContribution(ctx, scene, scenePath, track, trackPath, attr, frame, REASON_OUT_OF_RANGE);
        }
        if (track.formAnimation().isPresent()) {
            evaluateFormAnimation(
                    ctx,
                    scene,
                    scenePath,
                    track,
                    trackPath,
                    track.formAnimation().get(),
                    frame,
                    REASON_OUT_OF_RANGE);
        }
        recordDynamicEffects(ctx, scene, scenePath, track, trackPath, REASON_OUT_OF_RANGE);
        for (McpAnimationSceneSnapshot.TrackSnapshot child : track.children()) {
            evaluateTrackOutOfRange(ctx, scene, child, frame, scenePath, trackPath, activeSceneStack, depth);
        }
        if (track.kind() == AnimationTrackKind.SCENE && track.linkedSceneGuid().isPresent()) {
            final String linkedSceneGuid = track.linkedSceneGuid().get();
            if (depth >= MAX_NESTED_SCENE_DEPTH || activeSceneStack.contains(linkedSceneGuid)) {
                return;
            }
            final McpAnimationSceneSnapshot.SceneSnapshot nestedScene =
                    ctx.document.scenesByGuid().get(linkedSceneGuid);
            if (nestedScene != null) {
                activeSceneStack.add(linkedSceneGuid);
                try {
                    evaluateSceneTracksOutOfRange(
                            ctx,
                            nestedScene,
                            nestedScene.startFrame(),
                            scenePath + "/" + nestedScene.name(),
                            trackPath,
                            activeSceneStack,
                            depth + 1);
                } finally {
                    activeSceneStack.remove(linkedSceneGuid);
                }
            }
        }
    }
}
