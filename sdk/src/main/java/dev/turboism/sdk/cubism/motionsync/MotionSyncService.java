package dev.turboism.sdk.cubism.motionsync;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Exposes Cubism MotionSync preset management, standalone {@code .motionsync3.json} import/export
 * decoupled from full MOC3 export, event-driven Original Workflow Viewer ({@code OWViewer})
 * audio analysis preview, and headless native audio analysis backed by Cubism's companion
 * {@code Live2DCubismMotionSync.jar} engine.
 */
@CubismEditor(from = "5.0.00")
public interface MotionSyncService {

    /**
     * Lists all built-in and user-defined MotionSync presets visible to the host.
     *
     * @return immutable catalog snapshot of MotionSync presets
     */
    PresetCatalog listPresets();

    /**
     * Looks up a single MotionSync preset by ID or display name.
     *
     * @param idOrName preset identifier or display name
     * @return matching preset entry, or empty if not found
     */
    Optional<PresetEntry> preset(String idOrName);

    /**
     * Creates a user-defined MotionSync preset and persists it to Cubism's preset store.
     *
     * @param request preset creation specification
     * @return created preset snapshot
     */
    PresetEntry createPreset(CreatePresetRequest request);

    /**
     * Renames an existing MotionSync preset by ID and persists the preset store.
     *
     * @param presetId target preset identifier
     * @param newName replacement display name
     * @return updated preset snapshot
     */
    PresetEntry renamePreset(String presetId, String newName);

    /**
     * Deletes user-defined MotionSync presets by ID while preserving built-in defaults.
     *
     * @param presetIds preset identifiers requested for deletion
     * @return deletion summary listing deleted IDs and skipped built-in default IDs
     */
    DeletePresetsResult deletePresets(List<String> presetIds);

    /**
     * Exports the current merged MotionSync presets as a Cubism preset XML payload.
     *
     * @return UTF-8 XML bytes
     */
    byte[] exportPresetsXml();

    /**
     * Exports the supplied MotionSync settings list in Cubism {@code .motionsync3.json} format.
     *
     * @param settings ordered MotionSync settings to serialize
     * @return JSON export result
     */
    MotionSyncJsonExportResult exportPresetsJson(List<MotionSyncSettings.Setting> settings);

    /** Persists the current user-defined MotionSync preset store to disk. */
    void savePresets();

    /**
     * Resets user-defined MotionSync presets back to Cubism factory defaults.
     *
     * @return refreshed preset catalog after reset
     */
    PresetCatalog resetPresets();

    /**
     * Exports the active model's MotionSync settings in standalone {@code .motionsync3.json} format
     * without triggering a full MOC3 export.
     *
     * @return standalone JSON export result
     */
    MotionSyncJsonExportResult exportMotionSyncJson();

    /**
     * Exports the active model's MotionSync settings in standalone {@code .motionsync3.json} format
     * and writes the payload to {@code outputPath}.
     *
     * @param outputPath destination file path
     * @return standalone JSON export result
     */
    MotionSyncJsonExportResult exportMotionSyncJson(Path outputPath);

    /**
     * Exports the active model's MotionSync settings in standalone {@code .motionsync3.json} format
     * and writes the payload through an authorized {@link UserFileHandle} write grant.
     *
     * @param outputFile active write grant for the destination file
     * @return standalone JSON export result
     */
    MotionSyncJsonExportResult exportMotionSyncJson(UserFileHandle outputFile);

    /**
     * Parses a standalone {@code .motionsync3.json} payload and replaces the active model's
     * MotionSync settings inside a modeling {@code EditMode} Undo transaction.
     *
     * @param jsonBytes UTF-8 {@code .motionsync3.json} bytes
     * @return import result including the applied setting count and resulting settings
     */
    MotionSyncJsonImportResult importMotionSyncJson(byte[] jsonBytes);

    /**
     * Reads a standalone {@code .motionsync3.json} file from {@code inputPath} and replaces the
     * active model's MotionSync settings inside a modeling {@code EditMode} Undo transaction.
     *
     * @param inputPath source {@code .motionsync3.json} file path
     * @return import result including the applied setting count and resulting settings
     */
    MotionSyncJsonImportResult importMotionSyncJson(Path inputPath);

    /**
     * Reads a standalone {@code .motionsync3.json} file through an authorized {@link UserFileHandle}
     * read grant and replaces the active model's MotionSync settings inside a modeling
     * {@code EditMode} Undo transaction.
     *
     * @param inputFile active read grant for the source {@code .motionsync3.json} file
     * @return import result including the applied setting count and resulting settings
     */
    MotionSyncJsonImportResult importMotionSyncJson(UserFileHandle inputFile);

    /**
     * Reads the current event-driven audio preview and playback state from an open
     * {@code OWViewer} session.
     *
     * @return immutable audio preview state snapshot
     */
    OwAudioPreviewState owAudioState();

