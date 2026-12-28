package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

        boolean matchesOnlyDirect(final String trackGuid, final String trackPath) {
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
        Contribution withReason(final String newReason) {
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
     * {@link AnimationCurveTools#evaluateScalarSegment}.
     *
     * @param attribute immutable attribute snapshot with frame-sorted keyframes
     * @param frame target frame position
     * @return evaluated scalar value, or empty if the attribute has no scalar keyframes
     */
    public static OptionalDouble evaluateScalarAttribute(
            final McpAnimationSceneSnapshot.AttributeSnapshot attribute, final double frame) {
        Objects.requireNonNull(attribute, "attribute");
        if (!Double.isFinite(frame)) {
            throw new IllegalArgumentException("frame must be finite");
        }
        final List<McpAnimationSceneSnapshot.KeyframeSnapshot> scalarKeys = new ArrayList<>();
        for (McpAnimationSceneSnapshot.KeyframeSnapshot kf : attribute.keyframes()) {
            if (kf.value().isPresent() && Double.isFinite(kf.value().getAsDouble())) {
                scalarKeys.add(kf);
            }
        }
        if (scalarKeys.isEmpty()) {
            return OptionalDouble.empty();
        }
        final McpAnimationSceneSnapshot.KeyframeSnapshot first = scalarKeys.get(0);
        if (frame <= first.frame()) {
            return OptionalDouble.of(first.value().getAsDouble());
        }
        final McpAnimationSceneSnapshot.KeyframeSnapshot last = scalarKeys.get(scalarKeys.size() - 1);
        if (frame >= last.frame()) {
            return OptionalDouble.of(last.value().getAsDouble());
        }
        // Binary search for surrounding interval [left, right].
        int lo = 0;
        int hi = scalarKeys.size() - 1;
        while (lo + 1 < hi) {
            final int mid = (lo + hi) >>> 1;
            if (scalarKeys.get(mid).frame() <= frame) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        final McpAnimationSceneSnapshot.KeyframeSnapshot left = scalarKeys.get(lo);
        final McpAnimationSceneSnapshot.KeyframeSnapshot right = scalarKeys.get(hi);
        if (frame == left.frame()) {
            return OptionalDouble.of(left.value().getAsDouble());
        }
        if (frame == right.frame()) {
            return OptionalDouble.of(right.value().getAsDouble());
        }
        final double evaluated = AnimationCurveTools.evaluateScalarSegment(
                left.frame(),
                left.value().getAsDouble(),
                right.frame(),
                right.value().getAsDouble(),
                left.curveType().orElse(AnimationCurveType.LINEAR),
                left.outHandle().orElse(null),
                right.inHandle().orElse(null),
                frame);
        return OptionalDouble.of(evaluated);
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

        final List<Contribution> finalized = finalizeOverrideReasons(contributions);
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
                final boolean descendantSelected =
                        subtreeMatchesOnly(ctx.document, ctx.filter, track, trackPath, activeSceneStack);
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
        final double weight = computeFadeWeight(scene, track, attr, localFrame);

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
            final InterpolatedFormResult interpolated = interpolateFormTrack(objectTrack, effectiveFrame);
            if (interpolated != null) {
                final McpSoftwarePoseEvaluator.DrawableFormOverride override = interpolated.override();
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
        final NestedFrameMapping nestedMapping = mapNestedSceneFrame(track, nestedScene, parentFrame);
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

    private record TrackFrameMapping(double localFrame, boolean inRange) {}

    private static TrackFrameMapping mapTrackFrame(
            final McpAnimationSceneSnapshot.TrackSnapshot track, final double sceneFrame) {
        if (track.kind() == AnimationTrackKind.GROUP || track.kind() == AnimationTrackKind.SCENE) {
            return new TrackFrameMapping(sceneFrame, true);
        }
        final int start = track.startFrame();
        final int duration = track.durationFrames();
        final int offset = track.internalOffset();
        if (duration <= 0) {
            return new TrackFrameMapping(sceneFrame + offset, true);
        }
        if (sceneFrame < start) {
            return new TrackFrameMapping(sceneFrame + offset, false);
        }
        final double elapsed = sceneFrame - start;
        if (elapsed >= duration) {
            if (!track.repeat()) {
                return new TrackFrameMapping(sceneFrame + offset, false);
            }
            final double wrapped = positiveModulo(elapsed, duration);
            return new TrackFrameMapping(start + wrapped + offset, true);
        }
        return new TrackFrameMapping(sceneFrame + offset, true);
    }

    private record NestedFrameMapping(double nestedFrame, boolean inRange) {}

    private static NestedFrameMapping mapNestedSceneFrame(
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final McpAnimationSceneSnapshot.SceneSnapshot nestedScene,
            final double parentFrame) {
        final int start = track.startFrame();
        final int duration = track.durationFrames();
        if (duration > 0) {
            if (parentFrame < start) {
                return new NestedFrameMapping(nestedScene.startFrame(), false);
            }
            if (!track.repeat() && parentFrame >= start + duration) {
                return new NestedFrameMapping(nestedScene.startFrame(), false);
            }
        }

        final Optional<AnimationSceneTrackSettings> settingsOpt = track.sceneTrackSettings();
        if (settingsOpt.isPresent()) {
            final AnimationSceneTrackSettings settings = settingsOpt.get();
            if (settings.timeRemapped() && settings.timeRemapAttributeId().isPresent()) {
                final String remapAttrId = settings.timeRemapAttributeId().get();
                for (McpAnimationSceneSnapshot.AttributeSnapshot attr : track.attributes()) {
                    if (remapAttrId.equals(attr.id())) {
                        final OptionalDouble remapped = evaluateScalarAttribute(attr, parentFrame);
                        if (remapped.isPresent()) {
                            double targetFrame = remapped.getAsDouble();
                            if (settings.timeRemapRangeMax() >= settings.timeRemapRangeMin()) {
                                targetFrame = Math.max(
                                        settings.timeRemapRangeMin(),
                                        Math.min(settings.timeRemapRangeMax(), targetFrame));
                            }
                            if (settings.workAreaReferenced()
                                    && (targetFrame < nestedScene.workspaceStartFrame()
                                            || targetFrame > nestedScene.workspaceEndFrame())) {
                                return new NestedFrameMapping(targetFrame, false);
                            }
                            return new NestedFrameMapping(targetFrame, true);
                        }
                        break;
                    }
                }
            }
            final double windowStart = settings.workAreaReferenced()
                    ? nestedScene.workspaceStartFrame()
                    : settings.resourceSceneStartFrame();
            final double windowDuration = settings.workAreaReferenced()
                    ? Math.max(0, nestedScene.workspaceEndFrame() - nestedScene.workspaceStartFrame() + 1)
                    : settings.resourceSceneDuration();
            double elapsed = (parentFrame - start) + track.internalOffset();
            if (windowDuration > 0) {
                if (track.repeat()) {
                    elapsed = positiveModulo(elapsed, windowDuration);
                } else if (elapsed < 0 || elapsed >= windowDuration) {
                    return new NestedFrameMapping(windowStart + elapsed, false);
                }
            }
            return new NestedFrameMapping(windowStart + elapsed, true);
        }

        // Default nested scene mapping without explicit sceneTrackSettings.
        final double windowStart = nestedScene.startFrame();
        final double windowDuration = nestedScene.durationFrames();
        double elapsed = (parentFrame - start) + track.internalOffset();
        if (windowDuration > 0) {
            if (track.repeat()) {
                elapsed = positiveModulo(elapsed, windowDuration);
            } else if (elapsed < 0 || elapsed >= windowDuration) {
                return new NestedFrameMapping(windowStart + elapsed, false);
            }
        }
        return new NestedFrameMapping(windowStart + elapsed, true);
    }

    private static double computeFadeWeight(
            final McpAnimationSceneSnapshot.SceneSnapshot scene,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final McpAnimationSceneSnapshot.AttributeSnapshot attr,
            final double localFrame) {
        final double fps = scene.framesPerSecond();
        if (fps <= 0.0 || !Double.isFinite(fps)) {
            return 1.0;
        }
        double weight = 1.0;
        if (attr.fadeInMillis().isPresent() && attr.fadeInMillis().getAsInt() > 0) {
            final double fadeInFrames = (attr.fadeInMillis().getAsInt() / 1000.0) * fps;
            final double elapsed = localFrame - track.startFrame();
            if (elapsed <= 0.0) {
                weight = 0.0;
            } else if (elapsed < fadeInFrames) {
                weight = Math.min(weight, elapsed / fadeInFrames);
            }
        }
        if (attr.fadeOutMillis().isPresent() && attr.fadeOutMillis().getAsInt() > 0 && track.durationFrames() > 0) {
            final double fadeOutFrames = (attr.fadeOutMillis().getAsInt() / 1000.0) * fps;
            final double trackEnd = track.startFrame() + track.durationFrames();
            final double remaining = trackEnd - localFrame;
            if (remaining <= 0.0) {
                weight = 0.0;
            } else if (remaining < fadeOutFrames) {
                weight = Math.min(weight, remaining / fadeOutFrames);
            }
        }
        return Math.max(0.0, Math.min(1.0, weight));
    }

    private record InterpolatedFormResult(
            McpSoftwarePoseEvaluator.DrawableFormOverride override, boolean linearlyInterpolated) {}

    private static InterpolatedFormResult interpolateFormTrack(
            final McpAnimationSceneSnapshot.FormObjectTrackSnapshot track, final double frame) {
        final List<McpAnimationSceneSnapshot.FormKeyframeSnapshot> keys = track.keyframes();
        if (keys.isEmpty()) {
            return null;
        }
        final McpAnimationSceneSnapshot.FormKeyframeSnapshot first = keys.get(0);
        if (frame <= first.frame()) {
            return new InterpolatedFormResult(formOverrideFromKeyframe(track.scope(), first), false);
        }
        final McpAnimationSceneSnapshot.FormKeyframeSnapshot last = keys.get(keys.size() - 1);
        if (frame >= last.frame()) {
            return new InterpolatedFormResult(formOverrideFromKeyframe(track.scope(), last), false);
        }
        int lo = 0;
        int hi = keys.size() - 1;
        while (lo + 1 < hi) {
            final int mid = (lo + hi) >>> 1;
            if (keys.get(mid).frame() <= frame) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        final McpAnimationSceneSnapshot.FormKeyframeSnapshot left = keys.get(lo);
        final McpAnimationSceneSnapshot.FormKeyframeSnapshot right = keys.get(hi);
        if (frame == left.frame()) {
            return new InterpolatedFormResult(formOverrideFromKeyframe(track.scope(), left), false);
        }
        if (frame == right.frame()) {
            return new InterpolatedFormResult(formOverrideFromKeyframe(track.scope(), right), false);
        }
        final double t = (frame - left.frame()) / ((double) right.frame() - (double) left.frame());
        float[] blendedPoints = null;
        if (!left.points().isEmpty() && left.points().size() == right.points().size()) {
            blendedPoints = new float[left.points().size() * 2];
            for (int i = 0; i < left.points().size(); i++) {
                final AnimationFormPoint a = left.points().get(i);
                final AnimationFormPoint b = right.points().get(i);
                blendedPoints[i * 2] = (float) (a.x() + t * (b.x() - a.x()));
                blendedPoints[i * 2 + 1] = (float) (a.y() + t * (b.y() - a.y()));
            }
        } else if (!left.points().isEmpty()) {
            blendedPoints = toFloatArray(left.points());
        }
        final Optional<AnimationFormState> leftState = left.targetState();
        final Optional<AnimationFormState> rightState = right.targetState();
        final Optional<Integer> drawOrder = interpolateOptionalInt(
                leftState.flatMap(AnimationFormState::drawOrder), rightState.flatMap(AnimationFormState::drawOrder), t);
        final Optional<Float> opacity = interpolateOptionalFloat(
                leftState.flatMap(AnimationFormState::opacity), rightState.flatMap(AnimationFormState::opacity), t);
        final Optional<Color> multiply = interpolateOptionalColor(
                leftState.flatMap(AnimationFormState::multiplyColor),
                rightState.flatMap(AnimationFormState::multiplyColor),
                t);
        final Optional<Color> screen = interpolateOptionalColor(
                leftState.flatMap(AnimationFormState::screenColor),
                rightState.flatMap(AnimationFormState::screenColor),
                t);
        return new InterpolatedFormResult(
                new McpSoftwarePoseEvaluator.DrawableFormOverride(
                        track.scope(), blendedPoints, drawOrder, opacity, multiply, screen),
                true);
    }

    private static McpSoftwarePoseEvaluator.DrawableFormOverride formOverrideFromKeyframe(
            final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
            final McpAnimationSceneSnapshot.FormKeyframeSnapshot kf) {
        final float[] pts = kf.points().isEmpty() ? null : toFloatArray(kf.points());
        final Optional<AnimationFormState> state = kf.targetState();
        return new McpSoftwarePoseEvaluator.DrawableFormOverride(
                scope,
                pts,
                state.flatMap(AnimationFormState::drawOrder),
                state.flatMap(AnimationFormState::opacity),
                state.flatMap(AnimationFormState::multiplyColor),
                state.flatMap(AnimationFormState::screenColor));
    }

    private static float[] toFloatArray(final List<AnimationFormPoint> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            out[i * 2] = (float) points.get(i).x();
            out[i * 2 + 1] = (float) points.get(i).y();
        }
        return out;
    }

    private static Optional<Integer> interpolateOptionalInt(
            final Optional<Integer> a, final Optional<Integer> b, final double t) {
        if (a.isPresent() && b.isPresent()) {
            return Optional.of((int) Math.round(a.get() + t * (b.get() - a.get())));
        }
        return a.isPresent() ? a : b;
    }

    private static Optional<Float> interpolateOptionalFloat(
            final Optional<Float> a, final Optional<Float> b, final double t) {
        if (a.isPresent() && b.isPresent()) {
            return Optional.of(clamp01((float) (a.get() + t * (b.get() - a.get()))));
        }
        return a.isPresent() ? a : b;
    }

    private static Optional<Color> interpolateOptionalColor(
            final Optional<Color> a, final Optional<Color> b, final double t) {
        if (a.isPresent() && b.isPresent()) {
            final Color ca = a.get();
            final Color cb = b.get();
            return Optional.of(new Color(
                    clamp01((float) (ca.red() + t * (cb.red() - ca.red()))),
                    clamp01((float) (ca.green() + t * (cb.green() - ca.green()))),
                    clamp01((float) (ca.blue() + t * (cb.blue() - ca.blue()))),
                    clamp01((float) (ca.alpha() + t * (cb.alpha() - ca.alpha())))));
        }
        return a.isPresent() ? a : b;
    }

    private static List<Contribution> finalizeOverrideReasons(final List<Contribution> raw) {
        final Map<String, Integer> lastAppliedIndexByChannel = new HashMap<>();
        for (int i = 0; i < raw.size(); i++) {
            final Contribution c = raw.get(i);
            if (REASON_APPLIED.equals(c.reason()) || REASON_APPROXIMATED.equals(c.reason())) {
                lastAppliedIndexByChannel.put(c.channelKind() + ":" + c.channelId(), i);
            }
        }
        final List<Contribution> result = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            final Contribution c = raw.get(i);
            if (REASON_APPLIED.equals(c.reason()) || REASON_APPROXIMATED.equals(c.reason())) {
                final Integer winner = lastAppliedIndexByChannel.get(c.channelKind() + ":" + c.channelId());
                if (winner != null && winner != i) {
                    result.add(c.withReason(REASON_OVERRIDDEN));
                    continue;
                }
            }
            result.add(c);
        }
        return result;
    }

    private static String determineSkipReason(
            final boolean filteredOut, final boolean muted, final boolean hidden, final boolean inRange) {
        if (filteredOut) {
            return REASON_FILTERED_OUT;
        }
        if (muted) {
            return REASON_MUTED;
        }
        if (hidden) {
            return REASON_HIDDEN;
        }
        if (!inRange) {
            return REASON_OUT_OF_RANGE;
        }
        return null;
    }

    private static boolean hasAnySoloTrack(final List<McpAnimationSceneSnapshot.TrackSnapshot> tracks) {
        for (McpAnimationSceneSnapshot.TrackSnapshot track : tracks) {
            if (track.soloSwitch() || hasAnySoloTrack(track.children())) {
                return true;
            }
        }
        return false;
    }

    private static boolean subtreeHasSolo(final McpAnimationSceneSnapshot.TrackSnapshot track) {
        for (McpAnimationSceneSnapshot.TrackSnapshot child : track.children()) {
            if (child.soloSwitch() || subtreeHasSolo(child)) {
                return true;
            }
        }
        return false;
    }

    private static boolean subtreeMatchesOnly(
            final McpAnimationSceneSnapshot.DocumentSnapshot document,
            final TrackSelectionFilter filter,
            final McpAnimationSceneSnapshot.TrackSnapshot track,
            final String trackPath,
            final Set<String> visitedScenes) {
        for (McpAnimationSceneSnapshot.TrackSnapshot child : track.children()) {
            final String childPath = trackPath + "/" + child.guid();
            if (filter.matchesOnlyDirect(child.guid(), childPath)
                    || subtreeMatchesOnly(document, filter, child, childPath, visitedScenes)) {
                return true;
            }
        }
        if (track.kind() == AnimationTrackKind.SCENE && track.linkedSceneGuid().isPresent()) {
            final String linkedGuid = track.linkedSceneGuid().get();
            if (!visitedScenes.contains(linkedGuid)) {
                final McpAnimationSceneSnapshot.SceneSnapshot nested =
                        document.scenesByGuid().get(linkedGuid);
                if (nested != null) {
                    final Set<String> nextVisited = new HashSet<>(visitedScenes);
                    nextVisited.add(linkedGuid);
                    for (McpAnimationSceneSnapshot.TrackSnapshot nestedTrack : nested.tracks()) {
                        final String nestedPath = trackPath + "/" + nestedTrack.guid();
                        if (filter.matchesOnlyDirect(nestedTrack.guid(), nestedPath)
                                || subtreeMatchesOnly(document, filter, nestedTrack, nestedPath, nextVisited)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static double positiveModulo(final double value, final double modulus) {
        final double rem = value % modulus;
        return rem < 0.0 ? rem + modulus : rem;
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value)) {
            return 1.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
