package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.io.TempFiles;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runtime bridge for {@link MotionSyncService} backed by externalized host tables
 * ({@link MotionSyncPresetsOwHostProfile}), {@link NativeMotionSyncJsonAccess}, and event-driven
 * {@link NativeOwWindowController} synchronization.
 *
 * <p>All live host mutations and reads execute on {@link EditorHostThread} with zero timers, zero
 * sleep/polling loops, and zero modal UI dialogs.</p>
 */
public final class NativeMotionSyncServiceBridge {

    private static final String OP_LIST_PRESETS = "List MotionSync presets";
    private static final String OP_READ_PRESET = "Read MotionSync preset";
    private static final String OP_CREATE_PRESET = "Create MotionSync preset";
    private static final String OP_RENAME_PRESET = "Rename MotionSync preset";
    private static final String OP_DELETE_PRESETS = "Delete MotionSync presets";
    private static final String OP_EXPORT_PRESETS_XML = "Export MotionSync presets XML";
    private static final String OP_EXPORT_PRESETS_JSON = "Export MotionSync presets JSON";
    private static final String OP_SAVE_PRESETS = "Save MotionSync presets";
    private static final String OP_RESET_PRESETS = "Reset MotionSync presets";
    private static final String OP_EXPORT_JSON = "Export standalone .motionsync3.json";
    private static final String OP_IMPORT_JSON = "Import standalone .motionsync3.json";
    private static final String OP_OW_STATE = "Read OWViewer MotionSync audio state";
    private static final String OP_OW_LOAD_AUDIO = "Load OWViewer MotionSync audio";
    private static final String OP_OW_CONTROL = "Control OWViewer MotionSync audio";
    private static final String OP_OW_ANALYZED_RESULT = "Read OWViewer MotionSync analyzed result";

    private static final String ERR_VIEWER_CLOSED =
            "Cubism Original Workflow Viewer (OWViewer) is not open. Open OWViewer with a loaded project first.";
    private static final String ERR_NO_PROJECT =
            "No Original Workflow project (OWData_Project) is currently loaded in OWViewer.";
    private static final String ERR_NO_OW_MOTIONSYNC =
            "OWData_MotionSync is not available on the currently loaded OWViewer project.";
    private static final String ERR_NO_ACTIVE_MODEL =
            "No active Cubism model is currently open for standalone MotionSync JSON operations.";
    private static final String ERR_PRESET_NOT_FOUND = "MotionSync preset not found: ";

    private static final int MAX_ANALYZED_FRAME_SAMPLES = 5;

    private static final AtomicReference<String> ACTIVE_HOST_VERSION = new AtomicReference<>();
    private static final AtomicReference<ClassLoader> HOST_CLASS_LOADER = new AtomicReference<>();
    private static final AtomicReference<VerifiedMemberResolver> EDITOR_MODEL_RESOLVER = new AtomicReference<>();
    private static final AtomicReference<CachedPresetManager> CACHED_PRESET_MANAGER = new AtomicReference<>();

    private final MotionSyncPresetsOwHostProfile profile;
    private final Supplier<ClassLoader> hostLoaderSupplier;
    private final Supplier<Object> presetManagerSupplier;
    private final Supplier<NativeOwWindowController.LiveOwSession> owSessionSupplier;
    private final Supplier<CubismModel> activeModelSupplier;
    private final Function<List<MotionSyncSettings.Setting>, List<?>> toNativeSources;
    private final Function<List<?>, List<MotionSyncSettings.Setting>> fromNativeSources;
    private final Function<Object, Optional<MotionSyncSettings.Mapping>> readNativeMapping;
    private final Function<MotionSyncSettings.Mapping, Object> toNativeMapping;
    private final NativeMotionSyncEngineBridge headlessEngineBridge;

    NativeMotionSyncServiceBridge(
            final MotionSyncPresetsOwHostProfile profile,
            final Supplier<ClassLoader> hostLoaderSupplier,
            final Supplier<Object> presetManagerSupplier,
            final Supplier<NativeOwWindowController.LiveOwSession> owSessionSupplier,
            final Supplier<CubismModel> activeModelSupplier,
            final Function<List<MotionSyncSettings.Setting>, List<?>> toNativeSources,
            final Function<List<?>, List<MotionSyncSettings.Setting>> fromNativeSources,
            final Function<Object, Optional<MotionSyncSettings.Mapping>> readNativeMapping,
            final Function<MotionSyncSettings.Mapping, Object> toNativeMapping) {
        this(
                profile,
                hostLoaderSupplier,
                presetManagerSupplier,
                owSessionSupplier,
                activeModelSupplier,
                toNativeSources,
                fromNativeSources,
                readNativeMapping,
                toNativeMapping,
                NativeMotionSyncEngineBridge.forHost(
                        ACTIVE_HOST_VERSION.get(), hostLoaderSupplier, activeModelSupplier));
    }