    /**
     * Loads a local audio file into {@code OWData_MotionSync} on the active {@code OWViewer}
     * session, runs host audio analysis, and returns the updated preview state.
     *
     * @param audioFile path to the local WAV audio file
     * @return updated audio preview state snapshot
     */
    OwAudioPreviewState loadOwAudio(Path audioFile);

    /**
     * Loads an audio file through an authorized {@link UserFileHandle} read grant into
     * {@code OWData_MotionSync} on the active {@code OWViewer} session, runs host audio analysis,
     * and returns the updated preview state.
     *
     * @param audioFile active read grant for the WAV audio file
     * @return updated audio preview state snapshot
     */
    OwAudioPreviewState loadOwAudio(UserFileHandle audioFile);

    /**
     * Applies a playback, repeat, setting-selection, or clear control action to
     * {@code OWData_MotionSync} on the active {@code OWViewer} session.
     *
     * @param request control action request
     * @return updated audio preview state snapshot
     */
    OwAudioPreviewState controlOwAudio(OwAudioControlRequest request);

    /**
     * Reads the structured audio analysis result from {@code OWData_MotionSync#getAnalyzedResult}
     * on Cubism Editor 5.2.00+.
     *
     * <p>On Cubism 5.0.00–5.1.03, where {@code getAnalyzedResult} is not present in the host JAR,
     * callers receive {@link Optional#empty()} rather than a reflective failure; inspect
     * {@link OwAudioPreviewState#analyzedResultSupported()} and
     * {@link OwAudioPreviewState#capabilityNote()} for explicit version-gating details.</p>
     *
     * @return analyzed result summary when supported and populated, otherwise empty
     */
    @CubismEditor(from = "5.2.00")
    Optional<OwAnalyzedResult> owAnalyzedResult();

    /**
     * Queries availability and version metadata for the headless native MotionSync audio analysis
     * engine ({@code Live2DCubismMotionSync.jar} / CRI LipSync).
     *
     * <p>Unlike {@code OWViewer}-coupled preview methods, headless engine inspection does not
     * require an open {@code OWViewer} window and is available across Cubism Editor 5.0.00+.</p>
     *
     * @return immutable headless engine capability snapshot
     */
    @CubismEditor(from = "5.0.00")
    default HeadlessEngineInfo headlessEngineInfo() {
        return HeadlessEngineInfo.unavailable("Headless MotionSync engine is unavailable.");
    }

    /**
     * Performs synchronous headless audio analysis using Cubism's native MotionSync engine
     * ({@code Live2DCubismMotionSync.jar}) without opening {@code OWViewer}.
     *
     * <p>Supports WAV files (via {@link Path} or authorized {@link UserFileHandle}) or raw mono
     * PCM {@link PcmAudioBuffer} input, paired with a model {@code settingId} or standalone
     * {@link MotionSyncSettings.Setting} / {@link MotionSyncSettings.Mapping}.</p>
     *
     * @param request headless audio analysis request
     * @return immutable analyzed frame snapshot including engine version and sampled parameter curves
     */
    @CubismEditor(from = "5.0.00")
    default HeadlessAnalysisResult analyzeAudioHeadless(final HeadlessAnalysisRequest request) {
        throw new UnsupportedOperationException("Headless MotionSync engine is unavailable.");
    }

