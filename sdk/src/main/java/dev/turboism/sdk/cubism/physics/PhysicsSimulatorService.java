package dev.turboism.sdk.cubism.physics;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Exposes Cubism Physics Simulator capabilities including preset CRUD, simulation sweeps, output
 * scale adjustment, physics JSON import/export, cursor-tracking settings, playlist management, and
 * live simulator window control.
 */
@CubismEditor
public interface PhysicsSimulatorService {

    /**
     * Lists all built-in and user-defined physics input and pendulum presets.
     * @return the list presets
     */
    PresetCatalog listPresets();
    /**
     * Creates a user-defined physics preset and persists it to Cubism's preset store.
     * @param request the request
     * @return the resulting {@code PresetEntry}
     */
    PresetEntry createPreset(CreatePresetRequest request);
    /**
     * Overwrites an existing user-defined physics preset in Cubism's preset store.
     * @param request the request
     * @return the update preset
     */
    PresetEntry updatePreset(CreatePresetRequest request);
    /**
     * Renames an existing user-defined physics preset.
     * @param kind the kind
     * @param currentName the current name
     * @param newName the new name
     * @return the rename preset
     */
    PresetEntry renamePreset(PresetKind kind, String currentName, String newName);
    /**
     * Deletes a user-defined physics preset; rejects built-in presets.
     * @param kind the kind
     * @param name the name
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean deletePreset(PresetKind kind, String name);
    /**
     * Imports physics presets from a Cubism preset XML payload and persists the merged store.
     * @param xmlBytes the XML bytes
     * @return the import presets XML
     */
    PresetCatalog importPresetsXml(byte[] xmlBytes);

    /**
     * Exports the current merged physics presets as a Cubism preset XML payload.
     * @return the export presets XML
     */
    byte[] exportPresetsXml();

    /**
     * Resets either input presets or pendulum presets back to Cubism factory defaults.
     * @param kind the kind
     * @return the reset presets
     */
    PresetCatalog resetPresets(PresetKind kind);

    /**
     * Applies named input and/or pendulum presets to an existing or newly created physics group.
     * @param request the request
     * @return the apply preset
     */
    PhysicsSettings applyPreset(ApplyPresetRequest request);

    /**
     * Evaluates physics groups across deterministic input excitation sweeps and reports output peaks.
     * @param request the request
     * @return the simulate
     */
    SimulationResult simulate(SimulationRequest request);

    /**
     * Evaluates physics groups across deterministic 60Hz transient waveforms or hold-and-release
     * ramps and reports per-channel saturation, decay residual, settling, and symmetry metrics.
     * @param request the transient simulation request
     * @return the transient simulation result
     */
    @CubismEditor(from = "5.0.00")
    default TransientSimulationResult simulateTransient(final TransientSimulationRequest request) {
        return new TransientSimulationResult(false, 0, 0, true, List.of(), List.of(), List.of());
    }

    /**
     * Asynchronously evaluates physics groups across deterministic 60Hz transient waveforms or
     * hold-and-release ramps without monopolizing the UI thread, reporting per-channel saturation,
     * decay residual, settling, and symmetry metrics.
     * @param request the transient simulation request
     * @return completion stage yielding the transient simulation result
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<TransientSimulationResult> simulateTransientAsync(
            final TransientSimulationRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.completedFuture(simulateTransient(request));
    }

    /**
     * Adjusts or resets physics output scales and recorded peak output metrics.
     * @param request the request
     * @return the adjust output scale
     */
    OutputAdjustmentResult adjustOutputScale(OutputAdjustmentRequest request);

    /**
     * Replaces active model physics settings from a Cubism {@code .physics3.json} payload.
     * @param jsonBytes the JSON bytes
     * @return the import physics JSON
     */
    PhysicsJsonImportResult importPhysicsJson(byte[] jsonBytes);

    /**
     * Exports active model physics settings in Cubism {@code .physics3.json} format.
     * @param includeFps whether to retain physics FPS settings ({@code true}) or omit them ({@code false})
     * @return the export physics JSON
     */
    PhysicsJsonExportResult exportPhysicsJson(boolean includeFps);

    /**
     * Resets the active model's physics calculation FPS to Cubism's default value.
     * @return the reset calculation FPS
     */
    int resetCalculationFps();

    /**
     * Reads cursor-tracking parameter bindings stored on the active model.
     * @return the cursor tracking settings
     */
    List<CursorTrackingBinding> cursorTrackingSettings();

    /**
     * Replaces cursor-tracking parameter bindings stored on the active model.
     * @param bindings the bindings
     * @return the replace cursor tracking settings
     */
    List<CursorTrackingBinding> replaceCursorTrackingSettings(List<CursorTrackingBinding> bindings);

    /** Resets every parameter on the active model to its default value. */
    void resetParametersToDefault();

    /**
     * Removes physics input and output bindings referencing parameters missing from the active model.
     * @return the clean invalid parameters
     */
    int cleanInvalidParameters();

    /**
     * Reads the current state of the live Cubism Physics Simulator window.
     * @return the window state
     */
    SimulatorWindowState windowState();

    /**
     * Opens or focuses Cubism's native Physics Simulator window for the active model.
     * @return the open window
     */
    SimulatorWindowState openWindow();

    /**
     * Closes Cubism's native Physics Simulator window when open.
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean closeWindow();

    /**
     * Applies menu, preview, playback, and editing controls to the live Physics Simulator window.
     * @param request the request
     * @return the configure window
     */
    SimulatorWindowState configureWindow(WindowControlRequest request);

    /**
     * Lists playlists and scene groups associated with the active model or simulator session.
     * @return the playlists
     */
    PlaylistCatalog playlists();

    /**
     * Mutates playlists or scene groups associated with the active simulator session.
     * @param request the request
     * @return the manage playlists
     */
    PlaylistCatalog managePlaylists(PlaylistMutationRequest request);

    /**
     * Reads random pose presets and parameter/group settings stored on the active model.
     * @return the random pose configuration catalog
     */
    default RandomPoseCatalog randomPoseConfig() {
        return Unavailable.INSTANCE.randomPoseConfig();
    }

    /**
     * Updates random pose preset selection, parameter enable flags, and group expansion flags on the active model.
     * @param request the random pose update request
     * @return the updated random pose configuration catalog
     */
    default RandomPoseCatalog updateRandomPoseConfig(final RandomPoseUpdateRequest request) {
        return Unavailable.INSTANCE.updateRandomPoseConfig(request);
    }

    /**
     * Executes random pose randomization on enabled parameters using the requested preset index
     * (or the active preset when {@code presetIndex} is {@code null}).
     * @param presetIndex optional zero-based preset index, or {@code null} for the current preset
     * @return the parameter IDs that received randomized values
     */
    default List<String> executeRandomPose(final Integer presetIndex) {
        return Unavailable.INSTANCE.executeRandomPose(presetIndex);
    }

    /**
     * Returns a fail-closed sentinel when no native simulator provider is installed.
     * @return the unavailable
     */
    static PhysicsSimulatorService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Category of a Cubism physics preset. */
    enum PresetKind {
        /** Input driver and normalization preset. */
        INPUT,
        /** Chained pendulum physical model preset. */
        PHYSICS_MODEL
    }

    /** Output scale calibration action matching Cubism's output-settings buttons. */
    enum OutputAdjustmentAction {
        /** Boosts scales for outputs whose peak response is below 100%. */
        BOOST,
        /** Reduces scales for outputs whose peak response exceeds 100%. */
        REDUCE,
        /** Scales every active output toward the target peak percentage. */
        FIT,
        /** Resets output scales back to {@code 1.0}. */
        RESET_SCALE,
        /** Resets tracked peak output metrics back to {@code 0%}. */
        RESET_MAX_OUTPUT
    }