    NativeMotionSyncServiceBridge(
            final MotionSyncPresetsOwHostProfile profile,
            final Supplier<ClassLoader> hostLoaderSupplier,
            final Supplier<Object> presetManagerSupplier,
            final Supplier<NativeOwWindowController.LiveOwSession> owSessionSupplier,
            final Supplier<CubismModel> activeModelSupplier,
            final Function<List<MotionSyncSettings.Setting>, List<?>> toNativeSources,
            final Function<List<?>, List<MotionSyncSettings.Setting>> fromNativeSources,
            final Function<Object, Optional<MotionSyncSettings.Mapping>> readNativeMapping,
            final Function<MotionSyncSettings.Mapping, Object> toNativeMapping,
            final NativeMotionSyncEngineBridge headlessEngineBridge) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.hostLoaderSupplier = Objects.requireNonNull(hostLoaderSupplier, "hostLoaderSupplier");
        this.presetManagerSupplier = Objects.requireNonNull(presetManagerSupplier, "presetManagerSupplier");
        this.owSessionSupplier = Objects.requireNonNull(owSessionSupplier, "owSessionSupplier");
        this.activeModelSupplier = Objects.requireNonNull(activeModelSupplier, "activeModelSupplier");
        this.toNativeSources = Objects.requireNonNull(toNativeSources, "toNativeSources");
        this.fromNativeSources = Objects.requireNonNull(fromNativeSources, "fromNativeSources");
        this.readNativeMapping = Objects.requireNonNull(readNativeMapping, "readNativeMapping");
        this.toNativeMapping = Objects.requireNonNull(toNativeMapping, "toNativeMapping");
        this.headlessEngineBridge = Objects.requireNonNull(headlessEngineBridge, "headlessEngineBridge");
    }

    /**
     * Registers the admitted host version and class loader for live runtime resolution.
     *
     * @param cubismVersion admitted reviewed Cubism Editor version string, or {@code null} to leave unchanged
     * @param hostClassLoader host Cubism class loader, or {@code null} to leave unchanged
     */
    public static void configureHost(final String cubismVersion, final ClassLoader hostClassLoader) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            ACTIVE_HOST_VERSION.set(cubismVersion);
        }
        if (hostClassLoader != null) {
            final ClassLoader previous = HOST_CLASS_LOADER.getAndSet(hostClassLoader);
            if (previous != hostClassLoader) {
                CACHED_PRESET_MANAGER.set(null);
            }
        }
    }

    /**
     * Registers the verified editor-model member resolver used to convert between SDK
     * {@link MotionSyncSettings} and host {@code CMotionSyncSettingSource} instances.
     *
     * @param resolver verified editor-model member resolver, or {@code null} to clear
     */
    public static void configureResolver(final VerifiedMemberResolver resolver) {
        EDITOR_MODEL_RESOLVER.set(resolver);
    }

    /**
     * Creates a live delegating {@link MotionSyncService} bound to the configured host runtime and
     * active model supplier.
     *
     * @param activeModelSupplier supplier returning the currently active {@link CubismModel}, or {@code null}
     * @return live delegating {@link MotionSyncService}
     */
    public static MotionSyncService createLiveService(final Supplier<CubismModel> activeModelSupplier) {
        Objects.requireNonNull(activeModelSupplier, "activeModelSupplier");
        return new LiveDelegatingService(activeModelSupplier);
    }

    static NativeMotionSyncServiceBridge forTesting(
            final MotionSyncPresetsOwHostProfile profile,
            final Supplier<ClassLoader> hostLoaderSupplier,
            final Supplier<Object> presetManagerSupplier,
            final Supplier<NativeOwWindowController.LiveOwSession> owSessionSupplier,
            final Supplier<CubismModel> activeModelSupplier,
            final Function<List<MotionSyncSettings.Setting>, List<?>> toNativeSources,
            final Function<List<?>, List<MotionSyncSettings.Setting>> fromNativeSources,
            final Function<Object, Optional<MotionSyncSettings.Mapping>> readNativeMapping,
            final Function<MotionSyncSettings.Mapping, Object> toNativeMapping) {
        return new NativeMotionSyncServiceBridge(
                profile,
                hostLoaderSupplier,
                presetManagerSupplier,
                owSessionSupplier,
                activeModelSupplier,
                toNativeSources,
                fromNativeSources,
                readNativeMapping,
                toNativeMapping);
    }

    MotionSyncService asService() {
        return new BoundService(this);
    }

    MotionSyncService.HeadlessEngineInfo headlessEngineInfo() {
        return headlessEngineBridge.engineInfo();
    }

    MotionSyncService.HeadlessAnalysisResult analyzeAudioHeadless(
            final MotionSyncService.HeadlessAnalysisRequest request) {
        return headlessEngineBridge.analyze(request);
    }

    CompletionStage<MotionSyncService.HeadlessAnalysisResult> analyzeAudioHeadlessAsync(
            final MotionSyncService.HeadlessAnalysisRequest request) {
        return headlessEngineBridge.analyzeAsync(request);
    }

    // -------------------------------------------------------------------------
    // Presets
    // -------------------------------------------------------------------------

    MotionSyncService.PresetCatalog listPresets() {
        return EditorHostThread.dispatch(OP_LIST_PRESETS, () -> {
            final Object manager = requirePresetManager();
            return readCatalogOnHostThread(manager);
        });
    }

    Optional<MotionSyncService.PresetEntry> preset(final String idOrName) {
        requireNonBlank(idOrName, "idOrName");
        return EditorHostThread.dispatch(OP_READ_PRESET, () -> {
            final Object manager = requirePresetManager();
            final Object byId = invoke(manager, profile.presetManagerGetByIdMethod(), idOrName);
            final Object found =
                    byId != null ? byId : invoke(manager, profile.presetManagerGetByNameMethod(), idOrName);
            if (found == null) {
                return Optional.empty();
            }
            final String id = readPresetId(found);
            final Set<String> defaultIds = filterDefaultIds(manager, List.of(id));
            return Optional.of(snapshotPreset(found, defaultIds.contains(id)));
        });
    }

    MotionSyncService.PresetEntry createPreset(final MotionSyncService.CreatePresetRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch(OP_CREATE_PRESET, () -> {
            final Object manager = requirePresetManager();
            if (invoke(manager, profile.presetManagerGetByIdMethod(), request.id()) != null) {
                throw new IllegalArgumentException("MotionSync preset ID already exists: " + request.id());
            }
            final ClassLoader loader = requireHostLoader();
            final Object nativePreset = instantiatePreset(loader, request);
            invoke(manager, profile.presetManagerAddPresetMethod(), nativePreset);
            invoke(manager, profile.presetManagerSaveToFileMethod());
            final Object stored = invoke(manager, profile.presetManagerGetByIdMethod(), request.id());
            final Object snapshotSource = stored != null ? stored : nativePreset;
            return snapshotPreset(snapshotSource, false);
        });
    }

    MotionSyncService.PresetEntry renamePreset(final String presetId, final String newName) {
        requireNonBlank(presetId, "presetId");
        requireNonBlank(newName, "newName");
        return EditorHostThread.dispatch(OP_RENAME_PRESET, () -> {
            final Object manager = requirePresetManager();
            final Object existing = invoke(manager, profile.presetManagerGetByIdMethod(), presetId);
            if (existing == null) {
                throw new IllegalArgumentException(ERR_PRESET_NOT_FOUND + presetId);
            }
            invoke(manager, profile.presetManagerRenamePresetMethod(), presetId, newName);
            invoke(manager, profile.presetManagerSaveToFileMethod());
            final Object updated = invoke(manager, profile.presetManagerGetByIdMethod(), presetId);
            final Set<String> defaultIds = filterDefaultIds(manager, List.of(presetId));
            return snapshotPreset(updated != null ? updated : existing, defaultIds.contains(presetId));
        });
    }

    MotionSyncService.DeletePresetsResult deletePresets(final List<String> presetIds) {
        Objects.requireNonNull(presetIds, "presetIds");
        final List<String> normalized = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (final String id : presetIds) {
            if (id != null && !id.isBlank() && seen.add(id)) {
                normalized.add(id);
            }
        }
        if (normalized.isEmpty()) {
            return new MotionSyncService.DeletePresetsResult(List.of(), List.of());
        }
        return EditorHostThread.dispatch(OP_DELETE_PRESETS, () -> {
            final Object manager = requirePresetManager();
            final Set<String> defaultIds = filterDefaultIds(manager, normalized);
            final List<String> skippedDefaults = new ArrayList<>();
            final List<String> toDelete = new ArrayList<>();
            for (final String id : normalized) {
                if (defaultIds.contains(id)) {
                    skippedDefaults.add(id);
                } else if (invoke(manager, profile.presetManagerGetByIdMethod(), id) != null) {
                    toDelete.add(id);
                }
            }
            if (!toDelete.isEmpty()) {
                // Pass true for skipConfirm to avoid modal confirmation dialogs on the host thread.
                invokeWithSignature(
                        manager,
                        profile.presetManagerDeletePresetsMethod(),
                        new Class<?>[] {List.class, boolean.class},
                        new Object[] {toDelete, Boolean.TRUE});
                invoke(manager, profile.presetManagerSaveToFileMethod());
            }
            return new MotionSyncService.DeletePresetsResult(toDelete, skippedDefaults);
        });
    }

    byte[] exportPresetsXml() {
        Path tempFile = null;
        try {
            tempFile = TempFiles.createPath("turboism-motionsync-presets-", ".xml");
            final File targetFile = tempFile.toFile();
            EditorHostThread.dispatch(OP_EXPORT_PRESETS_XML, () -> {
                final Object manager = requirePresetManager();
                invoke(manager, profile.presetManagerExportToXmlMethod(), targetFile);
                return null;
            });
            return Files.readAllBytes(tempFile);
        } catch (IOException io) {
            throw new IllegalStateException("Failed to export MotionSync presets XML.", io);
        } finally {
            deleteQuietly(tempFile);
        }
    }

    MotionSyncService.MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
        Objects.requireNonNull(settings, "settings");
        if (settings.isEmpty()) {
            return new MotionSyncService.MotionSyncJsonExportResult(true, 0, "");
        }
        Path tempFile = null;
        try {
            tempFile = TempFiles.createPath("turboism-motionsync-presets-", ".motionsync3.json");
            final File targetFile = tempFile.toFile();
            EditorHostThread.dispatch(OP_EXPORT_PRESETS_JSON, () -> {
                final Object manager = requirePresetManager();
                final List<?> nativeSources = toNativeSources.apply(settings);
                invokeWithSignature(
                        manager,
                        profile.presetManagerExportToJsonMethod(),
                        new Class<?>[] {File.class, List.class},
                        new Object[] {targetFile, nativeSources});
                return null;
            });
            final String json = Files.readString(tempFile, StandardCharsets.UTF_8);
            final Optional<String> validated = NativeMotionSyncJsonAccess.validateFormattedMotionSyncJson(json);
            return new MotionSyncService.MotionSyncJsonExportResult(
                    validated.isPresent(), settings.size(), validated.orElse(""));
        } catch (IOException io) {
            throw new IllegalStateException("Failed to export MotionSync presets JSON.", io);
        } finally {
            deleteQuietly(tempFile);
        }
    }

    void savePresets() {
        EditorHostThread.dispatch(OP_SAVE_PRESETS, () -> {
            final Object manager = requirePresetManager();
            invoke(manager, profile.presetManagerSaveToFileMethod());
            return null;
        });
    }

    MotionSyncService.PresetCatalog resetPresets() {
        return EditorHostThread.dispatch(OP_RESET_PRESETS, () -> {
            final Object manager = requirePresetManager();
            invoke(manager, profile.presetManagerInitializePresetsMethod());
            invoke(manager, profile.presetManagerSaveToFileMethod());
            return readCatalogOnHostThread(manager);
        });
    }

    // -------------------------------------------------------------------------
    // Standalone .motionsync3.json I/O
    // -------------------------------------------------------------------------

    MotionSyncService.MotionSyncJsonExportResult exportMotionSyncJson() {
        final CubismModel model = requireActiveModel();
        final MotionSyncSettings current = model.motionSyncSettings();
        final List<MotionSyncSettings.Setting> settings = current == null ? List.of() : current.settings();
        if (settings.isEmpty()) {
            return new MotionSyncService.MotionSyncJsonExportResult(true, 0, "");
        }
        return EditorHostThread.dispatch(OP_EXPORT_JSON, () -> {
            final ClassLoader loader = requireHostLoader();
            final List<?> nativeSources = toNativeSources.apply(settings);
            final Optional<String> json = NativeMotionSyncJsonAccess.formatSources(profile, loader, nativeSources);
            return new MotionSyncService.MotionSyncJsonExportResult(json.isPresent(), settings.size(), json.orElse(""));
        });
    }

    MotionSyncService.MotionSyncJsonExportResult exportMotionSyncJson(final Path outputPath) {
        Objects.requireNonNull(outputPath, "outputPath");
        final MotionSyncService.MotionSyncJsonExportResult result = exportMotionSyncJson();
        if (result.available() && !result.json().isEmpty()) {
            NativeMotionSyncJsonAccess.writeJsonFile(outputPath, result.json());
        }
        return result;
    }

    MotionSyncService.MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
        Objects.requireNonNull(jsonBytes, "jsonBytes");
        final CubismModel model = requireActiveModel();
        final Path tempFile = NativeMotionSyncJsonAccess.stageJsonBytesToTempFile(jsonBytes);
        final List<MotionSyncSettings.Setting> parsedSettings;
        try {
            parsedSettings = EditorHostThread.dispatch(OP_IMPORT_JSON, () -> {
                final ClassLoader loader = requireHostLoader();
                final List<?> nativeSources = NativeMotionSyncJsonAccess.parseJsonFile(profile, loader, tempFile);
                return fromNativeSources.apply(nativeSources);
            });
        } finally {
            deleteQuietly(tempFile);
        }
        final MotionSyncSettings applied =
                model.replaceMotionSyncSettings(new MotionSyncSettings.DocumentSpec(parsedSettings));
        return new MotionSyncService.MotionSyncJsonImportResult(true, parsedSettings.size(), applied);
    }

    MotionSyncService.MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
        Objects.requireNonNull(inputPath, "inputPath");
        if (!Files.isRegularFile(inputPath)) {
            throw new IllegalArgumentException("MotionSync JSON file does not exist: " + inputPath);
        }
        final CubismModel model = requireActiveModel();
        final List<MotionSyncSettings.Setting> parsedSettings = EditorHostThread.dispatch(OP_IMPORT_JSON, () -> {
            final ClassLoader loader = requireHostLoader();
            final List<?> nativeSources = NativeMotionSyncJsonAccess.parseJsonFile(profile, loader, inputPath);
            return fromNativeSources.apply(nativeSources);
        });
        final MotionSyncSettings applied =
                model.replaceMotionSyncSettings(new MotionSyncSettings.DocumentSpec(parsedSettings));
        return new MotionSyncService.MotionSyncJsonImportResult(true, parsedSettings.size(), applied);
    }

    // -------------------------------------------------------------------------
    // Event-driven OWViewer Audio Preview & Analysis
    // -------------------------------------------------------------------------

    MotionSyncService.OwAudioPreviewState owAudioState() {
        return NativeOwWindowController.onHostThread(OP_OW_STATE, this::readOwAudioStateOnHostThread);
    }

    MotionSyncService.OwAudioPreviewState loadOwAudio(final Path audioFile) {
        Objects.requireNonNull(audioFile, "audioFile");
        if (!Files.isRegularFile(audioFile)) {
            throw new IllegalArgumentException("Audio file does not exist: " + audioFile);
        }
        return NativeOwWindowController.onHostThread(OP_OW_LOAD_AUDIO, () -> {
            final Object owMotionSync = requireOwMotionSync();
            final Object updated = invoke(owMotionSync, profile.owMotionSyncUpdateAudioMethod(), audioFile.toFile());
            if (Boolean.FALSE.equals(updated)) {
                throw new IllegalStateException("OWData_MotionSync rejected audio file: " + audioFile);
            }
            invoke(owMotionSync, profile.owMotionSyncUpdateClipStateMethod());
            NativeOwWindowController.notifyLifecycleWaiters();
            return snapshotOwAudioState(owMotionSync);
        });
    }

    MotionSyncService.OwAudioPreviewState controlOwAudio(final MotionSyncService.OwAudioControlRequest request) {
        Objects.requireNonNull(request, "request");
        return NativeOwWindowController.onHostThread(OP_OW_CONTROL, () -> {
            final Object owMotionSync = requireOwMotionSync();
            if (request.selectedSettingId() != null) {
                invoke(owMotionSync, profile.owMotionSyncUpdateSelectedSettingMethod(), request.selectedSettingId());
            }
            if (request.repeat() != null) {
                invokeWithSignature(
                        owMotionSync, profile.owMotionSyncRepeatSetter(), new Class<?>[] {boolean.class}, new Object[] {
                            request.repeat()
                        });
            }
            if (request.action() != null) {
                applyOwAudioAction(owMotionSync, request.action());
            }
            NativeOwWindowController.notifyLifecycleWaiters();
            return snapshotOwAudioState(owMotionSync);
        });
    }

    Optional<MotionSyncService.OwAnalyzedResult> owAnalyzedResult() {
        if (!profile.analyzedResultSupported()) {
            return Optional.empty();
        }
        return NativeOwWindowController.onHostThread(OP_OW_ANALYZED_RESULT, () -> {
            final Object owMotionSync = requireOwMotionSync();
            return readAnalyzedResultOnHostThread(owMotionSync);
        });
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private MotionSyncService.PresetCatalog readCatalogOnHostThread(final Object manager) {
        final boolean hasCustomized = Boolean.TRUE.equals(invoke(manager, profile.presetManagerHasCustomizedMethod()));
        final Object rawIds = invoke(manager, profile.presetManagerExistedIdsMethod());
        final List<String> allIds = new ArrayList<>();
        if (rawIds instanceof Collection<?> collection) {
            for (final Object id : collection) {
                if (id != null && !id.toString().isBlank()) {
                    allIds.add(id.toString());
                }
            }
        }
        final Set<String> defaultIds = allIds.isEmpty() ? Set.of() : filterDefaultIds(manager, allIds);
        final List<MotionSyncService.PresetEntry> entries = new ArrayList<>(allIds.size());
        for (final String id : allIds) {
            final Object preset = invoke(manager, profile.presetManagerGetByIdMethod(), id);
            if (preset != null) {
                entries.add(snapshotPreset(preset, defaultIds.contains(id)));
            }
        }
        return new MotionSyncService.PresetCatalog(true, hasCustomized, entries);
    }

    private Set<String> filterDefaultIds(final Object manager, final List<String> ids) {
        final Object rawDefaults = invokeWithSignature(
                manager, profile.presetManagerFilterDefaultIdsMethod(), new Class<?>[] {List.class}, new Object[] {ids
                });
        final Set<String> result = new LinkedHashSet<>();
        if (rawDefaults instanceof Collection<?> collection) {
            for (final Object item : collection) {
                if (item != null) {
                    result.add(item.toString());
                }
            }
        }
        return result;
    }

    private MotionSyncService.PresetEntry snapshotPreset(final Object preset, final boolean builtIn) {
        final String id = readPresetId(preset);
        final String name = stringOrEmpty(invoke(preset, profile.presetGetNameMethod()));
        final Object guidObj = invoke(preset, profile.presetGetGuidMethod());
        final String guid = guidObj == null ? "" : guidObj.toString();
        final Object mappingObj = invoke(preset, profile.presetGetMappingMethod());
        final Optional<MotionSyncSettings.Mapping> mapping =
                mappingObj == null ? Optional.empty() : readNativeMapping.apply(mappingObj);
        return new MotionSyncService.PresetEntry(id, name, guid, builtIn, mapping);
    }

    private String readPresetId(final Object preset) {
        final Object idObj = invoke(preset, profile.presetGetIdMethod());
        if (idObj == null) {
            throw new IllegalStateException("MotionSyncPreset returned null ID.");
        }
        final Object idStr = invoke(idObj, profile.presetIdStringMethod());
        if (idStr == null || idStr.toString().isBlank()) {
            throw new IllegalStateException("MotionSyncPresetId returned blank ID string.");
        }
        return idStr.toString();
    }

    private Object instantiatePreset(final ClassLoader loader, final MotionSyncService.CreatePresetRequest request) {
        try {
            final Class<?> presetIdClass = loadHostClass(profile.presetIdClass(), loader);
            final Constructor<?> idCtor = HostHandleBinder.publicConstructor(presetIdClass, String.class);
            final Object presetId = HostHandleBinder.newInstance(idCtor, request.id());

            final Class<?> presetClass = loadHostClass(profile.presetClass(), loader);
            final Constructor<?> presetCtor =
                    HostHandleBinder.publicConstructor(presetClass, presetIdClass, String.class);
            final Object preset = HostHandleBinder.newInstance(presetCtor, presetId, request.name());
            if (request.mapping().isPresent()) {
                final Object nativeMapping =
                        toNativeMapping.apply(request.mapping().get());
                if (nativeMapping != null) {
                    invoke(preset, profile.presetSetMappingMethod(), nativeMapping);
                }
            }
            return preset;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to construct host MotionSyncPreset.", failure);
        }
    }

    private MotionSyncService.OwAudioPreviewState readOwAudioStateOnHostThread() {
        final NativeOwWindowController.LiveOwSession session = owSessionSupplier.get();
        final String note = analyzedCapabilityNote();
        if (session == null || session.project() == null) {
            return MotionSyncService.OwAudioPreviewState.closed(true, profile.analyzedResultSupported(), note);
        }
        final Object owMotionSync = resolveOwMotionSyncOrNull(session.project());
        if (owMotionSync == null) {
            return new MotionSyncService.OwAudioPreviewState(
                    true,
                    true,
                    false,
                    "",
                    false,
                    false,
                    0L,
                    "",
                    profile.analyzedResultSupported(),
                    note,
                    Optional.empty());
        }
        return snapshotOwAudioState(owMotionSync);
    }

    private MotionSyncService.OwAudioPreviewState snapshotOwAudioState(final Object owMotionSync) {
        final String audioFileName = resolveAudioFileName(owMotionSync);
        final boolean audioLoaded = !audioFileName.isEmpty();
        final String selectedSettingId =
                stringOrEmpty(invoke(owMotionSync, profile.owMotionSyncSelectedSettingGetter()));
        final boolean playing = Boolean.TRUE.equals(invoke(owMotionSync, profile.owMotionSyncPlayingGetter()));
        final boolean repeat = Boolean.TRUE.equals(invoke(owMotionSync, profile.owMotionSyncRepeatGetter()));
        final Object rawPos = invoke(owMotionSync, profile.owMotionSyncPlayingPosGetter());
        final long posMicros = rawPos instanceof Number n ? Math.max(0L, n.longValue()) : 0L;
        final Optional<MotionSyncService.OwAnalyzedResult> analyzed =
                profile.analyzedResultSupported() ? readAnalyzedResultOnHostThread(owMotionSync) : Optional.empty();
        return new MotionSyncService.OwAudioPreviewState(
                true,
                true,
                audioLoaded,
                audioFileName,
                playing,
                repeat,
                posMicros,
                selectedSettingId,
                profile.analyzedResultSupported(),
                analyzedCapabilityNote(),
                analyzed);
    }

    private String resolveAudioFileName(final Object owMotionSync) {
        final Object rawFile = invoke(owMotionSync, profile.owMotionSyncAudioFileGetter());
        if (rawFile instanceof File file) {
            return file.getName();
        }
        return rawFile == null ? "" : rawFile.toString();
    }

    private void applyOwAudioAction(final Object owMotionSync, final MotionSyncService.OwAudioControlAction action) {
        switch (action) {
            case RESTART -> {
                invokeWithSignature(
                        owMotionSync,
                        profile.owMotionSyncPlayingSetter(),
                        new Class<?>[] {boolean.class},
                        new Object[] {Boolean.TRUE});
                invoke(owMotionSync, profile.owMotionSyncRestartClipMethod());
            }
            case RESUME -> {
                invokeWithSignature(
                        owMotionSync,
                        profile.owMotionSyncPlayingSetter(),
                        new Class<?>[] {boolean.class},
                        new Object[] {Boolean.TRUE});
                invoke(owMotionSync, profile.owMotionSyncResumeClipMethod());
            }
            case STOP -> {
                invokeWithSignature(
                        owMotionSync,
                        profile.owMotionSyncPlayingSetter(),
                        new Class<?>[] {boolean.class},
                        new Object[] {Boolean.FALSE});
                invoke(owMotionSync, profile.owMotionSyncStopClipMethod());
            }
            case CLOSE_CLIP -> {
                invokeWithSignature(
                        owMotionSync,
                        profile.owMotionSyncPlayingSetter(),
                        new Class<?>[] {boolean.class},
                        new Object[] {Boolean.FALSE});
                invoke(owMotionSync, profile.owMotionSyncCloseClipMethod());
            }
            case RESET_POSITION -> invoke(owMotionSync, profile.owMotionSyncResetClipPosMethod());
            case CLEAR -> invoke(owMotionSync, profile.owMotionSyncClearAudioMethod());
            case SYNC_STATE -> invoke(owMotionSync, profile.owMotionSyncUpdateClipStateMethod());
        }
    }

    private Optional<MotionSyncService.OwAnalyzedResult> readAnalyzedResultOnHostThread(final Object owMotionSync) {
        if (!profile.analyzedResultSupported() || profile.owMotionSyncAnalyzedResultGetter() == null) {
            return Optional.empty();
        }
        final Object analyzed = invoke(owMotionSync, profile.owMotionSyncAnalyzedResultGetter());
        if (analyzed == null) {
            return Optional.empty();
        }
        final Object rawCount = invoke(analyzed, profile.owAnalyzedResultFrameCountMethod());
        final int frameCount = rawCount instanceof Number n ? Math.max(0, n.intValue()) : 0;
        final boolean empty = Boolean.TRUE.equals(invoke(analyzed, profile.owAnalyzedResultIsEmptyMethod()));
        if (empty || frameCount == 0) {
            return Optional.of(new MotionSyncService.OwAnalyzedResult(0, true, List.of(), List.of()));
        }
        final List<Integer> sampleIndices = selectSampleIndices(frameCount);
        final Set<String> allParamIds = new LinkedHashSet<>();
        final List<MotionSyncService.OwAnalyzedFrameSample> samples = new ArrayList<>(sampleIndices.size());
        for (final int frameIndex : sampleIndices) {
            final Object rawIds = invokeWithSignature(
                    analyzed, profile.owAnalyzedResultParamIdsMethod(), new Class<?>[] {int.class}, new Object[] {
                        frameIndex
                    });
            final Map<String, Float> values = new LinkedHashMap<>();
            if (rawIds instanceof Collection<?> ids) {
                for (final Object rawId : ids) {
                    if (rawId == null) {
                        continue;
                    }
                    final String paramId = rawId.toString();
                    if (paramId.isBlank()) {
                        continue;
                    }
                    allParamIds.add(paramId);
                    final Object rawVal = invokeWithSignature(
                            analyzed,
                            profile.owAnalyzedResultFrameValueMethod(),
                            new Class<?>[] {int.class, String.class},
                            new Object[] {frameIndex, paramId});
                    if (rawVal instanceof Number n && Float.isFinite(n.floatValue())) {
                        values.put(paramId, n.floatValue());
                    }
                }
            }
            samples.add(new MotionSyncService.OwAnalyzedFrameSample(frameIndex, values));
        }
        return Optional.of(
                new MotionSyncService.OwAnalyzedResult(frameCount, false, List.copyOf(allParamIds), samples));
    }

    private static List<Integer> selectSampleIndices(final int frameCount) {
        if (frameCount <= MAX_ANALYZED_FRAME_SAMPLES) {
            final List<Integer> all = new ArrayList<>(frameCount);
            for (int i = 0; i < frameCount; i++) {
                all.add(i);
            }
            return all;
        }
        final Set<Integer> indices = new LinkedHashSet<>();
        indices.add(0);
        indices.add(frameCount / 4);
        indices.add(frameCount / 2);
        indices.add((frameCount * 3) / 4);
        indices.add(frameCount - 1);
        return List.copyOf(indices);
    }

    private String analyzedCapabilityNote() {
        if (profile.analyzedResultSupported()) {
            return "";
        }
        return "OWData_MotionSync#getAnalyzedResult requires Cubism Editor 5.2.00 or newer (active host: "
                + profile.version() + ").";
    }

    private Object requireOwMotionSync() {
        final NativeOwWindowController.LiveOwSession session =
                OwViewerSessionKernel.requireLoadedProjectSession(owSessionSupplier, ERR_VIEWER_CLOSED, ERR_NO_PROJECT);
        final Object owMotionSync = resolveOwMotionSyncOrNull(session.project());
        if (owMotionSync == null) {
            throw new IllegalStateException(ERR_NO_OW_MOTIONSYNC);
        }
        return owMotionSync;
    }

    private Object resolveOwMotionSyncOrNull(final Object owProject) {
        final Object owner;
        if (profile.owProjectAppProjectGetter() != null) {
            owner = OwViewerSessionKernel.resolveAppProject(owProject, profile.owProjectAppProjectGetter());
            if (owner == null) {
                return null;
            }
        } else {
            owner = owProject;
        }
        return invoke(owner, profile.owProjectMotionSyncGetter());
    }

    private Object requirePresetManager() {
        final Object manager = presetManagerSupplier.get();
        if (manager == null) {
            throw new IllegalStateException("Host MotionSyncPresetManager is unavailable.");
        }
        return manager;
    }

    private ClassLoader requireHostLoader() {
        final ClassLoader loader = hostLoaderSupplier.get();
        if (loader == null) {
            throw new IllegalStateException("Host Cubism class loader is unavailable.");
        }
        return loader;
    }

    private CubismModel requireActiveModel() {
        final CubismModel model = activeModelSupplier.get();
        if (model == null) {
            throw new IllegalStateException(ERR_NO_ACTIVE_MODEL);
        }
        return model;
    }

    private static Object resolveOrCreateLivePresetManager(
            final MotionSyncPresetsOwHostProfile profile, final ClassLoader hostLoader) {
        final CachedPresetManager cached = CACHED_PRESET_MANAGER.get();
        if (cached != null
                && cached.hostLoader() == hostLoader
                && cached.version().equals(profile.version())) {
            return cached.instance();
        }
        try {
            final Class<?> managerClass = loadHostClass(profile.presetManagerClass(), hostLoader);
            final Method defaultUrlGetter =
                    HostHandleBinder.declaredMethodMember(managerClass, profile.presetManagerDefaultUrlGetter());
            final URL defaultUrl = (URL) HostHandleBinder.invokeMethod(defaultUrlGetter, null);

            final Method userFileGetter =
                    HostHandleBinder.declaredMethodMember(managerClass, profile.presetManagerUserFileGetter());
            final File userFile = (File) HostHandleBinder.invokeMethod(userFileGetter, null);

            final Constructor<?> ctor = HostHandleBinder.publicConstructor(managerClass, URL.class, File.class);
            final Object instance = HostHandleBinder.newInstance(ctor, defaultUrl, userFile);
            CACHED_PRESET_MANAGER.set(new CachedPresetManager(profile.version(), hostLoader, instance));
            return instance;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to initialize host MotionSyncPresetManager.", failure);
        }
    }

    private static Class<?> loadHostClass(final String internalOrBinaryName, final ClassLoader loader)
            throws ClassNotFoundException {
        return loader.loadClass(internalOrBinaryName.replace('/', '.'));
    }

    private static VerifiedMemberResolver requireResolver() {
        final VerifiedMemberResolver resolver = EDITOR_MODEL_RESOLVER.get();
        if (resolver == null) {
            throw new IllegalStateException("Verified editor-model member resolver is unavailable for MotionSync.");
        }
        return resolver;
    }

    private static List<?> convertSettingsToNative(final List<MotionSyncSettings.Setting> settings) {
        final VerifiedMemberResolver resolver = requireResolver();
        final List<Object> result = new ArrayList<>(settings.size());
        for (final MotionSyncSettings.Setting setting : settings) {
            result.add(NativeMotionSyncBridge.toNativeSetting(resolver, setting));
        }
        return result;
    }

    private static List<MotionSyncSettings.Setting> convertNativeToSettings(final List<?> nativeSources) {
        final VerifiedMemberResolver resolver = requireResolver();
        final List<MotionSyncSettings.Setting> result = new ArrayList<>(nativeSources.size());
        for (final Object source : nativeSources) {
            if (source != null) {
                result.add(NativeMotionSyncBridge.readSetting(resolver, source));
            }
        }
        return List.copyOf(result);
    }

    private static Optional<MotionSyncSettings.Mapping> readNativeMappingSafe(final Object nativeMapping) {
        final VerifiedMemberResolver resolver = EDITOR_MODEL_RESOLVER.get();
        if (resolver == null || nativeMapping == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(NativeMotionSyncBridge.readMapping(resolver, nativeMapping));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Object toNativeMappingSafe(final MotionSyncSettings.Mapping mapping) {
        final VerifiedMemberResolver resolver = requireResolver();
        return NativeMotionSyncBridge.toNativeMapping(resolver, mapping);
    }

    private static Object invoke(final Object target, final String methodName, final Object... args) {
        try {
            final Method method = HostHandleBinder.open(findCompatibleMethod(target.getClass(), methodName, args));
            return HostHandleBinder.invokeMethod(method, target, args);
        } catch (InvocationTargetException invocation) {
            final Throwable cause = invocation.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Host method invocation failed: " + methodName, cause);
        } catch (ReflectiveOperationException reflection) {
            throw new IllegalStateException("Host method invocation failed: " + methodName, reflection);
        }
    }

    private static Object invokeWithSignature(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object[] args) {
        try {
            final Method method =
                    HostHandleBinder.open(HostHandleBinder.publicMethod(target.getClass(), methodName, paramTypes));
            return HostHandleBinder.invokeMethod(method, target, args);
        } catch (InvocationTargetException invocation) {
            final Throwable cause = invocation.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Host method invocation failed: " + methodName, cause);
        } catch (ReflectiveOperationException reflection) {
            throw new IllegalStateException("Host method invocation failed: " + methodName, reflection);
        }
    }

    private static Method findCompatibleMethod(final Class<?> type, final String methodName, final Object[] args)
            throws NoSuchMethodException {
        for (final Method candidate : type.getMethods()) {
            if (!candidate.getName().equals(methodName)) {
                continue;
            }
            final Class<?>[] params = candidate.getParameterTypes();
            if (params.length != args.length) {
                continue;
            }
            if (areArgumentsCompatible(params, args)) {
                return candidate;
            }
        }
        throw new NoSuchMethodException(type.getName() + "#" + methodName + "/" + args.length);
    }

    private static boolean areArgumentsCompatible(final Class<?>[] params, final Object[] args) {
        for (int i = 0; i < params.length; i++) {
            final Object arg = args[i];
            if (arg == null) {
                if (params[i].isPrimitive()) {
                    return false;
                }
                continue;
            }
            if (!isAssignable(params[i], arg.getClass())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAssignable(final Class<?> paramType, final Class<?> argType) {
        if (paramType.isAssignableFrom(argType)) {
            return true;
        }
        if (!paramType.isPrimitive()) {
            return false;
        }
        return (paramType == boolean.class && argType == Boolean.class)
                || (paramType == int.class && argType == Integer.class)
                || (paramType == long.class && argType == Long.class)
                || (paramType == float.class && argType == Float.class)
                || (paramType == double.class && argType == Double.class);
    }

    private static void requireNonBlank(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank.");
        }
    }

    private static String stringOrEmpty(final Object value) {
        return value == null ? "" : value.toString();
    }

    private static void deleteQuietly(final Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // Best-effort temp file cleanup.
            }
        }
    }

    private record CachedPresetManager(String version, ClassLoader hostLoader, Object instance) {}

    private static final class BoundService implements MotionSyncService {

        private final NativeMotionSyncServiceBridge bridge;

        private BoundService(final NativeMotionSyncServiceBridge bridge) {
            this.bridge = bridge;
        }

        @Override
        public PresetCatalog listPresets() {
            return bridge.listPresets();
        }

        @Override
        public Optional<PresetEntry> preset(final String idOrName) {
            return bridge.preset(idOrName);
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            return bridge.createPreset(request);
        }

        @Override
        public PresetEntry renamePreset(final String presetId, final String newName) {
            return bridge.renamePreset(presetId, newName);
        }

        @Override
        public DeletePresetsResult deletePresets(final List<String> presetIds) {
            return bridge.deletePresets(presetIds);
        }

        @Override
        public byte[] exportPresetsXml() {
            return bridge.exportPresetsXml();
        }

        @Override
        public MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
            return bridge.exportPresetsJson(settings);
        }

        @Override
        public void savePresets() {
            bridge.savePresets();
        }

        @Override
        public PresetCatalog resetPresets() {
            return bridge.resetPresets();
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson() {
            return bridge.exportMotionSyncJson();
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final Path outputPath) {
            return bridge.exportMotionSyncJson(outputPath);
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final UserFileHandle outputFile) {
            throw new UnsupportedOperationException(
                    "UserFileHandle export must be invoked through CubismFacade.motionSync().");
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
            return bridge.importMotionSyncJson(jsonBytes);
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
            return bridge.importMotionSyncJson(inputPath);
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final UserFileHandle inputFile) {
            throw new UnsupportedOperationException(
                    "UserFileHandle import must be invoked through CubismFacade.motionSync().");
        }

        @Override
        public OwAudioPreviewState owAudioState() {
            return bridge.owAudioState();
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final Path audioFile) {
            return bridge.loadOwAudio(audioFile);
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final UserFileHandle audioFile) {
            throw new UnsupportedOperationException(
                    "UserFileHandle audio loading must be invoked through CubismFacade.motionSync().");
        }

        @Override
        public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
            return bridge.controlOwAudio(request);
        }

        @Override
        public Optional<OwAnalyzedResult> owAnalyzedResult() {
            return bridge.owAnalyzedResult();
        }

        @Override
        public HeadlessEngineInfo headlessEngineInfo() {
            return bridge.headlessEngineInfo();
        }

        @Override
        public HeadlessAnalysisResult analyzeAudioHeadless(final HeadlessAnalysisRequest request) {
            return bridge.analyzeAudioHeadless(request);
        }

        @Override
        public CompletionStage<HeadlessAnalysisResult> analyzeAudioHeadlessAsync(
                final HeadlessAnalysisRequest request) {
            return bridge.analyzeAudioHeadlessAsync(request);
        }
    }

    private static final class LiveDelegatingService implements MotionSyncService {

        private final Supplier<CubismModel> activeModelSupplier;

        private LiveDelegatingService(final Supplier<CubismModel> activeModelSupplier) {
            this.activeModelSupplier = activeModelSupplier;
        }

        private NativeMotionSyncServiceBridge resolveBridge() {
            final String version = ACTIVE_HOST_VERSION.get();
            final ClassLoader loader = HOST_CLASS_LOADER.get();
            if (version == null || version.isBlank() || loader == null) {
                throw new UnsupportedOperationException(
                        "Native MotionSync service requires an admitted reviewed Cubism Editor host.");
            }
            final MotionSyncPresetsOwHostProfile profile = MotionSyncPresetsOwHostProfile.requireVersion(version);
            final OwExpressionPoseHostProfile owProfile = OwExpressionPoseHostProfile.requireVersion(version);
            return new NativeMotionSyncServiceBridge(
                    profile,
                    () -> loader,
                    () -> resolveOrCreateLivePresetManager(profile, loader),
                    () -> NativeOwWindowController.findLiveSession(owProfile, loader),
                    activeModelSupplier,
                    NativeMotionSyncServiceBridge::convertSettingsToNative,
                    NativeMotionSyncServiceBridge::convertNativeToSettings,
                    NativeMotionSyncServiceBridge::readNativeMappingSafe,
                    NativeMotionSyncServiceBridge::toNativeMappingSafe);
        }

        @Override
        public PresetCatalog listPresets() {
            return resolveBridge().listPresets();
        }

        @Override
        public Optional<PresetEntry> preset(final String idOrName) {
            return resolveBridge().preset(idOrName);
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            return resolveBridge().createPreset(request);
        }

        @Override
        public PresetEntry renamePreset(final String presetId, final String newName) {
            return resolveBridge().renamePreset(presetId, newName);
        }

        @Override
        public DeletePresetsResult deletePresets(final List<String> presetIds) {
            return resolveBridge().deletePresets(presetIds);
        }

        @Override
        public byte[] exportPresetsXml() {
            return resolveBridge().exportPresetsXml();
        }

        @Override
        public MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
            return resolveBridge().exportPresetsJson(settings);
        }

        @Override
        public void savePresets() {
            resolveBridge().savePresets();
        }

        @Override
        public PresetCatalog resetPresets() {
            return resolveBridge().resetPresets();
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson() {
            return resolveBridge().exportMotionSyncJson();
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final Path outputPath) {
            return resolveBridge().exportMotionSyncJson(outputPath);
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final UserFileHandle outputFile) {
            throw new UnsupportedOperationException(
                    "UserFileHandle export must be invoked through CubismFacade.motionSync().");
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
            return resolveBridge().importMotionSyncJson(jsonBytes);
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
            return resolveBridge().importMotionSyncJson(inputPath);
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final UserFileHandle inputFile) {
            throw new UnsupportedOperationException(
                    "UserFileHandle import must be invoked through CubismFacade.motionSync().");
        }

        @Override
        public OwAudioPreviewState owAudioState() {
            return resolveBridge().owAudioState();
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final Path audioFile) {
            return resolveBridge().loadOwAudio(audioFile);
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final UserFileHandle audioFile) {
            throw new UnsupportedOperationException(
                    "UserFileHandle audio loading must be invoked through CubismFacade.motionSync().");
        }

        @Override
        public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
            return resolveBridge().controlOwAudio(request);
        }

        @Override
        public Optional<OwAnalyzedResult> owAnalyzedResult() {
            return resolveBridge().owAnalyzedResult();
        }

        @Override
        public HeadlessEngineInfo headlessEngineInfo() {
            final String version = ACTIVE_HOST_VERSION.get();
            final ClassLoader loader = HOST_CLASS_LOADER.get();
            if (version == null || version.isBlank() || loader == null) {
                return HeadlessEngineInfo.unavailable(
                        "Native MotionSync service requires an admitted reviewed Cubism Editor host.");
            }
            return NativeMotionSyncEngineBridge.forHost(version, () -> loader, activeModelSupplier)
                    .engineInfo();
        }

        @Override
        public HeadlessAnalysisResult analyzeAudioHeadless(final HeadlessAnalysisRequest request) {
            return resolveHeadlessEngineBridge().analyze(request);
        }

        @Override
        public CompletionStage<HeadlessAnalysisResult> analyzeAudioHeadlessAsync(
                final HeadlessAnalysisRequest request) {
            return resolveHeadlessEngineBridge().analyzeAsync(request);
        }

        private NativeMotionSyncEngineBridge resolveHeadlessEngineBridge() {
            final String version = ACTIVE_HOST_VERSION.get();
            final ClassLoader loader = HOST_CLASS_LOADER.get();
            if (version == null || version.isBlank() || loader == null) {
                throw new UnsupportedOperationException(
                        "Native MotionSync service requires an admitted reviewed Cubism Editor host.");
            }
            return NativeMotionSyncEngineBridge.forHost(version, () -> loader, activeModelSupplier);
        }
    }
}