    /**
     * Performs asynchronous headless audio analysis off the host UI/EDT thread using Cubism's
     * native MotionSync engine ({@code Live2DCubismMotionSync.jar}) without opening
     * {@code OWViewer}.
     *
     * @param request headless audio analysis request
     * @return completion stage yielding the immutable analyzed frame snapshot
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<HeadlessAnalysisResult> analyzeAudioHeadlessAsync(final HeadlessAnalysisRequest request) {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("Headless MotionSync engine is unavailable."));
    }

    /**
     * Returns a fail-closed sentinel when no native MotionSync service provider is installed.
     *
     * @return unavailable sentinel instance
     */
    static MotionSyncService unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Immutable snapshot of one Cubism MotionSync preset ({@code MotionSyncPreset}).
     *
     * @param id stable preset identifier
     * @param name display name
     * @param guid optional host preset GUID string
     * @param builtIn whether this preset belongs to Cubism's built-in defaults
     * @param mapping optional typed mapping projection when available
     */
    @CubismEditor(from = "5.0.00")
    record PresetEntry(
            String id, String name, String guid, boolean builtIn, Optional<MotionSyncSettings.Mapping> mapping) {

        /**
         * Validates required preset fields.
         *
         * @param id stable preset identifier
         * @param name display name
         * @param guid optional host preset GUID string
         * @param builtIn whether this preset belongs to Cubism's built-in defaults
         * @param mapping optional typed mapping projection
         */
        public PresetEntry {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Preset id must be non-blank.");
            }
            Objects.requireNonNull(name, "name");
            guid = guid == null ? "" : guid;
            mapping = mapping == null ? Optional.empty() : mapping;
        }
    }

    /**
     * Snapshot of all MotionSync presets visible to the Cubism host.
     *
     * @param available whether the native preset store is available
     * @param hasCustomizedPresets whether any user-defined or customized presets exist
     * @param presets ordered list of presets
     */
    @CubismEditor(from = "5.0.00")
    record PresetCatalog(boolean available, boolean hasCustomizedPresets, List<PresetEntry> presets) {

        /**
         * Copies preset list defensively.
         *
         * @param available whether the native preset store is available
         * @param hasCustomizedPresets whether any user-defined presets exist
         * @param presets ordered list of presets
         */
        public PresetCatalog {
            presets = presets == null ? List.of() : List.copyOf(presets);
        }
    }

    /**
     * Request to create a user-defined MotionSync preset.
     *
     * @param id unique non-blank preset identifier
     * @param name display name
     * @param mapping optional mapping configuration to attach to the new preset
     */
    @CubismEditor(from = "5.0.00")
    record CreatePresetRequest(String id, String name, Optional<MotionSyncSettings.Mapping> mapping) {

        /**
         * Validates non-blank ID and display name.
         *
         * @param id unique non-blank preset identifier
         * @param name display name
         * @param mapping optional mapping configuration
         */
        public CreatePresetRequest {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Preset id must be non-blank.");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Preset name must be non-blank.");
            }
            mapping = mapping == null ? Optional.empty() : mapping;
        }
    }

    /**
     * Summary of a batch preset deletion request.
     *
     * @param deletedIds preset IDs that were deleted from the user store
     * @param skippedDefaultIds built-in default preset IDs that were preserved
     */
    @CubismEditor(from = "5.0.00")
    record DeletePresetsResult(List<String> deletedIds, List<String> skippedDefaultIds) {

        /**
         * Copies ID lists defensively.
         *
         * @param deletedIds deleted preset IDs
         * @param skippedDefaultIds preserved built-in default preset IDs
         */
        public DeletePresetsResult {
            deletedIds = deletedIds == null ? List.of() : List.copyOf(deletedIds);
            skippedDefaultIds = skippedDefaultIds == null ? List.of() : List.copyOf(skippedDefaultIds);
        }
    }

    /**
     * Outcome of a standalone {@code .motionsync3.json} export.
     *
     * @param available whether the export succeeded
     * @param settingCount number of exported MotionSync settings
     * @param json UTF-8 JSON text payload
     */
    @CubismEditor(from = "5.0.00")
    record MotionSyncJsonExportResult(boolean available, int settingCount, String json) {

        /**
         * Normalizes JSON text and validates non-negative setting count.
         *
         * @param available whether the export succeeded
         * @param settingCount number of exported settings
         * @param json JSON text payload
         */
        public MotionSyncJsonExportResult {
            if (settingCount < 0) {
                throw new IllegalArgumentException("settingCount must be >= 0.");
            }
            json = json == null ? "" : json;
        }

        /**
         * Returns the exported JSON payload encoded as UTF-8 bytes.
         *
         * @return UTF-8 bytes
         */
        public byte[] utf8Bytes() {
            return json.getBytes(StandardCharsets.UTF_8);
        }
    }

    /**
     * Outcome of a standalone {@code .motionsync3.json} import into the active model.
     *
     * @param available whether the import succeeded
     * @param importedSettingCount number of settings parsed and applied
     * @param settings updated active model MotionSync settings
     */
    @CubismEditor(from = "5.0.00")
    record MotionSyncJsonImportResult(boolean available, int importedSettingCount, MotionSyncSettings settings) {

        /**
         * Validates non-negative imported setting count.
         *
         * @param available whether the import succeeded
         * @param importedSettingCount number of imported settings
         * @param settings updated model settings
         */
        public MotionSyncJsonImportResult {
            if (importedSettingCount < 0) {
                throw new IllegalArgumentException("importedSettingCount must be >= 0.");
            }
        }
    }

    /** Playback and session control actions for {@code OWData_MotionSync}. */
    @CubismEditor(from = "5.0.00")
    enum OwAudioControlAction {
        /** Starts or restarts audio playback from the beginning. */
        RESTART,
        /** Resumes audio playback from the current clip position. */
        RESUME,
        /** Stops audio playback while keeping the audio loaded. */
        STOP,
        /** Closes the underlying audio clip. */
        CLOSE_CLIP,
        /** Resets clip playback position to 0 microseconds. */
        RESET_POSITION,
        /** Clears loaded audio and analyzed parameter values. */
        CLEAR,
        /** Synchronizes clip state with the host playing/repeat flags. */
        SYNC_STATE
    }

    /**
     * Request to control {@code OWData_MotionSync} audio playback and active setting selection.
     *
     * @param action optional playback control action
     * @param repeat optional repeat toggle ({@code null} leaves repeat unchanged)
     * @param selectedSettingId optional MotionSync setting ID to select ({@code null} leaves unchanged)
     */
    @CubismEditor(from = "5.0.00")
    record OwAudioControlRequest(OwAudioControlAction action, Boolean repeat, String selectedSettingId) {

        /**
         * Validates that at least one control field is specified.
         *
         * @param action optional playback control action
         * @param repeat optional repeat toggle
         * @param selectedSettingId optional setting ID to select
         */
        public OwAudioControlRequest {
            if (selectedSettingId != null && selectedSettingId.isBlank()) {
                throw new IllegalArgumentException("selectedSettingId must not be blank when provided.");
            }
            if (action == null && repeat == null && selectedSettingId == null) {
                throw new IllegalArgumentException(
                        "At least one of action, repeat, or selectedSettingId must be provided.");
            }
        }
    }

    /**
     * Sampled parameter values at a single analyzed frame index in {@code OWData_MotionSync}.
     *
     * @param frameIndex zero-based frame index
     * @param parameterValues immutable map of parameter ID to evaluated float value
     */
    @CubismEditor(from = "5.2.00")
    record OwAnalyzedFrameSample(int frameIndex, Map<String, Float> parameterValues) {

        /**
         * Validates non-negative frame index and defensively copies parameter values.
         *
         * @param frameIndex zero-based frame index
         * @param parameterValues parameter value map
         */
        public OwAnalyzedFrameSample {
            if (frameIndex < 0) {
                throw new IllegalArgumentException("frameIndex must be >= 0.");
            }
            final Map<String, Float> copy = new LinkedHashMap<>();
            if (parameterValues != null) {
                for (final Map.Entry<String, Float> entry : parameterValues.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null && Float.isFinite(entry.getValue())) {
                        copy.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            parameterValues = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Summary of {@code OWData_MotionSync#getAnalyzedResult} available on Cubism Editor 5.2.00+.
     *
     * @param frameCount total number of analyzed frames
     * @param empty whether the analyzed result contains zero frames
     * @param parameterIds distinct parameter IDs observed in the analyzed frames
     * @param samples bounded representative frame samples (e.g. first, middle, last frames)
     */
    @CubismEditor(from = "5.2.00")
    record OwAnalyzedResult(
            int frameCount, boolean empty, List<String> parameterIds, List<OwAnalyzedFrameSample> samples) {

        /**
         * Validates non-negative frame count and defensively copies lists.
         *
         * @param frameCount total number of analyzed frames
         * @param empty whether the result is empty
         * @param parameterIds distinct parameter IDs
         * @param samples representative frame samples
         */
        public OwAnalyzedResult {
            if (frameCount < 0) {
                throw new IllegalArgumentException("frameCount must be >= 0.");
            }
            parameterIds = parameterIds == null ? List.of() : List.copyOf(parameterIds);
            samples = samples == null ? List.of() : List.copyOf(samples);
        }
    }

    /**
     * Snapshot of the {@code OWViewer} {@code OWData_MotionSync} audio preview state.
     *
     * @param available whether the host bridge is available
     * @param viewerOpen whether an {@code OWViewer} window with a loaded project is open
     * @param audioLoaded whether an audio file is loaded in {@code OWData_MotionSync}
     * @param audioFileName display name of the loaded audio file (empty when none)
     * @param playing whether audio playback is currently active
     * @param repeat whether repeat playback is enabled
     * @param positionMicroSec current clip playback position in microseconds
     * @param selectedSettingId currently selected MotionSync setting ID (empty when none)
     * @param analyzedResultSupported whether {@code getAnalyzedResult} is supported on this Cubism version ({@code 5.2.00+})
     * @param capabilityNote human-readable capability or version-gating note
     * @param analyzedResult analyzed result summary when supported and available
     */
    @CubismEditor(from = "5.0.00")
    record OwAudioPreviewState(
            boolean available,
            boolean viewerOpen,
            boolean audioLoaded,
            String audioFileName,
            boolean playing,
            boolean repeat,
            long positionMicroSec,
            String selectedSettingId,
            boolean analyzedResultSupported,
            String capabilityNote,
            Optional<OwAnalyzedResult> analyzedResult) {

        /**
         * Normalizes optional strings and defensive fields.
         *
         * @param available whether the host bridge is available
         * @param viewerOpen whether an {@code OWViewer} session is open
         * @param audioLoaded whether an audio file is loaded
         * @param audioFileName display name of the loaded audio file
         * @param playing whether playback is active
         * @param repeat whether repeat is enabled
         * @param positionMicroSec playback position in microseconds
         * @param selectedSettingId selected setting ID
         * @param analyzedResultSupported whether {@code getAnalyzedResult} is supported
         * @param capabilityNote version-gating or status note
         * @param analyzedResult optional analyzed result summary
         */
        public OwAudioPreviewState {
            audioFileName = audioFileName == null ? "" : audioFileName;
            selectedSettingId = selectedSettingId == null ? "" : selectedSettingId;
            capabilityNote = capabilityNote == null ? "" : capabilityNote;
            analyzedResult = analyzedResult == null ? Optional.empty() : analyzedResult;
            if (positionMicroSec < 0L) {
                positionMicroSec = 0L;
            }
        }

        /**
         * Returns a closed/no-viewer snapshot with explicit availability and version-gating metadata.
         *
         * @param available whether the native bridge is available
         * @param analyzedResultSupported whether {@code getAnalyzedResult} is supported on the current Cubism version
         * @param capabilityNote explanatory note
         * @return closed preview state snapshot
         */
        public static OwAudioPreviewState closed(
                final boolean available, final boolean analyzedResultSupported, final String capabilityNote) {
            return new OwAudioPreviewState(
                    available,
                    false,
                    false,
                    "",
                    false,
                    false,
                    0L,
                    "",
                    analyzedResultSupported,
                    capabilityNote,
                    Optional.empty());
        }
    }

    /**
     * Version metadata reported by Cubism's native MotionSync engine
     * ({@code CubismMotionSyncEngineVersion}).
     *
     * @param major major version component
     * @param minor minor version component
     * @param patch patch version component
     * @param versionNumber packed numeric engine version
     * @param displayString human-readable version string
     */
    @CubismEditor(from = "5.0.00")
    record EngineVersion(int major, int minor, int patch, int versionNumber, String displayString) {

        /**
         * Validates non-negative version components and normalizes display text.
         *
         * @param major major version component
         * @param minor minor version component
         * @param patch patch version component
         * @param versionNumber packed numeric engine version
         * @param displayString human-readable version string
         */
        public EngineVersion {
            if (major < 0 || minor < 0 || patch < 0 || versionNumber < 0) {
                throw new IllegalArgumentException("EngineVersion components must be >= 0.");
            }
            if (displayString == null || displayString.isBlank()) {
                displayString = major + "." + minor + "." + patch;
            }
        }
    }

    /**
     * Capability and availability snapshot for the headless native MotionSync audio analysis
     * engine.
     *
     * @param available whether headless native audio analysis can execute in the current host
     * @param engineName host engine display name (empty when unavailable)
     * @param engineType host engine type identifier such as {@code "CRI"} (empty when unavailable)
     * @param engineVersion reported native engine version when available
     * @param engineLoaded whether the native engine instance is currently loaded and open
     * @param capabilityNote human-readable availability or diagnostic note
     */
    @CubismEditor(from = "5.0.00")
    record HeadlessEngineInfo(
            boolean available,
            String engineName,
            String engineType,
            Optional<EngineVersion> engineVersion,
            boolean engineLoaded,
            String capabilityNote) {

        /**
         * Normalizes optional strings and version metadata.
         *
         * @param available whether headless native audio analysis is available
         * @param engineName host engine display name
         * @param engineType host engine type identifier
         * @param engineVersion optional native engine version
         * @param engineLoaded whether the engine is loaded and open
         * @param capabilityNote human-readable diagnostic note
         */
        public HeadlessEngineInfo {
            engineName = engineName == null ? "" : engineName;
            engineType = engineType == null ? "" : engineType;
            engineVersion = engineVersion == null ? Optional.empty() : engineVersion;
            capabilityNote = capabilityNote == null ? "" : capabilityNote;
        }

        /**
         * Returns a fail-closed unavailable engine capability snapshot.
         *
         * @param capabilityNote explanatory diagnostic note
         * @return unavailable engine info snapshot
         */
        public static HeadlessEngineInfo unavailable(final String capabilityNote) {
            return new HeadlessEngineInfo(false, "", "", Optional.empty(), false, capabilityNote);
        }
    }

    /**
     * Immutable mono 32-bit floating-point PCM audio buffer for headless MotionSync analysis.
     *
     * @param samples mono PCM samples normalized to {@code [-1.0, 1.0]}
     * @param sampleRate sample rate in Hz (CRI supports {@code 16000..128000})
     */
    @CubismEditor(from = "5.0.00")
    record PcmAudioBuffer(float[] samples, int sampleRate) {

        /** Minimum sample rate in Hz supported by Cubism's CRI LipSync processor. */
        public static final int MIN_SAMPLE_RATE = 16000;

        /** Maximum sample rate in Hz supported by Cubism's CRI LipSync processor. */
        public static final int MAX_SAMPLE_RATE = 128000;

        /**
         * Validates sample array and sample rate bounds and defensively copies the sample array.
         *
         * @param samples mono PCM sample array
         * @param sampleRate sample rate in Hz
         */
        public PcmAudioBuffer {
            if (samples == null || samples.length == 0) {
                throw new IllegalArgumentException("PCM samples must be non-empty.");
            }
            if (sampleRate < MIN_SAMPLE_RATE || sampleRate > MAX_SAMPLE_RATE) {
                throw new IllegalArgumentException(
                        "sampleRate must be within [" + MIN_SAMPLE_RATE + ", " + MAX_SAMPLE_RATE + "].");
            }
            samples = samples.clone();
        }

        /**
         * Returns a defensive copy of the mono PCM sample array.
         *
         * @return defensive copy of PCM samples
         */
        @Override
        public float[] samples() {
            return samples.clone();
        }

        /**
         * Returns the number of PCM samples in this buffer.
         *
         * @return sample count
         */
        public int sampleCount() {
            return samples.length;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof PcmAudioBuffer other)) {
                return false;
            }
            return sampleRate == other.sampleRate && Arrays.equals(samples, other.samples);
        }

        @Override
        public int hashCode() {
            return 31 * Integer.hashCode(sampleRate) + Arrays.hashCode(samples);
        }

        @Override
        public String toString() {
            return "PcmAudioBuffer[sampleCount=" + samples.length + ", sampleRate=" + sampleRate + "]";
        }
    }

    /**
     * Request for headless native MotionSync audio analysis.
     *
     * <p>Exactly one audio source ({@code audioFile}, {@code audioHandle}, or {@code pcmAudio})
     * must be supplied. At most one mapping source ({@code settingId}, {@code setting}, or
     * {@code mapping}) may be supplied; when all three are empty, the active model's first
     * MotionSync setting is used.</p>
     *
     * @param audioFile optional local WAV file path
     * @param audioHandle optional authorized {@link UserFileHandle} read grant for a WAV file
     * @param pcmAudio optional in-memory mono PCM audio buffer
     * @param settingId optional MotionSync setting ID to resolve from the active model
     * @param setting optional standalone {@link MotionSyncSettings.Setting} override
     * @param mapping optional standalone {@link MotionSyncSettings.Mapping} override
     * @param framesPerSecond target output frame rate in frames per second ({@code (0, 1000]})
     * @param startFrame zero-based first output frame index to return ({@code >= 0})
     * @param endFrame optional inclusive last output frame index to return ({@code >= startFrame})
     * @param frameStep output frame sampling stride ({@code >= 1}; {@code 1} returns every frame)
     * @param audioLevelEffectRatio CRI audio-level effect ratio in {@code [0.0, 1.0]}
     */
    @CubismEditor(from = "5.0.00")
    record HeadlessAnalysisRequest(
            Optional<Path> audioFile,
            Optional<UserFileHandle> audioHandle,
            Optional<PcmAudioBuffer> pcmAudio,
            Optional<String> settingId,
            Optional<MotionSyncSettings.Setting> setting,
            Optional<MotionSyncSettings.Mapping> mapping,
            double framesPerSecond,
            int startFrame,
            Optional<Integer> endFrame,
            int frameStep,
            float audioLevelEffectRatio) {

        /** Default output frame rate in frames per second. */
        public static final double DEFAULT_FRAMES_PER_SECOND = 30.0;

        /** Default CRI audio-level effect ratio. */
        public static final float DEFAULT_AUDIO_LEVEL_EFFECT_RATIO = 0.0f;

        /**
         * Validates audio source exclusivity, setting override exclusivity, and numeric bounds.
         *
         * @param audioFile optional local WAV file path
         * @param audioHandle optional authorized WAV read handle
         * @param pcmAudio optional mono PCM buffer
         * @param settingId optional model setting ID
         * @param setting optional standalone setting
         * @param mapping optional standalone mapping
         * @param framesPerSecond target output FPS
         * @param startFrame zero-based start frame index
         * @param endFrame optional inclusive end frame index
         * @param frameStep output frame stride
         * @param audioLevelEffectRatio CRI audio-level effect ratio
         */
        public HeadlessAnalysisRequest {
            audioFile = audioFile == null ? Optional.empty() : audioFile;
            audioHandle = audioHandle == null ? Optional.empty() : audioHandle;
            pcmAudio = pcmAudio == null ? Optional.empty() : pcmAudio;
            settingId = settingId == null ? Optional.empty() : settingId;
            setting = setting == null ? Optional.empty() : setting;
            mapping = mapping == null ? Optional.empty() : mapping;
            endFrame = endFrame == null ? Optional.empty() : endFrame;

            final int audioSources = (audioFile.isPresent() ? 1 : 0)
                    + (audioHandle.isPresent() ? 1 : 0)
                    + (pcmAudio.isPresent() ? 1 : 0);
            if (audioSources != 1) {
                throw new IllegalArgumentException(
                        "Exactly one of audioFile, audioHandle, or pcmAudio must be provided.");
            }
            final int settingSources =
                    (settingId.isPresent() ? 1 : 0) + (setting.isPresent() ? 1 : 0) + (mapping.isPresent() ? 1 : 0);
            if (settingSources > 1) {
                throw new IllegalArgumentException("At most one of settingId, setting, or mapping may be provided.");
            }
            if (settingId.isPresent() && settingId.get().isBlank()) {
                throw new IllegalArgumentException("settingId must not be blank when provided.");
            }
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0 || framesPerSecond > 1000.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and within (0, 1000].");
            }
            if (startFrame < 0) {
                throw new IllegalArgumentException("startFrame must be >= 0.");
            }
            if (endFrame.isPresent() && endFrame.get() < startFrame) {
                throw new IllegalArgumentException("endFrame must be >= startFrame.");
            }
            if (frameStep < 1) {
                throw new IllegalArgumentException("frameStep must be >= 1.");
            }
            if (!Float.isFinite(audioLevelEffectRatio)
                    || audioLevelEffectRatio < 0.0f
                    || audioLevelEffectRatio > 1.0f) {
                throw new IllegalArgumentException("audioLevelEffectRatio must be finite and within [0.0, 1.0].");
            }
        }

        /**
         * Creates a request to analyze a local WAV file using an optional active-model setting ID.
         *
         * @param audioFile local WAV file path
         * @param settingId optional MotionSync setting ID ({@code null} selects the model's default setting)
         * @param framesPerSecond target output frame rate in FPS
         * @return validated headless analysis request
         */
        public static HeadlessAnalysisRequest forWavPath(
                final Path audioFile, final String settingId, final double framesPerSecond) {
            Objects.requireNonNull(audioFile, "audioFile");
            return new HeadlessAnalysisRequest(
                    Optional.of(audioFile),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.ofNullable(settingId),
                    Optional.empty(),
                    Optional.empty(),
                    framesPerSecond,
                    0,
                    Optional.empty(),
                    1,
                    DEFAULT_AUDIO_LEVEL_EFFECT_RATIO);
        }

        /**
         * Creates a request to analyze an authorized WAV {@link UserFileHandle} using an optional
         * active-model setting ID.
         *
         * @param audioHandle active read grant for a WAV file
         * @param settingId optional MotionSync setting ID ({@code null} selects the model's default setting)
         * @param framesPerSecond target output frame rate in FPS
         * @return validated headless analysis request
         */
        public static HeadlessAnalysisRequest forUserFile(
                final UserFileHandle audioHandle, final String settingId, final double framesPerSecond) {
            Objects.requireNonNull(audioHandle, "audioHandle");
            return new HeadlessAnalysisRequest(
                    Optional.empty(),
                    Optional.of(audioHandle),
                    Optional.empty(),
                    Optional.ofNullable(settingId),
                    Optional.empty(),
                    Optional.empty(),
                    framesPerSecond,
                    0,
                    Optional.empty(),
                    1,
                    DEFAULT_AUDIO_LEVEL_EFFECT_RATIO);
        }

        /**
         * Creates a request to analyze an in-memory mono PCM buffer using a standalone mapping.
         *
         * @param pcmAudio mono PCM audio buffer
         * @param mapping standalone MotionSync mapping
         * @param framesPerSecond target output frame rate in FPS
         * @return validated headless analysis request
         */
        public static HeadlessAnalysisRequest forPcmAudio(
                final PcmAudioBuffer pcmAudio, final MotionSyncSettings.Mapping mapping, final double framesPerSecond) {
            Objects.requireNonNull(pcmAudio, "pcmAudio");
            Objects.requireNonNull(mapping, "mapping");
            return new HeadlessAnalysisRequest(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(pcmAudio),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(mapping),
                    framesPerSecond,
                    0,
                    Optional.empty(),
                    1,
                    DEFAULT_AUDIO_LEVEL_EFFECT_RATIO);
        }
    }

    /**
     * Evaluated parameter values at a single frame index produced by headless MotionSync analysis.
     *
     * @param frameIndex zero-based frame index at the requested {@code framesPerSecond}
     * @param parameterValues immutable map of Cubism parameter ID to evaluated float value
     */
    @CubismEditor(from = "5.0.00")
    record AnalyzedFrame(int frameIndex, Map<String, Float> parameterValues) {

        /**
         * Validates non-negative frame index and defensively copies finite parameter values.
         *
         * @param frameIndex zero-based frame index
         * @param parameterValues parameter value map
         */
        public AnalyzedFrame {
            if (frameIndex < 0) {
                throw new IllegalArgumentException("frameIndex must be >= 0.");
            }
            final Map<String, Float> copy = new LinkedHashMap<>();
            if (parameterValues != null) {
                for (final Map.Entry<String, Float> entry : parameterValues.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null && Float.isFinite(entry.getValue())) {
                        copy.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            parameterValues = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Immutable result of a headless native MotionSync audio analysis run.
     *
     * @param available whether native audio analysis succeeded
     * @param engineVersion reported native engine version when available
     * @param sampleRate audio sample rate in Hz analyzed by the processor
     * @param bitDepth audio bit depth reported by the processor (typically {@code 32})
     * @param framesPerSecond target output frame rate in FPS
     * @param totalFrameCount total number of frames produced at {@code framesPerSecond} before slicing
     * @param startFrame zero-based start frame index applied when slicing
     * @param frameStep frame stride applied when slicing ({@code >= 1})
     * @param parameterIds ordered Cubism parameter IDs mapped in the analysis
     * @param frames immutable list of sampled analyzed frames in ascending frame order
     * @param capabilityNote human-readable status or diagnostic note
     */
    @CubismEditor(from = "5.0.00")
    record HeadlessAnalysisResult(
            boolean available,
            Optional<EngineVersion> engineVersion,
            int sampleRate,
            int bitDepth,
            double framesPerSecond,
            int totalFrameCount,
            int startFrame,
            int frameStep,
            List<String> parameterIds,
            List<AnalyzedFrame> frames,
            String capabilityNote) {

        /**
         * Validates numeric bounds and defensively copies collections.
         *
         * @param available whether analysis succeeded
         * @param engineVersion optional native engine version
         * @param sampleRate analyzed sample rate in Hz
         * @param bitDepth processor bit depth
         * @param framesPerSecond output frame rate in FPS
         * @param totalFrameCount total resampled frame count
         * @param startFrame slicing start frame index
         * @param frameStep slicing frame step
         * @param parameterIds ordered Cubism parameter IDs
         * @param frames sliced analyzed frames
         * @param capabilityNote status or diagnostic note
         */
        public HeadlessAnalysisResult {
            if (sampleRate < 0) {
                throw new IllegalArgumentException("sampleRate must be >= 0.");
            }
            if (bitDepth < 0) {
                throw new IllegalArgumentException("bitDepth must be >= 0.");
            }
            if (!Double.isFinite(framesPerSecond) || framesPerSecond < 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and >= 0.");
            }
            if (totalFrameCount < 0) {
                throw new IllegalArgumentException("totalFrameCount must be >= 0.");
            }
            if (startFrame < 0) {
                throw new IllegalArgumentException("startFrame must be >= 0.");
            }
            if (frameStep < 1) {
                throw new IllegalArgumentException("frameStep must be >= 1.");
            }
            engineVersion = engineVersion == null ? Optional.empty() : engineVersion;
            parameterIds = parameterIds == null ? List.of() : List.copyOf(parameterIds);
            frames = frames == null ? List.of() : List.copyOf(frames);
            capabilityNote = capabilityNote == null ? "" : capabilityNote;
        }

        /**
         * Returns a fail-closed unavailable analysis result.
         *
         * @param capabilityNote explanatory diagnostic note
         * @return unavailable headless analysis result
         */
        public static HeadlessAnalysisResult unavailable(final String capabilityNote) {
            return new HeadlessAnalysisResult(
                    false, Optional.empty(), 0, 0, 0.0, 0, 0, 1, List.of(), List.of(), capabilityNote);
        }
    }

    /** Fail-closed sentinel when no native MotionSync service provider is installed. */
    enum Unavailable implements MotionSyncService {
        /** Singleton unavailable instance. */
        INSTANCE;

        @Override
        public PresetCatalog listPresets() {
            return new PresetCatalog(false, false, List.of());
        }

        @Override
        public Optional<PresetEntry> preset(final String idOrName) {
            return Optional.empty();
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public PresetEntry renamePreset(final String presetId, final String newName) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public DeletePresetsResult deletePresets(final List<String> presetIds) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public byte[] exportPresetsXml() {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
            return new MotionSyncJsonExportResult(false, 0, "");
        }

        @Override
        public void savePresets() {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public PresetCatalog resetPresets() {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson() {
            return new MotionSyncJsonExportResult(false, 0, "");
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final Path outputPath) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final UserFileHandle outputFile) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final UserFileHandle inputFile) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public OwAudioPreviewState owAudioState() {
            return OwAudioPreviewState.closed(false, false, "MotionSyncService is unavailable.");
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final Path audioFile) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final UserFileHandle audioFile) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public Optional<OwAnalyzedResult> owAnalyzedResult() {
            return Optional.empty();
        }

        @Override
        public HeadlessEngineInfo headlessEngineInfo() {
            return HeadlessEngineInfo.unavailable("MotionSyncService is unavailable.");
        }

        @Override
        public HeadlessAnalysisResult analyzeAudioHeadless(final HeadlessAnalysisRequest request) {
            throw new UnsupportedOperationException("MotionSyncService is unavailable.");
        }

        @Override
        public CompletionStage<HeadlessAnalysisResult> analyzeAudioHeadlessAsync(
                final HeadlessAnalysisRequest request) {
            return CompletableFuture.failedFuture(
                    new UnsupportedOperationException("MotionSyncService is unavailable."));
        }
    }
}