    /** Cursor-tracking axis assignment for a model parameter. */
    enum CursorAxis {
        /** Horizontal cursor axis. */
        X,
        /** Vertical cursor axis. */
        Y,
        /** Inverted horizontal cursor axis. */
        X_REVERSED,
        /** Inverted vertical cursor axis. */
        Y_REVERSED,
        /** Unbound parameter. */
        NONE
    }

    /** Motion fade curve mode in the Physics Simulator playlist bar. */
    enum FadeType {
        /** Instant motion switch without fade. */
        NONE,
        /** Linear fade interpolation. */
        LINEAR,
        /** Cubism 2.1 easing fade curve. */
        EASE
    }

    /** Preview mode selector in the Physics Simulator toolbar. */
    enum PreviewMode {
        /** Standard preview mode A. */
        MODE_A,
        /** Alternate preview mode B. */
        MODE_B,
        /** Direct pose adjustment mode. */
        POSE_ADJUST
    }

    /** Primary left-hand tab inside the Physics Simulator window. */
    enum SimulatorTab {
        /** Physics configuration tab. */
        PHYSICS,
        /** Playlist and scene blending tab. */
        PLAYLIST
    }

    /**
     * Playback transport action for the Physics Simulator toolbar.
     *
     * <p>No reviewed Cubism 5.0.00-5.3.05 host exposes a playback transport entry that a plugin may
     * drive, and the motion manager's shuffle flag is a random-playback preference rather than a
     * transport. Every non-{@link #NONE} value therefore fails with {@link
     * UnsupportedOperationException} before any other simulator window mutation is applied, so a
     * transport request never leaves a half-applied playlist, scene-group, fade, or interval change
     * behind and never overwrites the user's shuffle setting. Selecting a playlist or scene group and
     * reading {@code playing} from a window snapshot stay supported.</p>
     */
    enum PlaybackAction {
        /** Leaves current playback state unchanged. */
        NONE,
        /** Starts playback. */
        PLAY,
        /** Stops playback. */
        STOP,
        /** Toggles between play and stop. */
        TOGGLE_PLAY,
        /** Advances to the next playlist entry. */
        NEXT
    }

    /** Blend mode for a scene entry inside a scene group. */
    enum SceneGroupBlendMode {
        /** Overwrites lower-priority scene parameter values. */
        OVERWRITE,
        /** Adds parameter deltas onto lower-priority scene values. */
        ADDITIVE
    }

    /** Mutation operation on Physics Simulator playlists or scene groups. */
    enum PlaylistMutationAction {
        /** Creates a new playlist. */
        CREATE_PLAYLIST,
        /** Renames an existing playlist. */
        RENAME_PLAYLIST,
        /** Duplicates an existing playlist. */
        DUPLICATE_PLAYLIST,
        /** Deletes an existing playlist. */
        DELETE_PLAYLIST,
        /** Selects the active playlist. */
        SELECT_PLAYLIST,
        /** Creates a new scene group. */
        CREATE_SCENE_GROUP,
        /** Renames an existing scene group. */
        RENAME_SCENE_GROUP,
        /** Deletes an existing scene group. */
        DELETE_SCENE_GROUP,
        /** Selects the active scene group. */
        SELECT_SCENE_GROUP,
        /** Appends a scene or group item to a playlist. */
        ADD_PLAYLIST_ITEM,
        /** Removes an item from a playlist by index. */
        REMOVE_PLAYLIST_ITEM,
        /** Duplicates an existing scene group with a deep copy of its blend items. */
        DUPLICATE_SCENE_GROUP,
        /** Appends a scene blend item to a scene group. */
        ADD_SCENE_GROUP_ITEM,
        /** Updates blend mode and/or weight of an item inside a scene group. */
        UPDATE_SCENE_GROUP_ITEM,
        /** Removes a scene blend item from a scene group by index. */
        REMOVE_SCENE_GROUP_ITEM,
        /** Moves a playlist item from {@code itemIndex} to {@code targetIndex}. */
        REORDER_PLAYLIST_ITEM,
        /** Moves a scene group blend item from {@code itemIndex} to {@code targetIndex}. */
        REORDER_SCENE_GROUP_ITEM
    }

    /**
     * Normalization range used by physics input presets.
     * @param min the min
     * @param defaultValue the default value
     * @param max the max
     */
    record NormalizationRange(float min, float defaultValue, float max) {

        /**
         * Validates finite normalization bounds.
         * @param min the min
         * @param defaultValue the default value
         * @param max the max
         */
        public NormalizationRange {
            PhysicsSimulatorRequestValidation.validateNormalizationRange(min, defaultValue, max);
        }
    }

    /**
     * Input driver entry stored inside an input preset.
     * @param parameterId the parameter ID
     * @param type the type
     * @param weight the weight
     * @param reverse the reverse
     */
    record InputPresetEntry(String parameterId, String type, float weight, boolean reverse) {

        /**
         * Validates required identifier, type, and finite weight.
         * @param parameterId the parameter ID
         * @param type the type
         * @param weight the weight
         * @param reverse the reverse
         */
        public InputPresetEntry {
            PhysicsSimulatorRequestValidation.validateInputPresetEntry(parameterId, type, weight);
        }
    }

    /**
     * Pendulum segment entry stored inside a physical-model preset.
     * @param index the index
     * @param x the x
     * @param y the y
     * @param mobility the mobility
     * @param delay the delay
     * @param acceleration the acceleration
     * @param length the length
     */
    record PendulumPresetVertex(
            int index, float x, float y, float mobility, float delay, float acceleration, float length) {

        /**
         * Validates non-negative segment index, finite parameters, and non-negative length.
         * @param index the index
         * @param x the x
         * @param y the y
         * @param mobility the mobility
         * @param delay the delay
         * @param acceleration the acceleration
         * @param length the length
         */
        public PendulumPresetVertex {
            PhysicsSimulatorRequestValidation.validatePendulumVertex(
                    index, x, y, mobility, delay, acceleration, length);
        }
    }

    /**
     * Immutable snapshot of one Cubism physics preset.
     * @param key the key
     * @param name the name
     * @param displayName the display name
     * @param aliasName the alias name
     * @param kind the kind
     * @param builtIn the built in
     * @param positionNormalization the position normalization
     * @param angleNormalization the angle normalization
     * @param inputs the inputs
     * @param vertices the vertices
     */
    record PresetEntry(
            String key,
            String name,
            String displayName,
            String aliasName,
            PresetKind kind,
            boolean builtIn,
            NormalizationRange positionNormalization,
            NormalizationRange angleNormalization,
            List<InputPresetEntry> inputs,
            List<PendulumPresetVertex> vertices) {

        /**
         * Normalizes optional metadata and creates immutable lists.
         * @param key the key
         * @param name the name
         * @param displayName the display name
         * @param aliasName the alias name
         * @param kind the kind
         * @param builtIn the built in
         * @param positionNormalization the position normalization
         * @param angleNormalization the angle normalization
         * @param inputs the inputs
         * @param vertices the vertices
         */
        public PresetEntry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            displayName = displayName == null || displayName.isBlank() ? name : displayName;
            aliasName = aliasName == null ? "" : aliasName;
            inputs = inputs == null ? List.of() : List.copyOf(inputs);
            vertices = vertices == null ? List.of() : List.copyOf(vertices);
        }
    }

    /**
     * Snapshot of all physics presets visible to the Cubism host.
     * @param available the available
     * @param inputPresets the input presets
     * @param pendulumPresets the pendulum presets
     */
    record PresetCatalog(boolean available, List<PresetEntry> inputPresets, List<PresetEntry> pendulumPresets) {

        /**
         * Copies preset lists defensively.
         * @param available the available
         * @param inputPresets the input presets
         * @param pendulumPresets the pendulum presets
         */
        public PresetCatalog {
            inputPresets = inputPresets == null ? List.of() : List.copyOf(inputPresets);
            pendulumPresets = pendulumPresets == null ? List.of() : List.copyOf(pendulumPresets);
        }
    }

    /**
     * Request to create or overwrite a user-defined physics preset.
     * @param kind the kind
     * @param name the name
     * @param overwrite the overwrite
     * @param positionNormalization the position normalization
     * @param angleNormalization the angle normalization
     * @param inputs the inputs
     * @param vertices the vertices
     */
    record CreatePresetRequest(
            PresetKind kind,
            String name,
            boolean overwrite,
            NormalizationRange positionNormalization,
            NormalizationRange angleNormalization,
            List<InputPresetEntry> inputs,
            List<PendulumPresetVertex> vertices) {

        /**
         * Validates kind, non-blank preset name, and immutable item lists.
         * @param kind the kind
         * @param name the name
         * @param overwrite the overwrite
         * @param positionNormalization the position normalization
         * @param angleNormalization the angle normalization
         * @param inputs the inputs
         * @param vertices the vertices
         */
        public CreatePresetRequest {
            Objects.requireNonNull(kind, "kind");
            PhysicsSimulatorRequestValidation.requireNonBlank(name, "name", "Preset name must not be blank.");
            inputs = PhysicsSimulatorRequestValidation.copyOrEmpty(inputs);
            vertices = PhysicsSimulatorRequestValidation.copyOrEmpty(vertices);
        }
    }

    /**
     * Request to apply named input and/or pendulum presets to a physics group.
     * @param groupId the group ID
     * @param groupName the group name
     * @param inputPresetName the input preset name
     * @param pendulumPresetName the pendulum preset name
     * @param createIfMissing the create if missing
     */
    record ApplyPresetRequest(
            String groupId,
            String groupName,
            String inputPresetName,
            String pendulumPresetName,
            boolean createIfMissing) {

        /**
         * Validates target group identifier and ensures at least one preset is specified.
         * @param groupId the group ID
         * @param groupName the group name
         * @param inputPresetName the input preset name
         * @param pendulumPresetName the pendulum preset name
         * @param createIfMissing the create if missing
         */
        public ApplyPresetRequest {
            groupName = PhysicsSimulatorRequestValidation.validateApplyPreset(
                    groupId, groupName, inputPresetName, pendulumPresetName);
        }
    }

    /**
     * Request to run a deterministic physics simulation sweep on the active model.
     * @param groupIds the group IDs
     * @param stepsPerSweep the steps per sweep
     * @param excitationAmplitude the excitation amplitude
     * @param applyToLiveOutputs the apply to live outputs
     */
    record SimulationRequest(
            List<String> groupIds, int stepsPerSweep, float excitationAmplitude, boolean applyToLiveOutputs) {

        /**
         * Validates step budget and excitation amplitude.
         * @param groupIds the group IDs
         * @param stepsPerSweep the steps per sweep
         * @param excitationAmplitude the excitation amplitude
         * @param applyToLiveOutputs the apply to live outputs
         */
        public SimulationRequest {
            groupIds = PhysicsSimulatorRequestValidation.copyOrEmpty(groupIds);
            PhysicsSimulatorRequestValidation.validateSimulationRequest(stepsPerSweep, excitationAmplitude);
        }
    }

    /**
     * Peak output measurement observed for one physics output binding during simulation.
     * @param groupId the group ID
     * @param parameterId the parameter ID
     * @param vertexIndex the vertex index
     * @param type the type
     * @param weight the weight
     * @param scale the scale
     * @param peakNegative the peak negative
     * @param peakPositive the peak positive
     * @param maxOutputPercent the max output percent
     */
    record SimulatedOutputMetric(
            String groupId,
            String parameterId,
            int vertexIndex,
            String type,
            float weight,
            float scale,
            float peakNegative,
            float peakPositive,
            float maxOutputPercent) {

        /**
         * Validates identifiers and finite metric values.
         * @param groupId the group ID
         * @param parameterId the parameter ID
         * @param vertexIndex the vertex index
         * @param type the type
         * @param weight the weight
         * @param scale the scale
         * @param peakNegative the peak negative
         * @param peakPositive the peak positive
         * @param maxOutputPercent the max output percent
         */
        public SimulatedOutputMetric {
            Objects.requireNonNull(groupId, "groupId");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Outcome of a deterministic physics simulation sweep.
     * @param available the available
     * @param effectiveFps the effective FPS
     * @param totalSteps the total steps
     * @param outputs the outputs
     */
    record SimulationResult(boolean available, int effectiveFps, int totalSteps, List<SimulatedOutputMetric> outputs) {

        /**
         * Copies output metric list defensively.
         * @param available the available
         * @param effectiveFps the effective FPS
         * @param totalSteps the total steps
         * @param outputs the outputs
         */
        public SimulationResult {
            outputs = outputs == null ? List.of() : List.copyOf(outputs);
        }
    }

    /**
     * Request to run a deterministic 60Hz transient or hold-and-release physics audit.
     * @param groupIds physics group IDs to audit (empty means all enabled groups)
     * @param mode audit mode: {@code "transient"} or {@code "release_response"}
     * @param scenarios optional explicit scenario names; defaults to the mode's canonical set when empty
     * @param warmupFrames neutral pre-roll frames at 60Hz (default 120)
     * @param excitationFrames active excitation frames at 60Hz (default 240)
     * @param decayFrames post-excitation hold/decay frames at 60Hz (default 180)
     * @param excitationAmplitude excitation scale factor (positive finite, default 1.0)
     * @param applyToLiveOutputs whether peak trackers may remain updated (default false for read-only audit)
     * @param maxSaturationTimeRatio saturation time ratio gate threshold (default 0.05)
     * @param maxResidualAfter2sPercent residual percentage after 2.0s stop gate threshold (default 5.0)
     * @param includeTrace whether to include downsampled time-series traces
     * @param traceSampleInterval frame stride when {@code includeTrace} is true (default 6)
     * @param maxTotalFrames hard cap on total 60Hz frames executed in one audit call
     */
    @CubismEditor(from = "5.0.00")
    record TransientSimulationRequest(
            List<String> groupIds,
            String mode,
            List<String> scenarios,
            int warmupFrames,
            int excitationFrames,
            int decayFrames,
            float excitationAmplitude,
            boolean applyToLiveOutputs,
            float maxSaturationTimeRatio,
            float maxResidualAfter2sPercent,
            boolean includeTrace,
            int traceSampleInterval,
            int maxTotalFrames) {

        /** Scenario constant for 60Hz deterministic 1.0s hold and release-to-3.5s step response. */
        public static final String SCENARIO_STEP_HOLD = "step_hold";
        /** Default warmup frame count for {@link #SCENARIO_STEP_HOLD} at 60Hz (1.0 second). */
        public static final int STEP_HOLD_WARMUP_FRAMES = 60;
        /** Default hold excitation frame count for {@link #SCENARIO_STEP_HOLD} at 60Hz (1.0 second). */
        public static final int STEP_HOLD_EXCITATION_FRAMES = 60;
        /** Default post-release decay frame count for {@link #SCENARIO_STEP_HOLD} at 60Hz (2.5 seconds). */
        public static final int STEP_HOLD_DECAY_FRAMES = 150;
        /** Mode constant for multi-frequency and expressive transient waveform audits. */
        public static final String MODE_TRANSIENT = "transient";
        /** Mode constant for 1f/15f/30f cosine-ramp hold-and-release response audits. */
        public static final String MODE_RELEASE_RESPONSE = "release_response";
        /** Default warmup frame count at 60Hz (2.0 seconds). */
        public static final int DEFAULT_WARMUP_FRAMES = 120;
        /** Default excitation frame count at 60Hz (4.0 seconds). */
        public static final int DEFAULT_EXCITATION_FRAMES = 240;
        /** Default decay frame count at 60Hz (3.0 seconds). */
        public static final int DEFAULT_DECAY_FRAMES = 180;
        /** Default saturation time ratio gate threshold (5%). */
        public static final float DEFAULT_MAX_SATURATION_TIME_RATIO = 0.05F;
        /** Default residual-after-2s-stop gate threshold (5%). */
        public static final float DEFAULT_MAX_RESIDUAL_AFTER_2S_PERCENT = 5.0F;
        /** Default frame stride for downsampled trace output. */
        public static final int DEFAULT_TRACE_SAMPLE_INTERVAL = 6;
        /** Default frame budget for one transient audit call. */
        public static final int DEFAULT_MAX_TOTAL_FRAMES = 24000;
        /** Maximum permitted frame budget for one transient audit call. */
        public static final int HARD_MAX_TOTAL_FRAMES = 60000;

        /**
         * Creates a read-only 60Hz deterministic step-hold request (1.0s hold + 2.5s decay = 3.5s).
         * @param groupIds target physics group IDs
         * @param traceSampleInterval trace sampling stride (for example {@code 1} for full 60Hz)
         * @return a configured read-only step-hold transient simulation request
         */
        public static TransientSimulationRequest stepHold(final List<String> groupIds, final int traceSampleInterval) {
            return PhysicsSimulatorRequestValidation.stepHoldRequest(groupIds, traceSampleInterval);
        }

        /**
         * Validates and normalizes transient simulation parameters.
         * @param groupIds physics group IDs
         * @param mode audit mode
         * @param scenarios scenario list
         * @param warmupFrames warmup frames
         * @param excitationFrames excitation frames
         * @param decayFrames decay frames
         * @param excitationAmplitude excitation amplitude
         * @param applyToLiveOutputs apply to live outputs flag
         * @param maxSaturationTimeRatio saturation gate threshold
         * @param maxResidualAfter2sPercent residual gate threshold
         * @param includeTrace include downsampled trace flag
         * @param traceSampleInterval trace stride
         * @param maxTotalFrames hard frame budget
         */
        public TransientSimulationRequest {
            groupIds = groupIds == null ? List.of() : List.copyOf(groupIds);
            mode = PhysicsSimulatorRequestValidation.validateTransientRequest(
                    mode,
                    warmupFrames,
                    excitationFrames,
                    decayFrames,
                    excitationAmplitude,
                    maxSaturationTimeRatio,
                    maxResidualAfter2sPercent,
                    traceSampleInterval,
                    maxTotalFrames);
            scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
        }
    }

    /**
     * 60Hz transient audit metrics recorded for one physics output channel in one scenario.
     * @param scenario the scenario identifier
     * @param groupId the physics group ID
     * @param parameterId the bound output parameter ID
     * @param vertexIndex the pendulum vertex index
     * @param type the output type (X, Y, ANGLE)
     * @param weight the output weight
     * @param scale the effective output scale
     * @param peakNegative the minimum observed output value
     * @param peakPositive the maximum observed output value
     * @param peakRatio ratio of peak absolute output to parameter max absolute bound
     * @param saturationTimeRatio fraction of active frames saturated at parameter bounds
     * @param residualAfter2sStop residual oscillation percentage after 2.0 seconds of stop
     * @param settleSeconds elapsed seconds after excitation stop until output settles
     * @param lastSecondSpan peak-to-peak span over the last 60 frames of decay
     * @param saturationPassed whether {@code saturationTimeRatio} passed the gate threshold
     * @param residualPassed whether {@code residualAfter2sStop} passed the gate threshold
     * @param sampledTrace optional downsampled per-frame trace values
     * @param reach unclamped peak swing ratio relative to parameter half-range
     * @param normalizedSampledTrace optional downsampled trace normalized to parameter half-range
     */
    @CubismEditor(from = "5.0.00")
    record TransientChannelMetric(
            String scenario,
            String groupId,
            String parameterId,
            int vertexIndex,
            String type,
            float weight,
            float scale,
            float peakNegative,
            float peakPositive,
            float peakRatio,
            float saturationTimeRatio,
            float residualAfter2sStop,
            float settleSeconds,
            float lastSecondSpan,
            boolean saturationPassed,
            boolean residualPassed,
            List<Float> sampledTrace,
            float reach,
            List<Float> normalizedSampledTrace) {

        /**
         * Backward-compatible constructor defaulting {@code reach} to {@code peakRatio} and {@code normalizedSampledTrace} to empty.
         * @param scenario scenario identifier
         * @param groupId group ID
         * @param parameterId parameter ID
         * @param vertexIndex vertex index
         * @param type output type
         * @param weight output weight
         * @param scale output scale
         * @param peakNegative peak negative
         * @param peakPositive peak positive
         * @param peakRatio peak ratio
         * @param saturationTimeRatio saturation time ratio
         * @param residualAfter2sStop residual after 2s stop percentage
         * @param settleSeconds settle time in seconds
         * @param lastSecondSpan last-second peak-to-peak span
         * @param saturationPassed saturation gate result
         * @param residualPassed residual gate result
         * @param sampledTrace downsampled trace
         */
        public TransientChannelMetric(
                final String scenario,
                final String groupId,
                final String parameterId,
                final int vertexIndex,
                final String type,
                final float weight,
                final float scale,
                final float peakNegative,
                final float peakPositive,
                final float peakRatio,
                final float saturationTimeRatio,
                final float residualAfter2sStop,
                final float settleSeconds,
                final float lastSecondSpan,
                final boolean saturationPassed,
                final boolean residualPassed,
                final List<Float> sampledTrace) {
            this(
                    scenario,
                    groupId,
                    parameterId,
                    vertexIndex,
                    type,
                    weight,
                    scale,
                    peakNegative,
                    peakPositive,
                    peakRatio,
                    saturationTimeRatio,
                    residualAfter2sStop,
                    settleSeconds,
                    lastSecondSpan,
                    saturationPassed,
                    residualPassed,
                    sampledTrace,
                    peakRatio,
                    List.of());
        }

        /**
         * Validates identifiers and defensively copies the sampled trace lists.
         * @param scenario scenario identifier
         * @param groupId group ID
         * @param parameterId parameter ID
         * @param vertexIndex vertex index
         * @param type output type
         * @param weight output weight
         * @param scale output scale
         * @param peakNegative peak negative
         * @param peakPositive peak positive
         * @param peakRatio peak ratio
         * @param saturationTimeRatio saturation time ratio
         * @param residualAfter2sStop residual after 2s stop percentage
         * @param settleSeconds settle time in seconds
         * @param lastSecondSpan last-second peak-to-peak span
         * @param saturationPassed saturation gate result
         * @param residualPassed residual gate result
         * @param sampledTrace downsampled trace
         * @param reach unclamped peak swing ratio relative to parameter half-range
         * @param normalizedSampledTrace downsampled trace normalized to parameter half-range
         */
        public TransientChannelMetric {
            Objects.requireNonNull(scenario, "scenario");
            Objects.requireNonNull(groupId, "groupId");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(type, "type");
            sampledTrace = sampledTrace == null ? List.of() : List.copyOf(sampledTrace);
            normalizedSampledTrace = normalizedSampledTrace == null ? List.of() : List.copyOf(normalizedSampledTrace);
        }
    }

    /**
     * 60Hz hold-and-release pendulum response metrics for one cosine-ramp scenario and group.
     * @param scenario the scenario identifier (e.g. {@code "release_1f"}, {@code "release_15f"}, {@code "release_30f"})
     * @param rampFrames the cosine ramp duration in frames (1, 15, or 30)
     * @param groupId the physics group ID
     * @param inputParameterId the driven input parameter ID
     * @param maxRootStep maximum single-frame Euclidean displacement of the root moving vertex
     * @param maxTipStep maximum single-frame Euclidean displacement of the tip vertex
     * @param mirroredTipSpan maximum mirrored tip span across positive and negative directional runs
     * @param halfMirrorError half-mirror asymmetry error between positive and negative directional runs
     * @param lastSecondSpan peak-to-peak tip displacement span over the final 60 frames
     * @param settleSeconds elapsed seconds after release until tip motion settles
     * @param sampledPositiveTrace optional downsampled positive-direction tip displacement trace
     * @param sampledNegativeTrace optional downsampled negative-direction tip displacement trace
     */
    @CubismEditor(from = "5.0.00")
    record ReleaseResponseMetric(
            String scenario,
            int rampFrames,
            String groupId,
            String inputParameterId,
            float maxRootStep,
            float maxTipStep,
            float mirroredTipSpan,
            float halfMirrorError,
            float lastSecondSpan,
            float settleSeconds,
            List<Float> sampledPositiveTrace,
            List<Float> sampledNegativeTrace) {

        /**
         * Validates identifiers and defensively copies sampled traces.
         * @param scenario scenario identifier
         * @param rampFrames ramp frames
         * @param groupId group ID
         * @param inputParameterId input parameter ID
         * @param maxRootStep max root step
         * @param maxTipStep max tip step
         * @param mirroredTipSpan mirrored tip span
         * @param halfMirrorError half mirror error
         * @param lastSecondSpan last-second span
         * @param settleSeconds settle seconds
         * @param sampledPositiveTrace positive trace
         * @param sampledNegativeTrace negative trace
         */
        public ReleaseResponseMetric {
            PhysicsSimulatorRequestValidation.validateReleaseResponseMetric(
                    scenario, groupId, inputParameterId, rampFrames);
            sampledPositiveTrace = PhysicsSimulatorRequestValidation.copyOrEmpty(sampledPositiveTrace);
            sampledNegativeTrace = PhysicsSimulatorRequestValidation.copyOrEmpty(sampledNegativeTrace);
        }
    }

    /**
     * Aggregated outcome of a deterministic 60Hz transient or hold-and-release physics audit.
     * @param available whether native physics simulation was available
     * @param effectiveFps simulation frequency in Hz (60)
     * @param totalSteps total 60Hz ticks executed across all scenarios and groups
     * @param passed whether all evaluated gates passed
     * @param violations list of gate violation descriptions
     * @param channels per-channel transient audit metrics
     * @param releaseResponses per-group hold-and-release response metrics
     * @param sampledInputTrace optional downsampled normalized input excitation trace
     */
    @CubismEditor(from = "5.0.00")
    record TransientSimulationResult(
            boolean available,
            int effectiveFps,
            int totalSteps,
            boolean passed,
            List<String> violations,
            List<TransientChannelMetric> channels,
            List<ReleaseResponseMetric> releaseResponses,
            List<Float> sampledInputTrace) {

        /**
         * Backward-compatible constructor defaulting {@code sampledInputTrace} to empty.
         * @param available availability flag
         * @param effectiveFps effective FPS
         * @param totalSteps total steps
         * @param passed overall gate pass flag
         * @param violations violations list
         * @param channels transient channel metrics
         * @param releaseResponses release response metrics
         */
        public TransientSimulationResult(
                final boolean available,
                final int effectiveFps,
                final int totalSteps,
                final boolean passed,
                final List<String> violations,
                final List<TransientChannelMetric> channels,
                final List<ReleaseResponseMetric> releaseResponses) {
            this(available, effectiveFps, totalSteps, passed, violations, channels, releaseResponses, List.of());
        }

        /**
         * Defensively copies result collections.
         * @param available availability flag
         * @param effectiveFps effective FPS
         * @param totalSteps total steps
         * @param passed overall gate pass flag
         * @param violations violations list
         * @param channels transient channel metrics
         * @param releaseResponses release response metrics
         * @param sampledInputTrace optional downsampled normalized input excitation trace
         */
        public TransientSimulationResult {
            violations = violations == null ? List.of() : List.copyOf(violations);
            channels = channels == null ? List.of() : List.copyOf(channels);
            releaseResponses = releaseResponses == null ? List.of() : List.copyOf(releaseResponses);
            sampledInputTrace = sampledInputTrace == null ? List.of() : List.copyOf(sampledInputTrace);
        }
    }

    /**
     * Request to boost, reduce, fit, or reset physics output scale factors.
     * @param action the action
     * @param groupIds the group IDs
     * @param simulateBeforeAdjust the simulate before adjust
     * @param targetPercent the target percent
     * @param maxScale the max scale
     * @param autoUpdateMaxOutput the auto update max output
     */
    record OutputAdjustmentRequest(
            OutputAdjustmentAction action,
            List<String> groupIds,
            boolean simulateBeforeAdjust,
            float targetPercent,
            float maxScale,
            Boolean autoUpdateMaxOutput) {

        /**
         * Validates action and positive target/cap values.
         * @param action the action
         * @param groupIds the group IDs
         * @param simulateBeforeAdjust the simulate before adjust
         * @param targetPercent the target percent
         * @param maxScale the max scale
         * @param autoUpdateMaxOutput the auto update max output
         */
        public OutputAdjustmentRequest {
            PhysicsSimulatorRequestValidation.validateOutputAdjustment(action, targetPercent, maxScale);
            groupIds = PhysicsSimulatorRequestValidation.copyOrEmpty(groupIds);
        }
    }

    /**
     * Before-and-after scale record for one physics output binding.
     * @param groupId the group ID
     * @param parameterId the parameter ID
     * @param vertexIndex the vertex index
     * @param type the type
     * @param previousScale the previous scale
     * @param newScale the new scale
     * @param measuredMaxOutputPercent the measured max output percent
     * @param adjusted the adjusted
     */
    record AdjustedOutputScale(
            String groupId,
            String parameterId,
            int vertexIndex,
            String type,
            float previousScale,
            float newScale,
            float measuredMaxOutputPercent,
            boolean adjusted) {

        /**
         * Validates required identifiers.
         * @param groupId the group ID
         * @param parameterId the parameter ID
         * @param vertexIndex the vertex index
         * @param type the type
         * @param previousScale the previous scale
         * @param newScale the new scale
         * @param measuredMaxOutputPercent the measured max output percent
         * @param adjusted the adjusted
         */
        public AdjustedOutputScale {
            Objects.requireNonNull(groupId, "groupId");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Outcome of an output scale adjustment or reset operation.
     * @param available the available
     * @param action the action
     * @param outputs the outputs
     */
    record OutputAdjustmentResult(boolean available, OutputAdjustmentAction action, List<AdjustedOutputScale> outputs) {

        /**
         * Copies adjusted output records defensively.
         * @param available the available
         * @param action the action
         * @param outputs the outputs
         */
        public OutputAdjustmentResult {
            Objects.requireNonNull(action, "action");
            outputs = outputs == null ? List.of() : List.copyOf(outputs);
        }
    }

    /**
     * Outcome of importing a {@code .physics3.json} payload into the active model.
     * @param available the available
     * @param imported the imported
     * @param errors the errors
     * @param warnings the warnings
     * @param settingFps the setting FPS
     */
    record PhysicsJsonImportResult(
            boolean available,
            boolean imported,
            List<String> errors,
            Map<String, List<String>> warnings,
            Integer settingFps) {

        /**
         * Copies error and warning collections defensively.
         * @param available the available
         * @param imported the imported
         * @param errors the errors
         * @param warnings the warnings
         * @param settingFps the setting FPS
         */
        public PhysicsJsonImportResult {
            errors = errors == null ? List.of() : List.copyOf(errors);
            warnings = warnings == null ? Map.of() : Map.copyOf(warnings);
        }
    }

    /**
     * Outcome of exporting the active model's {@code .physics3.json} document.
     * @param available the available
     * @param jsonContent the JSON content
     * @param warnings the warnings
     */
    record PhysicsJsonExportResult(boolean available, String jsonContent, List<String> warnings) {

        /**
         * Normalizes content and copies warnings defensively.
         * @param available the available
         * @param jsonContent the JSON content
         * @param warnings the warnings
         */
        public PhysicsJsonExportResult {
            jsonContent = jsonContent == null ? "" : jsonContent;
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
    }

    /**
     * Persisted cursor-tracking binding for one model parameter.
     * @param parameterId the parameter ID
     * @param axis the axis
     * @param weight the weight
     */
    record CursorTrackingBinding(String parameterId, CursorAxis axis, float weight) {

        /**
         * Validates parameter identifier, axis, and finite weight.
         * @param parameterId the parameter ID
         * @param axis the axis
         * @param weight the weight
         */
        public CursorTrackingBinding {
            PhysicsSimulatorRequestValidation.validateCursorTrackingBinding(parameterId, axis, weight);
        }
    }

    /**
     * Entry inside a simulator playlist or scene group.
     * @param id the ID
     * @param name the name
     * @param kind the kind
     * @param durationSeconds the duration seconds
     */
    record PlaylistItemEntry(String id, String name, String kind, float durationSeconds) {

        /**
         * Normalizes optional labels.
         * @param id the ID
         * @param name the name
         * @param kind the kind
         * @param durationSeconds the duration seconds
         */
        public PlaylistItemEntry {
            id = id == null ? "" : id;
            name = name == null ? "" : name;
            kind = kind == null ? "" : kind;
        }
    }

    /**
     * Snapshot of one simulator playlist.
     * @param id the ID
     * @param name the name
     * @param items the items
     */
    record PlaylistEntry(String id, String name, List<PlaylistItemEntry> items) {

        /**
         * Copies items defensively.
         * @param id the ID
         * @param name the name
         * @param items the items
         */
        public PlaylistEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /**
     * Blended scene entry inside a simulator scene group.
     * @param sceneId the referenced scene GUID
     * @param sceneName the resolved scene name
     * @param blendMode the scene blend mode
     * @param weight the blend weight
     * @param durationSeconds the resolved scene duration in seconds
     */
    record SceneGroupItemEntry(
            String sceneId, String sceneName, SceneGroupBlendMode blendMode, float weight, float durationSeconds) {

        /**
         * Normalizes optional labels and validates finite weight.
         * @param sceneId the referenced scene GUID
         * @param sceneName the resolved scene name
         * @param blendMode the scene blend mode
         * @param weight the blend weight
         * @param durationSeconds the resolved scene duration in seconds
         */
        public SceneGroupItemEntry {
            sceneId = PhysicsSimulatorRequestValidation.nonNullOrEmpty(sceneId);
            sceneName = PhysicsSimulatorRequestValidation.nonNullOrEmpty(sceneName);
            blendMode = blendMode == null ? SceneGroupBlendMode.OVERWRITE : blendMode;
            PhysicsSimulatorRequestValidation.validateFiniteWeight(weight);
        }
    }

    /**
     * Snapshot of one simulator scene group.
     * @param id the ID
     * @param name the name
     * @param items the legacy playlist-shaped item projections
     * @param blendItems the scene group blend items with mode and weight
     */
    record SceneGroupEntry(
            String id, String name, List<PlaylistItemEntry> items, List<SceneGroupItemEntry> blendItems) {

        /**
         * Copies item lists defensively.
         * @param id the ID
         * @param name the name
         * @param items the legacy playlist-shaped item projections
         * @param blendItems the scene group blend items with mode and weight
         */
        public SceneGroupEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            items = items == null ? List.of() : List.copyOf(items);
            blendItems = blendItems == null ? List.of() : List.copyOf(blendItems);
        }

        /**
         * Backward-compatible constructor omitting blend item details.
         * @param id the ID
         * @param name the name
         * @param items the items
         */
        public SceneGroupEntry(final String id, final String name, final List<PlaylistItemEntry> items) {
            this(id, name, items, List.of());
        }
    }

    /**
     * Snapshot of playlists and scene groups visible to the Physics Simulator.
     * @param available the available
     * @param animationLinked the animation linked
     * @param selectedPlaylistId the selected playlist ID
     * @param selectedSceneGroupId the selected scene group ID
     * @param playlists the playlists
     * @param sceneGroups the scene groups
     */
    record PlaylistCatalog(
            boolean available,
            boolean animationLinked,
            String selectedPlaylistId,
            String selectedSceneGroupId,
            List<PlaylistEntry> playlists,
            List<SceneGroupEntry> sceneGroups) {

        /**
         * Copies playlist and scene-group lists defensively.
         * @param available the available
         * @param animationLinked the animation linked
         * @param selectedPlaylistId the selected playlist ID
         * @param selectedSceneGroupId the selected scene group ID
         * @param playlists the playlists
         * @param sceneGroups the scene groups
         */
        public PlaylistCatalog {
            selectedPlaylistId = selectedPlaylistId == null ? "" : selectedPlaylistId;
            selectedSceneGroupId = selectedSceneGroupId == null ? "" : selectedSceneGroupId;
            playlists = playlists == null ? List.of() : List.copyOf(playlists);
            sceneGroups = sceneGroups == null ? List.of() : List.copyOf(sceneGroups);
        }
    }

    /**
     * Request to mutate playlists or scene groups.
     * @param action the action
     * @param targetId the target ID
     * @param name the name
     * @param newName the new name
     * @param itemId the item ID
     * @param itemIndex the item index
     * @param blendMode optional scene group blend mode
     * @param weight optional scene group blend weight
     * @param targetIndex optional destination index for reorder operations
     */
    record PlaylistMutationRequest(
            PlaylistMutationAction action,
            String targetId,
            String name,
            String newName,
            String itemId,
            int itemIndex,
            SceneGroupBlendMode blendMode,
            Float weight,
            Integer targetIndex) {

        /**
         * Validates required mutation action and normalizes optional strings.
         * @param action the action
         * @param targetId the target ID
         * @param name the name
         * @param newName the new name
         * @param itemId the item ID
         * @param itemIndex the item index
         * @param blendMode optional scene group blend mode
         * @param weight optional scene group blend weight
         * @param targetIndex optional destination index for reorder operations
         */
        public PlaylistMutationRequest {
            Objects.requireNonNull(action, "action");
            targetId = PhysicsSimulatorRequestValidation.nonNullOrEmpty(targetId);
            name = PhysicsSimulatorRequestValidation.nonNullOrEmpty(name);
            newName = PhysicsSimulatorRequestValidation.nonNullOrEmpty(newName);
            itemId = PhysicsSimulatorRequestValidation.nonNullOrEmpty(itemId);
            PhysicsSimulatorRequestValidation.validateFiniteWeight(weight);
        }

        /**
         * Backward-compatible constructor omitting scene group blend and reorder fields.
         * @param action the action
         * @param targetId the target ID
         * @param name the name
         * @param newName the new name
         * @param itemId the item ID
         * @param itemIndex the item index
         */
        public PlaylistMutationRequest(
                final PlaylistMutationAction action,
                final String targetId,
                final String name,
                final String newName,
                final String itemId,
                final int itemIndex) {
            this(action, targetId, name, newName, itemId, itemIndex, null, null, null);
        }
    }

    /**
     * Enable state of one parameter inside a random pose preset.
     * @param parameterId the Cubism parameter ID string
     * @param enabled whether the parameter is included in random pose execution
     */
    record RandomPoseParameterEntry(String parameterId, boolean enabled) {

        /**
         * Validates non-blank parameter ID.
         * @param parameterId the Cubism parameter ID string
         * @param enabled whether the parameter is included in random pose execution
         */
        public RandomPoseParameterEntry {
            PhysicsSimulatorRequestValidation.requireNonBlank(
                    parameterId, "parameterId", "Random pose parameterId must not be blank.");
        }
    }

    /**
     * Expansion state of one parameter group inside a random pose preset.
     * @param groupId the Cubism parameter group ID string
     * @param expanded whether the parameter group is expanded in the random pose UI
     */
    record RandomPoseGroupEntry(String groupId, boolean expanded) {

        /**
         * Validates non-blank group ID.
         * @param groupId the Cubism parameter group ID string
         * @param expanded whether the parameter group is expanded in the random pose UI
         */
        public RandomPoseGroupEntry {
            PhysicsSimulatorRequestValidation.requireNonBlank(
                    groupId, "groupId", "Random pose groupId must not be blank.");
        }
    }

    /**
     * Snapshot of one random pose preset inside {@code CRandomPoseSettingManager}.
     * @param index the zero-based preset index
     * @param parameters the parameter enable entries
     * @param groups the parameter group expansion entries
     * @param scrollPosition the stored UI scroll position
     */
    record RandomPosePresetEntry(
            int index,
            List<RandomPoseParameterEntry> parameters,
            List<RandomPoseGroupEntry> groups,
            int scrollPosition) {

        /**
         * Copies parameter and group lists defensively.
         * @param index the zero-based preset index
         * @param parameters the parameter enable entries
         * @param groups the parameter group expansion entries
         * @param scrollPosition the stored UI scroll position
         */
        public RandomPosePresetEntry {
            parameters = parameters == null ? List.of() : List.copyOf(parameters);
            groups = groups == null ? List.of() : List.copyOf(groups);
        }
    }

    /**
     * Snapshot of the model's {@code CRandomPoseSettingManager}.
     * @param available whether random pose settings are available on the active model
     * @param currentIndex the active preset index (or {@code -1} when none is selected)
     * @param presets the configured presets
     */
    record RandomPoseCatalog(boolean available, int currentIndex, List<RandomPosePresetEntry> presets) {

        /**
         * Copies preset list defensively.
         * @param available whether random pose settings are available on the active model
         * @param currentIndex the active preset index (or {@code -1} when none is selected)
         * @param presets the configured presets
         */
        public RandomPoseCatalog {
            presets = presets == null ? List.of() : List.copyOf(presets);
        }
    }

    /**
     * Request to update {@code CRandomPoseSettingManager} state.
     * @param currentIndex optional new active preset index
     * @param presetIndex optional target preset index for parameter/group updates (defaults to active preset)
     * @param parameters optional parameter enable updates to merge into the target preset
     * @param groups optional group expansion updates to merge into the target preset
     */
    record RandomPoseUpdateRequest(
            Integer currentIndex,
            Integer presetIndex,
            List<RandomPoseParameterEntry> parameters,
            List<RandomPoseGroupEntry> groups) {

        /**
         * Copies optional update lists defensively.
         * @param currentIndex optional new active preset index
         * @param presetIndex optional target preset index for parameter/group updates
         * @param parameters optional parameter enable updates to merge into the target preset
         * @param groups optional group expansion updates to merge into the target preset
         */
        public RandomPoseUpdateRequest {
            parameters = parameters == null ? List.of() : List.copyOf(parameters);
            groups = groups == null ? List.of() : List.copyOf(groups);
        }
    }

    /**
     * Snapshot of the live Physics Simulator window and its toolbar/menu flags.
     * @param available the available
     * @param open the open
     * @param activeTab the active tab
     * @param selectedGroupId the selected group ID
     * @param physicsEnabled the physics enabled
     * @param cursorTrackingEnabled the cursor tracking enabled
     * @param autoBlinkEnabled the auto blink enabled
     * @param breathEnabled the breath enabled
     * @param hitAreaVisible the hit area visible
     * @param physicsLogEnabled the physics log enabled
     * @param angleInterpolationEnabled the angle interpolation enabled
     * @param autoUpdateMaxOutput the auto update max output
     * @param calculationFps the calculation FPS
     * @param previewZoom the preview zoom
     * @param previewMode the preview mode
     * @param playing the playing
     * @param loopEnabled the loop enabled
     * @param shuffleEnabled the shuffle enabled
     * @param fadeType the fade type
     * @param fadeDurationMs the fade duration ms
     * @param intervalMs the interval ms
     * @param selectedPlaylistId the selected playlist ID
     * @param selectedSceneItem the selected scene item
     */
    record SimulatorWindowState(
            boolean available,
            boolean open,
            SimulatorTab activeTab,
            String selectedGroupId,
            boolean physicsEnabled,
            boolean cursorTrackingEnabled,
            boolean autoBlinkEnabled,
            boolean breathEnabled,
            boolean hitAreaVisible,
            boolean physicsLogEnabled,
            boolean angleInterpolationEnabled,
            boolean autoUpdateMaxOutput,
            Integer calculationFps,
            float previewZoom,
            PreviewMode previewMode,
            boolean playing,
            boolean loopEnabled,
            boolean shuffleEnabled,
            FadeType fadeType,
            int fadeDurationMs,
            int intervalMs,
            String selectedPlaylistId,
            String selectedSceneItem) {

        /**
         * Normalizes nullable enums and strings.
         * @param available the available
         * @param open the open
         * @param activeTab the active tab
         * @param selectedGroupId the selected group ID
         * @param physicsEnabled the physics enabled
         * @param cursorTrackingEnabled the cursor tracking enabled
         * @param autoBlinkEnabled the auto blink enabled
         * @param breathEnabled the breath enabled
         * @param hitAreaVisible the hit area visible
         * @param physicsLogEnabled the physics log enabled
         * @param angleInterpolationEnabled the angle interpolation enabled
         * @param autoUpdateMaxOutput the auto update max output
         * @param calculationFps the calculation FPS
         * @param previewZoom the preview zoom
         * @param previewMode the preview mode
         * @param playing the playing
         * @param loopEnabled the loop enabled
         * @param shuffleEnabled the shuffle enabled
         * @param fadeType the fade type
         * @param fadeDurationMs the fade duration ms
         * @param intervalMs the interval ms
         * @param selectedPlaylistId the selected playlist ID
         * @param selectedSceneItem the selected scene item
         */
        public SimulatorWindowState {
            activeTab = activeTab == null ? SimulatorTab.PHYSICS : activeTab;
            selectedGroupId = selectedGroupId == null ? "" : selectedGroupId;
            previewMode = previewMode == null ? PreviewMode.MODE_A : previewMode;
            fadeType = fadeType == null ? FadeType.NONE : fadeType;
            selectedPlaylistId = selectedPlaylistId == null ? "" : selectedPlaylistId;
            selectedSceneItem = selectedSceneItem == null ? "" : selectedSceneItem;
        }

        /**
         * Returns an unavailable closed window state snapshot.
         * @param available the available
         * @return the closed
         */
        public static SimulatorWindowState closed(final boolean available) {
            return PhysicsSimulatorRequestValidation.closedWindowState(available);
        }
    }

    /**
     * Request to update live Physics Simulator window flags, playback, or menu actions.
     * @param physicsEnabled the physics enabled
     * @param cursorTrackingEnabled the cursor tracking enabled
     * @param autoBlinkEnabled the auto blink enabled
     * @param breathEnabled the breath enabled
     * @param hitAreaVisible the hit area visible
     * @param physicsLogEnabled the physics log enabled
     * @param angleInterpolationEnabled the angle interpolation enabled
     * @param autoUpdateMaxOutput the auto update max output
     * @param activeTab the active tab
     * @param selectedGroupId the selected group ID
     * @param calculationFps the calculation FPS
     * @param previewMode the preview mode
     * @param playbackAction the playback action
     * @param loopEnabled the loop enabled
     * @param shuffleEnabled the shuffle enabled
     * @param fadeType the fade type
     * @param fadeDurationMs the fade duration ms
     * @param intervalMs the interval ms
     * @param selectedPlaylistId the selected playlist ID
     * @param selectedSceneItem the selected scene item
     * @param triggerRandomPose the trigger random pose
     * @param resetParametersToDefault the reset parameters to default
     * @param undo the undo
     * @param redo the redo
     * @param copyOutputRows the copy output rows
     * @param pasteOutputRows the paste output rows
     */
    /**
     * Requested Physics Simulator window mutations, applied on the editor host thread.
     *
     * <p>See {@link PlaybackAction}: transport actions are validated first and currently fail with
     * {@link UnsupportedOperationException} on every mapped host version, whereas a request that
     * leaves {@code playbackAction} at {@link PlaybackAction#NONE} applies its selection, fade, and
     * interval changes normally.</p>
     */
    record WindowControlRequest(
            Boolean physicsEnabled,
            Boolean cursorTrackingEnabled,
            Boolean autoBlinkEnabled,
            Boolean breathEnabled,
            Boolean hitAreaVisible,
            Boolean physicsLogEnabled,
            Boolean angleInterpolationEnabled,
            Boolean autoUpdateMaxOutput,
            SimulatorTab activeTab,
            String selectedGroupId,
            Integer calculationFps,
            PreviewMode previewMode,
            PlaybackAction playbackAction,
            Boolean loopEnabled,
            Boolean shuffleEnabled,
            FadeType fadeType,
            Integer fadeDurationMs,
            Integer intervalMs,
            String selectedPlaylistId,
            String selectedSceneItem,
            boolean triggerRandomPose,
            boolean resetParametersToDefault,
            boolean undo,
            boolean redo,
            boolean copyOutputRows,
            boolean pasteOutputRows) {

        /**
         * Normalizes optional playback action.
         * @param physicsEnabled the physics enabled
         * @param cursorTrackingEnabled the cursor tracking enabled
         * @param autoBlinkEnabled the auto blink enabled
         * @param breathEnabled the breath enabled
         * @param hitAreaVisible the hit area visible
         * @param physicsLogEnabled the physics log enabled
         * @param angleInterpolationEnabled the angle interpolation enabled
         * @param autoUpdateMaxOutput the auto update max output
         * @param activeTab the active tab
         * @param selectedGroupId the selected group ID
         * @param calculationFps the calculation FPS
         * @param previewMode the preview mode
         * @param playbackAction the playback action
         * @param loopEnabled the loop enabled
         * @param shuffleEnabled the shuffle enabled
         * @param fadeType the fade type
         * @param fadeDurationMs the fade duration ms
         * @param intervalMs the interval ms
         * @param selectedPlaylistId the selected playlist ID
         * @param selectedSceneItem the selected scene item
         * @param triggerRandomPose the trigger random pose
         * @param resetParametersToDefault the reset parameters to default
         * @param undo the undo
         * @param redo the redo
         * @param copyOutputRows the copy output rows
         * @param pasteOutputRows the paste output rows
         */
        public WindowControlRequest {
            playbackAction = playbackAction == null ? PlaybackAction.NONE : playbackAction;
        }
    }

    /** Fail-closed sentinel returned when no native Physics Simulator provider is installed. */
    enum Unavailable implements PhysicsSimulatorService {
        /** Singleton unavailable instance. */
        INSTANCE;

        @Override
        public PresetCatalog listPresets() {
            return new PresetCatalog(false, List.of(), List.of());
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PresetEntry updatePreset(final CreatePresetRequest request) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PresetEntry renamePreset(final PresetKind kind, final String currentName, final String newName) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public boolean deletePreset(final PresetKind kind, final String name) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public byte[] exportPresetsXml() {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PresetCatalog resetPresets(final PresetKind kind) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PhysicsSettings applyPreset(final ApplyPresetRequest request) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public SimulationResult simulate(final SimulationRequest request) {
            return new SimulationResult(false, 0, 0, List.of());
        }

        @Override
        public TransientSimulationResult simulateTransient(final TransientSimulationRequest request) {
            return new TransientSimulationResult(false, 0, 0, true, List.of(), List.of(), List.of());
        }

        @Override
        public CompletionStage<TransientSimulationResult> simulateTransientAsync(
                final TransientSimulationRequest request) {
            Objects.requireNonNull(request, "request");
            return CompletableFuture.completedFuture(simulateTransient(request));
        }

        @Override
        public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
            return new OutputAdjustmentResult(
                    false, request == null ? OutputAdjustmentAction.BOOST : request.action(), List.of());
        }

        @Override
        public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
            return new PhysicsJsonExportResult(false, "", List.of());
        }

        @Override
        public int resetCalculationFps() {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public List<CursorTrackingBinding> cursorTrackingSettings() {
            return List.of();
        }

        @Override
        public List<CursorTrackingBinding> replaceCursorTrackingSettings(final List<CursorTrackingBinding> bindings) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public void resetParametersToDefault() {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public int cleanInvalidParameters() {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public SimulatorWindowState windowState() {
            return SimulatorWindowState.closed(false);
        }

        @Override
        public SimulatorWindowState openWindow() {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public boolean closeWindow() {
            return false;
        }

        @Override
        public SimulatorWindowState configureWindow(final WindowControlRequest request) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public PlaylistCatalog playlists() {
            return new PlaylistCatalog(false, false, "", "", List.of(), List.of());
        }

        @Override
        public PlaylistCatalog managePlaylists(final PlaylistMutationRequest request) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public RandomPoseCatalog randomPoseConfig() {
            return new RandomPoseCatalog(false, -1, List.of());
        }

        @Override
        public RandomPoseCatalog updateRandomPoseConfig(final RandomPoseUpdateRequest request) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }

        @Override
        public List<String> executeRandomPose(final Integer presetIndex) {
            throw new UnsupportedOperationException("Physics simulator service is unavailable.");
        }
    }
}
