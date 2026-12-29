package dev.turboism.keybinding;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.KeyStroke;
import javax.swing.text.JTextComponent;

/**
 * Runtime implementation of {@link KeybindingService} and the global key interceptor.
 *
 * <p>Interception installs one {@link java.awt.KeyEventDispatcher} on the host JVM's
 * {@link KeyboardFocusManager} — the funnel every host key event travels through before any
 * component, menu accelerator or native key handler sees it. That is the "native key
 * capture" seam: it needs no versioned host mapping because it is pure JDK AWT, and it sees
 * host and plugin windows alike.</p>
 *
 * <p>Resolution order for each press/release pair:</p>
 * <ol>
 *   <li>a winning plugin binding invokes the action through the action router (which already
 *       dispatches plugin handlers off the EDT) and consumes the event;</li>
 *   <li>a winning native rebind consumes the original event and redispatches a translated
 *       event carrying the native keystroke to the same focus owner, so the host processes
 *       its original shortcut unchanged;</li>
 *   <li>a native keystroke that was rebound away or disabled is consumed (suppressed);</li>
 *   <li>everything else passes through untouched.</li>
 * </ol>
 *
 * <p>Safety rules: while an editable text component holds focus, plain (modifier-free)
 * bindings do not fire so typing stays intact; {@link #suspendInterception()} bypasses all
 * interception (used by the capture dialog); synthesized translation events are flagged so
 * the dispatcher never re-translates its own output.</p>
 */
public final class RuntimeKeybindingService implements KeybindingService, AutoCloseable {

    private static final int PROFILE_VERSION = 1;
    private static final ObjectMapper PROFILE_WRITER = RuntimeJson.canonical();
    private static final ObjectMapper PROFILE_READER = RuntimeJson.strict();

    private final KeybindingStore store;
    private final KeybindingTable table = new KeybindingTable();
    private final RuntimeEditorUiActionRouter actionRouter;
    private final Function<String, String> pluginNames;
    private final Supplier<List<KeybindingTable.NativeRow>> nativeCatalog;
    private final Consumer<String> diagnostic;
    private final Object lock = new Object();
    private final AtomicInteger suspensions = new AtomicInteger();
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Registration registryListener;
    /** Per-action-registry listeners, attached while the registry is live; guarded by {@link #lock}. */
    private final Map<RuntimeActionRegistry, Registration> actionListeners = new java.util.LinkedHashMap<>();
    /** Last catalog stroke per non-custom native row id; guarded by {@link #lock}. */
    private final Map<String, String> catalogStrokes = new TreeMap<>();
    /**
     * Non-custom rows whose forward target was explicitly overridden (via
     * {@link #setNativeStroke} or a persisted override). Catalog rescans refresh their
     * label but keep the overridden stroke; guarded by {@link #lock}.
     */
    private final Set<String> nativeOverrides = new java.util.HashSet<>();
    /**
     * Set when the last catalog scan found no menu accelerators — typically because the host
     * builds its menu bar after the runtime installs. While set, each key event and snapshot
     * re-scans until the host menu bar appears; cleared on the first non-empty scan.
     */
    private final AtomicBoolean catalogPending = new AtomicBoolean();

    private final KeybindingChangeListeners changeListeners = new KeybindingChangeListeners();

    private final java.awt.KeyEventDispatcher dispatcher = this::dispatchKeyEvent;
    /** Set on the EDT while a translated event is being redispatched so it passes through. */
    private final ThreadLocal<Boolean> translating = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * Creates a new {@code RuntimeKeybindingService} instance.
     *
     * @param storeFile the store file
     * @param actionRouter the action router
     * @param pluginNames the plugin names
     * @param diagnostic the diagnostic
     */
    public RuntimeKeybindingService(
            final Path storeFile,
            final RuntimeEditorUiActionRouter actionRouter,
            final Function<String, String> pluginNames,
            final Consumer<String> diagnostic) {
        this(storeFile, actionRouter, pluginNames, diagnostic, () -> NativeShortcutCatalog.scan());
    }

    /**
     * Creates a new {@code RuntimeKeybindingService} instance with a resolver that maps host
     * native menu action commands to canonical {@code EditorCommand} identifiers.
     *
     * @param storeFile the store file
     * @param actionRouter the action router
     * @param pluginNames the plugin names
     * @param diagnostic the diagnostic
     * @param nativeCommandIdResolver maps a host native action command to an {@code EditorCommand}
     *     id (or empty string when unmapped)
     */
    public RuntimeKeybindingService(
            final Path storeFile,
            final RuntimeEditorUiActionRouter actionRouter,
            final Function<String, String> pluginNames,
            final Consumer<String> diagnostic,
            final Function<String, String> nativeCommandIdResolver) {
        this(
                storeFile,
                actionRouter,
                pluginNames,
                diagnostic,
                () -> NativeShortcutCatalog.scan(
                        Objects.requireNonNull(nativeCommandIdResolver, "nativeCommandIdResolver")));
    }

    /** Visible for tests — injects the native catalog source. */
    RuntimeKeybindingService(
            final Path storeFile,
            final RuntimeEditorUiActionRouter actionRouter,
            final Function<String, String> pluginNames,
            final Consumer<String> diagnostic,
            final Supplier<List<KeybindingTable.NativeRow>> nativeCatalog) {
        this.store = new KeybindingStore(Objects.requireNonNull(storeFile, "storeFile"));
        this.actionRouter = Objects.requireNonNull(actionRouter, "actionRouter");
        this.pluginNames = Objects.requireNonNull(pluginNames, "pluginNames");
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.nativeCatalog = Objects.requireNonNull(nativeCatalog, "nativeCatalog");
        // Action rows enumerate lazily after plugins load: re-scan the router whenever an
        // owner's registry set changes so dormant persisted bindings activate without the
        // keybindings window ever having to open.
        this.registryListener = actionRouter.listen(this::registriesChanged);
    }

    /**
     * Loads persisted state and enumerates the host's native rows by reading live menu
     * accelerators ({@link NativeShortcutCatalog}) — the catalog always reflects the running
     * host version rather than a maintained key table. Invalid persisted entries are skipped
     * and reported through the diagnostic sink; a missing file means defaults. The file read,
     * the menu-bar scan and the plugin-action scan run without the mutation lock so no IO or
     * EDT hop can stall service mutations elsewhere.
     */
    public void load() {
        final KeybindingStore.Snapshot snapshot = store.load();
        final PluginScan scan = scanPluginRows();
        final List<KeybindingTable.NativeRow> catalog = scanNativeCatalog();
        synchronized (lock) {
            mergeNativeRows(catalog);
            snapshot.problems().forEach(problem -> diagnostic.accept("keybindings: " + problem));
            int order = 0;
            for (KeybindingStore.CustomNative custom : snapshot.customs()) {
                table.putNativeRow(new KeybindingTable.NativeRow(
                        custom.id(),
                        custom.label(),
                        custom.nativeStroke(),
                        KeybindingTable.State.UNSET,
                        "",
                        true,
                        order++));
            }
            snapshot.nativeKeyOverrides().forEach((id, stroke) -> {
                try {
                    table.setNativeStroke(id, stroke);
                    if (!catalogStrokes.containsKey(id)
                            || !catalogStrokes.get(id).equals(stroke)) {
                        nativeOverrides.add(id);
                    }
                } catch (RuntimeException unknown) {
                    diagnostic.accept("keybindings: native key override for unknown row " + id);
                }
            });
            snapshot.nativeStates().forEach((id, state) -> {
                try {
                    final KeybindingTable.Binding binding = KeybindingTable.decodeBinding(state);
                    if (binding.state() != KeybindingTable.State.UNSET) {
                        table.setNativeBinding(id, binding.state(), binding.stroke());
                    }
                } catch (RuntimeException invalid) {
                    diagnostic.accept("keybindings: invalid native binding for " + id);
                }
            });
            table.restorePluginBindings(snapshot.pluginStates())
                    .forEach(key -> diagnostic.accept("keybindings: invalid plugin binding for " + key));
            applyScan(scan);
        }
        notifyListeners();
    }

    private static final String KEYBINDING_INSTALL_EDT_LABEL = "keybinding dispatcher install";

    /**
     * Installs the global key dispatcher on the host focus manager. Posts on the EDT without
     * blocking startup while the host still owns the EDT; runs inline when already on the EDT.
     */
    public void install() {
        if (closed.get()) {
            return;
        }
        try {
            EdtDispatch.post(KEYBINDING_INSTALL_EDT_LABEL, () -> {
                if (closed.get()) {
                    return;
                }
                KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher);
                installed.set(true);
            });
        } catch (RuntimeException failure) {
            diagnostic.accept("keybindings: dispatcher install failed: " + failure.getMessage());
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            registryListener.close();
        } catch (RuntimeException failure) {
            diagnostic.accept("keybindings: listener removal failed: " + failure.getMessage());
        }
        synchronized (lock) {
            actionListeners.values().forEach(Registration::close);
            actionListeners.clear();
        }
        changeListeners.clear();
        if (installed.compareAndSet(true, false)) {
            EdtDispatch.runEventually(
                    "keybinding dispatcher removal",
                    () -> KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher));
        }
    }

    // ------------------------------------------------------------------ service surface

    @Override
    public List<Row> snapshot() {
        rescanNative();
        final PluginScan scan = scanPluginRows();
        synchronized (lock) {
            applyScan(scan);
            return table.describe();
        }
    }

    @Override
    public void bind(final String rowId, final String keystroke) {
        Objects.requireNonNull(rowId, "rowId");
        final String text = KeyStrokeCodec.display(keystroke);
        synchronized (lock) {
            if (isPluginRow(rowId)) {
                table.setPluginBinding(KeybindingTable.pluginKey(rowId), KeybindingTable.State.BOUND, text);
            } else {
                table.setNativeBinding(KeybindingTable.nativeId(rowId), KeybindingTable.State.BOUND, text);
            }
        }
        persistAndNotify();
    }

    @Override
    public void disable(final String rowId) {
        Objects.requireNonNull(rowId, "rowId");
        synchronized (lock) {
            if (isPluginRow(rowId)) {
                table.setPluginBinding(KeybindingTable.pluginKey(rowId), KeybindingTable.State.DISABLED, "");
            } else {
                table.setNativeBinding(KeybindingTable.nativeId(rowId), KeybindingTable.State.DISABLED, "");
            }
        }
        persistAndNotify();
    }

    @Override
    public void reset(final String rowId) {
        Objects.requireNonNull(rowId, "rowId");
        synchronized (lock) {
            if (isPluginRow(rowId)) {
                table.setPluginBinding(KeybindingTable.pluginKey(rowId), KeybindingTable.State.UNSET, "");
            } else {
                table.setNativeBinding(KeybindingTable.nativeId(rowId), KeybindingTable.State.UNSET, "");
            }
        }
        persistAndNotify();
    }

    @Override
    public void setNativeStroke(final String rowId, final String nativeStroke) {
        Objects.requireNonNull(rowId, "rowId");
        final String text = KeyStrokeCodec.display(nativeStroke);
        synchronized (lock) {
            final String id = KeybindingTable.nativeId(rowId);
            table.setNativeStroke(id, text);
            if (!table.nativeRows().get(id).custom()) {
                if (text.equals(catalogStrokes.get(id))) {
                    nativeOverrides.remove(id);
                } else {
                    nativeOverrides.add(id);
                }
            }
        }
        persistAndNotify();
    }

    @Override
    public String addNativeCommand(final String label, final String nativeStroke) {
        Objects.requireNonNull(label, "label");
        if (label.isBlank()) {
            throw new IllegalArgumentException("native command label must not be blank");
        }
        final String text = KeyStrokeCodec.display(nativeStroke);
        final String id;
        synchronized (lock) {
            id = nextCustomId();
            final int order = table.nativeRows().size();
            table.putNativeRow(new KeybindingTable.NativeRow(
                    id, label.trim(), text, KeybindingTable.State.UNSET, "", true, order));
        }
        persistAndNotify();
        return KeybindingTable.nativeRowId(id);
    }

    @Override
    public void removeRow(final String rowId) {
        Objects.requireNonNull(rowId, "rowId");
        synchronized (lock) {
            table.removeNativeRow(KeybindingTable.nativeId(rowId));
        }
        persistAndNotify();
    }

    @Override
    public void resetAll() {
        synchronized (lock) {
            resetAllLocked();
        }
        persistAndNotify();
    }

    @Override
    public String exportProfileJson() {
        final KeybindingStore.Snapshot snap;
        synchronized (lock) {
            snap = currentSnapshot();
        }
        final Map<String, String> encodedPluginStates = new TreeMap<>();
        snap.pluginStates()
                .forEach((key, state) -> encodedPluginStates.put(KeybindingStore.encodePluginKey(key), state));
        final List<ProfileCustomNative> customs = snap.customs().stream()
                .map(custom ->
                        new ProfileCustomNative(custom.id(), custom.label(), custom.nativeStroke(), custom.order()))
                .toList();
        final ProfileDocument document = new ProfileDocument(
                PROFILE_VERSION,
                encodedPluginStates,
                new TreeMap<>(snap.nativeStates()),
                new TreeMap<>(snap.nativeKeyOverrides()),
                customs);
        try {
            return PROFILE_WRITER.writerWithDefaultPrettyPrinter().writeValueAsString(document);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("failed to serialize keybinding profile", failure);
        }
    }

    @Override
    public ProfileImportPreview previewImportProfileJson(final String json) {
        final ValidatedProfile validated = parseAndValidateProfile(json);
        synchronized (lock) {
            validateNoBuiltinCollisionLocked(validated.customs());
            final KeybindingStore.Snapshot current = currentSnapshot();
            final List<BindingChange> pluginChanges = computePluginChangesLocked(current, validated);
            final List<BindingChange> nativeChanges = computeNativeChangesLocked(current, validated);
            final List<BindingChange> customNativeChanges = computeCustomNativeChangesLocked(current, validated);
            final int predictedConflicts = simulateConflictsLocked(validated);
            return new ProfileImportPreview(pluginChanges, nativeChanges, customNativeChanges, predictedConflicts);
        }
    }

    @Override
    public void importProfileJson(final String json) {
        final ValidatedProfile validated = parseAndValidateProfile(json);
        synchronized (lock) {
            validateNoBuiltinCollisionLocked(validated.customs());
            resetAllLocked();
            int order = 0;
            for (final KeybindingStore.CustomNative custom : validated.customs()) {
                table.putNativeRow(new KeybindingTable.NativeRow(
                        custom.id(),
                        custom.label(),
                        custom.nativeStroke(),
                        KeybindingTable.State.UNSET,
                        "",
                        true,
                        order++));
            }
            validated.nativeKeyOverrides().forEach((id, stroke) -> {
                if (!table.nativeRows().containsKey(id)) {
                    diagnostic.accept("keybindings: imported native key override for unknown row " + id);
                    return;
                }
                table.setNativeStroke(id, stroke);
                if (!table.nativeRows().get(id).custom()
                        && (!catalogStrokes.containsKey(id)
                                || !catalogStrokes.get(id).equals(stroke))) {
                    nativeOverrides.add(id);
                }
            });
            validated.nativeStates().forEach((id, binding) -> {
                if (!table.nativeRows().containsKey(id)) {
                    diagnostic.accept("keybindings: imported native binding for unknown row " + id);
                    return;
                }
                table.setNativeBinding(id, binding.state(), binding.stroke());
            });
            table.restorePluginBindings(validated.pluginStates());
        }
        persistAndNotify();
    }

    private ValidatedProfile parseAndValidateProfile(final String json) {
        if (json == null || json.isBlank()) {
            throw new ProfileValidationException(
                    ProfileValidationError.BLANK_CONTENT, "keybinding profile JSON must not be blank");
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > KeybindingService.MAX_PROFILE_BYTES) {
            throw new ProfileValidationException(
                    ProfileValidationError.TOO_LARGE,
                    "keybinding profile exceeds " + KeybindingService.MAX_PROFILE_BYTES + " bytes");
        }
        final ProfileDocument document;
        try {
            document = PROFILE_READER.readValue(json, ProfileDocument.class);
        } catch (JsonProcessingException failure) {
            throw new ProfileValidationException(
                    ProfileValidationError.INVALID_JSON,
                    "invalid keybinding profile JSON: " + failure.getOriginalMessage(),
                    failure);
        }
        if (document == null) {
            throw new ProfileValidationException(
                    ProfileValidationError.INVALID_JSON, "keybinding profile JSON must be an object");
        }
        if (document.version() == null || document.version() != PROFILE_VERSION) {
            throw new ProfileValidationException(
                    ProfileValidationError.UNSUPPORTED_VERSION,
                    "unsupported keybinding profile version: " + document.version());
        }

        final Map<String, String> validatedPluginStates = new TreeMap<>();
        if (document.pluginStates() != null) {
            for (final Map.Entry<String, String> entry : document.pluginStates().entrySet()) {
                final String rawKey = entry.getKey();
                final String rawValue = entry.getValue();
                if (rawKey == null || rawKey.isBlank() || rawValue == null || rawValue.isBlank()) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "invalid plugin binding entry: " + rawKey);
                }
                try {
                    final String decodedKey = KeybindingStore.decodePluginKey(rawKey);
                    final KeybindingTable.Binding binding = KeybindingTable.decodeBinding(rawValue.trim());
                    if (binding.state() != KeybindingTable.State.UNSET) {
                        validatedPluginStates.put(decodedKey, encodeState(binding.state(), binding.stroke()));
                    }
                } catch (IllegalArgumentException invalid) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "invalid plugin binding entry: " + rawKey, invalid);
                }
            }
        }

        final Map<String, KeybindingTable.Binding> validatedNativeStates = new TreeMap<>();
        if (document.nativeStates() != null) {
            for (final Map.Entry<String, String> entry : document.nativeStates().entrySet()) {
                final String id = entry.getKey();
                final String rawValue = entry.getValue();
                if (id == null || id.isBlank() || rawValue == null || rawValue.isBlank()) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "invalid native binding entry: " + id);
                }
                try {
                    final KeybindingTable.Binding binding = KeybindingTable.decodeBinding(rawValue.trim());
                    if (binding.state() != KeybindingTable.State.UNSET) {
                        validatedNativeStates.put(id, binding);
                    }
                } catch (IllegalArgumentException invalid) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "invalid native binding entry: " + id, invalid);
                }
            }
        }

        final Map<String, String> validatedNativeOverrides = new TreeMap<>();
        if (document.nativeKeyOverrides() != null) {
            for (final Map.Entry<String, String> entry :
                    document.nativeKeyOverrides().entrySet()) {
                final String id = entry.getKey();
                final String rawStroke = entry.getValue();
                if (id == null || id.isBlank() || rawStroke == null || rawStroke.isBlank()) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "invalid native key override entry: " + id);
                }
                try {
                    validatedNativeOverrides.put(id, KeyStrokeCodec.display(rawStroke));
                } catch (IllegalArgumentException invalid) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "invalid native key override entry: " + id, invalid);
                }
            }
        }

        final List<KeybindingStore.CustomNative> validatedCustoms = new ArrayList<>();
        final Set<String> customIds = new LinkedHashSet<>();
        if (document.customs() != null) {
            for (final ProfileCustomNative custom : document.customs()) {
                if (custom == null) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "custom native entry must not be null");
                }
                if (custom.id() == null || custom.id().isBlank()) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "custom native entry id must not be blank");
                }
                if (custom.label() == null || custom.label().isBlank()) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY,
                            "custom native entry label must not be blank: " + custom.id());
                }
                if (!customIds.add(custom.id())) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY, "duplicate custom native entry id: " + custom.id());
                }
                final String normalizedStroke;
                try {
                    normalizedStroke = KeyStrokeCodec.display(custom.nativeStroke());
                } catch (IllegalArgumentException invalid) {
                    throw new ProfileValidationException(
                            ProfileValidationError.INVALID_ENTRY,
                            "invalid custom native stroke for " + custom.id(),
                            invalid);
                }
                validatedCustoms.add(new KeybindingStore.CustomNative(
                        custom.id(), custom.label().trim(), normalizedStroke, custom.order()));
            }
            validatedCustoms.sort(Comparator.comparingInt(KeybindingStore.CustomNative::order)
                    .thenComparing(KeybindingStore.CustomNative::id));
        }

        return new ValidatedProfile(
                Map.copyOf(validatedPluginStates),
                Map.copyOf(validatedNativeStates),
                Map.copyOf(validatedNativeOverrides),
                List.copyOf(validatedCustoms));
    }

    private void validateNoBuiltinCollisionLocked(final List<KeybindingStore.CustomNative> customs) {
        for (final KeybindingStore.CustomNative custom : customs) {
            if (catalogStrokes.containsKey(custom.id())) {
                throw new ProfileValidationException(
                        ProfileValidationError.BUILTIN_ROW_ID_CONFLICT,
                        "custom native entry id collides with built-in row: " + custom.id());
            }
        }
    }

    private List<BindingChange> computePluginChangesLocked(
            final KeybindingStore.Snapshot current, final ValidatedProfile validated) {
        final Set<String> keys = new java.util.TreeSet<>();
        keys.addAll(current.pluginStates().keySet());
        keys.addAll(validated.pluginStates().keySet());
        final List<BindingChange> changes = new ArrayList<>();
        for (final String key : keys) {
            final String cur = current.pluginStates().getOrDefault(key, "");
            final String inc = validated.pluginStates().getOrDefault(key, "");
            if (cur.equals(inc)) {
                continue;
            }
            final ChangeKind kind =
                    cur.isEmpty() ? ChangeKind.ADDED : (inc.isEmpty() ? ChangeKind.REMOVED : ChangeKind.MODIFIED);
            changes.add(new BindingChange(
                    Scope.PLUGIN,
                    KeybindingStore.encodePluginKey(key),
                    pluginDisplayLabelLocked(key),
                    kind,
                    displayEncodedState(cur),
                    displayEncodedState(inc)));
        }
        return changes;
    }

    private List<BindingChange> computeNativeChangesLocked(
            final KeybindingStore.Snapshot current, final ValidatedProfile validated) {
        final Set<String> customIds = new java.util.HashSet<>();
        for (final KeybindingStore.CustomNative custom : current.customs()) {
            customIds.add(custom.id());
        }
        for (final KeybindingStore.CustomNative custom : validated.customs()) {
            customIds.add(custom.id());
        }
        final Set<String> ids = new java.util.TreeSet<>();
        ids.addAll(current.nativeStates().keySet());
        ids.addAll(current.nativeKeyOverrides().keySet());
        ids.addAll(validated.nativeStates().keySet());
        ids.addAll(validated.nativeKeyOverrides().keySet());
        ids.removeAll(customIds);

        final List<BindingChange> changes = new ArrayList<>();
        for (final String id : ids) {
            final KeybindingTable.NativeRow existing = table.nativeRows().get(id);
            if (existing == null || existing.custom()) {
                continue;
            }
            final String curState = current.nativeStates().getOrDefault(id, "");
            final KeybindingTable.Binding incBinding = validated.nativeStates().get(id);
            final String incState = incBinding == null ? "" : encodeState(incBinding.state(), incBinding.stroke());
            final String curOverride = current.nativeKeyOverrides().getOrDefault(id, "");
            final String incOverride = validated.nativeKeyOverrides().getOrDefault(id, "");
            if (curState.equals(incState) && curOverride.equals(incOverride)) {
                continue;
            }
            final boolean curEmpty = curState.isEmpty() && curOverride.isEmpty();
            final boolean incEmpty = incState.isEmpty() && incOverride.isEmpty();
            final ChangeKind kind = curEmpty ? ChangeKind.ADDED : (incEmpty ? ChangeKind.REMOVED : ChangeKind.MODIFIED);
            final String label = existing.label().isBlank() ? id : existing.label();
            changes.add(new BindingChange(
                    Scope.NATIVE,
                    id,
                    label,
                    kind,
                    formatNativeChangeValue(curState, curOverride),
                    formatNativeChangeValue(incState, incOverride)));
        }
        return changes;
    }

    private List<BindingChange> computeCustomNativeChangesLocked(
            final KeybindingStore.Snapshot current, final ValidatedProfile validated) {
        final Map<String, KeybindingStore.CustomNative> curMap = new java.util.LinkedHashMap<>();
        for (final KeybindingStore.CustomNative custom : current.customs()) {
            curMap.put(custom.id(), custom);
        }
        final Map<String, KeybindingStore.CustomNative> incMap = new java.util.LinkedHashMap<>();
        for (final KeybindingStore.CustomNative custom : validated.customs()) {
            incMap.put(custom.id(), custom);
        }
        final Set<String> ids = new LinkedHashSet<>();
        ids.addAll(curMap.keySet());
        ids.addAll(incMap.keySet());

        final List<BindingChange> changes = new ArrayList<>();
        for (final String id : ids) {
            final KeybindingStore.CustomNative curCustom = curMap.get(id);
            final KeybindingStore.CustomNative incCustom = incMap.get(id);
            final String curState = current.nativeStates().getOrDefault(id, "");
            final KeybindingTable.Binding incBinding = validated.nativeStates().get(id);
            final String incState = incBinding == null ? "" : encodeState(incBinding.state(), incBinding.stroke());
            final String incStroke =
                    incCustom == null ? "" : validated.nativeKeyOverrides().getOrDefault(id, incCustom.nativeStroke());

            if (curCustom == null && incCustom != null) {
                changes.add(new BindingChange(
                        Scope.NATIVE,
                        id,
                        incCustom.label(),
                        ChangeKind.ADDED,
                        "",
                        formatCustomNativeValue(incStroke, incState)));
            } else if (curCustom != null && incCustom == null) {
                changes.add(new BindingChange(
                        Scope.NATIVE,
                        id,
                        curCustom.label(),
                        ChangeKind.REMOVED,
                        formatCustomNativeValue(curCustom.nativeStroke(), curState),
                        ""));
            } else if (curCustom != null) {
                final boolean changed = !curCustom.label().equals(incCustom.label())
                        || !curCustom.nativeStroke().equals(incStroke)
                        || !curState.equals(incState);
                if (changed) {
                    changes.add(new BindingChange(
                            Scope.NATIVE,
                            id,
                            incCustom.label(),
                            ChangeKind.MODIFIED,
                            formatCustomNativeValue(curCustom.nativeStroke(), curState),
                            formatCustomNativeValue(incStroke, incState)));
                }
            }
        }
        return changes;
    }

    private int simulateConflictsLocked(final ValidatedProfile validated) {
        final KeybindingTable simulation = new KeybindingTable();
        simulation.setPluginRows(table.pluginRows());
        for (final KeybindingTable.NativeRow row : table.nativeRows().values()) {
            if (!row.custom()) {
                final String baseStroke = catalogStrokes.getOrDefault(row.id(), row.nativeStroke());
                simulation.putNativeRow(new KeybindingTable.NativeRow(
                        row.id(), row.label(), baseStroke, KeybindingTable.State.UNSET, "", false, row.order()));
            }
        }
        int order = 0;
        for (final KeybindingStore.CustomNative custom : validated.customs()) {
            simulation.putNativeRow(new KeybindingTable.NativeRow(
                    custom.id(),
                    custom.label(),
                    custom.nativeStroke(),
                    KeybindingTable.State.UNSET,
                    "",
                    true,
                    order++));
        }
        validated.nativeKeyOverrides().forEach((id, stroke) -> {
            if (simulation.nativeRows().containsKey(id)) {
                simulation.setNativeStroke(id, stroke);
            }
        });
        validated.nativeStates().forEach((id, binding) -> {
            if (simulation.nativeRows().containsKey(id)) {
                simulation.setNativeBinding(id, binding.state(), binding.stroke());
            }
        });
        simulation.restorePluginBindings(validated.pluginStates());
        return simulation.view().conflicted().size();
    }

    private String pluginDisplayLabelLocked(final String key) {
        final KeybindingTable.PluginRow row = table.pluginRows().get(key);
        if (row != null) {
            final String label = row.label().isBlank() ? row.actionId() : row.label();
            if (!row.owner().isBlank() && !row.owner().equals(label)) {
                return row.owner() + ": " + label;
            }
            return label;
        }
        return KeybindingStore.encodePluginKey(key);
    }

    private static String displayEncodedState(final String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return "";
        }
        if (encoded.startsWith("BOUND:")) {
            return encoded.substring("BOUND:".length());
        }
        return encoded;
    }

    private static String formatNativeChangeValue(final String encodedState, final String strokeOverride) {
        final String stateText = displayEncodedState(encodedState);
        if (strokeOverride == null || strokeOverride.isBlank()) {
            return stateText;
        }
        if (stateText.isEmpty()) {
            return strokeOverride;
        }
        return stateText + " (" + strokeOverride + ")";
    }

    private static String formatCustomNativeValue(final String nativeStroke, final String encodedState) {
        final String stateText = displayEncodedState(encodedState);
        if (stateText.isEmpty()) {
            return nativeStroke;
        }
        return stateText + " -> " + nativeStroke;
    }

    private void resetAllLocked() {
        for (final Map.Entry<String, String> entry : catalogStrokes.entrySet()) {
            final KeybindingTable.NativeRow existing = table.nativeRows().get(entry.getKey());
            if (existing != null
                    && !existing.custom()
                    && !existing.nativeStroke().equals(entry.getValue())) {
                table.setNativeStroke(entry.getKey(), entry.getValue());
            }
        }
        nativeOverrides.clear();
        table.resetAll();
    }

    @Override
    public Registration suspendInterception() {
        suspensions.incrementAndGet();
        final AtomicBoolean released = new AtomicBoolean();
        return () -> {
            if (released.compareAndSet(false, true)) {
                suspensions.decrementAndGet();
            }
        };
    }

    @Override
    public Registration listen(final Runnable listener) {
        return changeListeners.add(listener, closed::get);
    }

    private void persistAndNotify() {
        persist();
        notifyListeners();
    }

    private void notifyListeners() {
        changeListeners.notifyAll(closed::get, diagnostic);
    }

    // ------------------------------------------------------------------ dispatch

    /**
     * The {@link java.awt.KeyEventDispatcher} body, running on the host EDT before any
     * component or menu accelerator sees the event.
     */
    private boolean dispatchKeyEvent(final KeyEvent event) {
        if (closed.get() || suspensions.get() > 0 || Boolean.TRUE.equals(translating.get())) {
            return false;
        }
        // Menu bars may be built after install(); retry the catalog on keystrokes until the
        // host exposes accelerators. Runs on the EDT so the scan sees live components.
        if (catalogPending.get()) {
            rescanNative();
        }
        final KeybindingTable.DispatchView view = table.view();
        if (event.getID() == KeyEvent.KEY_TYPED) {
            return !textEditing() && view.swallowedTyped().contains(event.getKeyChar());
        }
        if (event.getID() != KeyEvent.KEY_PRESSED && event.getID() != KeyEvent.KEY_RELEASED) {
            return false;
        }
        final KeyStroke stroke = KeyStrokeCodec.normalize(KeyStroke.getKeyStrokeForEvent(event));
        final KeybindingTable.PluginRow plugin = view.pluginByStroke().get(stroke);
        if (plugin != null) {
            if (KeyStrokeCodec.isPlain(stroke) && textEditing()) {
                return false;
            }
            if (event.getID() == KeyEvent.KEY_PRESSED) {
                invoke(plugin);
            }
            return true;
        }
        final KeybindingTable.NativeRow nativeRow = view.nativeByStroke().get(stroke);
        if (nativeRow != null) {
            if (KeyStrokeCodec.isPlain(stroke) && textEditing()) {
                return false;
            }
            translate(event, KeyStrokeCodec.parse(nativeRow.nativeStroke()));
            return true;
        }
        if (view.suppressed().contains(stroke)) {
            return !KeyStrokeCodec.isPlain(stroke) || !textEditing();
        }
        return false;
    }

    private void invoke(final KeybindingTable.PluginRow row) {
        try {
            actionRouter.invoke(row.pluginId(), row.actionId());
        } catch (RuntimeException failure) {
            diagnostic.accept("keybindings: action invoke failed for " + row.pluginId() + "/" + row.actionId() + ": "
                    + failure.getMessage());
        }
    }

    /**
     * Consumes the bound event and redispatches a synthesized event carrying the native
     * keystroke to the same focus owner, so the host handles its original shortcut. The
     * re-entrancy flag lets the synthesized event pass this dispatcher untouched.
     */
    private void translate(final KeyEvent event, final KeyStroke target) {
        final Component source = event.getSource() instanceof Component component
                ? component
                : KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (source == null) {
            return;
        }
        final KeyEvent translated = new KeyEvent(
                source,
                event.getID(),
                event.getWhen(),
                target.getModifiers(),
                target.getKeyCode(),
                KeyStrokeCodec.keyCharFor(target),
                KeyEvent.KEY_LOCATION_STANDARD);
        translating.set(Boolean.TRUE);
        try {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(source, translated);
        } finally {
            translating.set(Boolean.FALSE);
        }
    }

    /** Whether the current focus owner is an editable text component. */
    private static boolean textEditing() {
        final Component focus =
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (focus instanceof JTextComponent text) {
            return text.isEditable();
        }
        return focus instanceof java.awt.TextComponent text && text.isEditable();
    }

    // ------------------------------------------------------------------ internals

    /**
     * Re-enumerates the host's menu accelerators and merges them into the native row set.
     * Runs on every {@link #snapshot()} so the window always mirrors the running host, and
     * on key events while {@link #catalogPending} is set to recover from menus built after
     * {@link #install()}. Catalog rows are authoritative for {@code nativeStroke}; existing
     * rows keep their binding state, and rows absent from the latest scan stay put so
     * bindings for momentarily-hidden commands are not dropped.
     */
    private void rescanNative() {
        final List<KeybindingTable.NativeRow> catalog = scanNativeCatalog();
        final boolean changed;
        synchronized (lock) {
            changed = mergeNativeRows(catalog);
        }
        if (changed) notifyListeners();
    }

    /**
     * Runs the catalog supplier on the EDT (menu components are Swing objects). Scan failures
     * degrade to an empty result plus a diagnostic; an empty catalog leaves
     * {@link #catalogPending} set so the next event retries.
     */
    private List<KeybindingTable.NativeRow> scanNativeCatalog() {
        if (closed.get()) {
            return List.of();
        }
        try {
            return EdtDispatch.call("keybinding native catalog scan", () -> nativeCatalog.get());
        } catch (RuntimeException failure) {
            diagnostic.accept("keybindings: native catalog scan failed: " + failure.getMessage());
            return List.of();
        }
    }

    /** Merges a scanned catalog under {@link #lock}; empty scans arm the pending retry flag. */
    private boolean mergeNativeRows(final List<KeybindingTable.NativeRow> catalog) {
        if (catalog.isEmpty()) {
            catalogPending.set(true);
            return false;
        }
        catalogPending.set(false);
        return NativeShortcutCatalog.mergeRows(table, catalog, catalogStrokes, nativeOverrides);
    }

    /**
     * Router change callback — runs inline on the registering/unregistering thread (plugin
     * load, never the EDT hot path). Rebuilds the row table under the service lock so the
     * next dispatched key event sees the new action set immediately.
     */
    private void registriesChanged() {
        if (closed.get()) {
            return;
        }
        final PluginScan scan = scanPluginRows();
        synchronized (lock) {
            applyScan(scan);
        }
        notifyListeners();
    }

    /** Plugin rows plus the runtime registries seen during enumeration. */
    private record PluginScan(
            Map<String, KeybindingTable.PluginRow> rows, java.util.Set<RuntimeActionRegistry> registries) {}

    /**
     * Enumerates registered plugin actions without holding {@link #lock}: router and registry
     * snapshots are concurrent structures, and resolving owner names may reach the plugin
     * catalog — all of which must stay outside the mutation lock. Each live runtime registry
     * gets the per-action listener attached (under a brief lock) before its snapshot is read,
     * so a registration racing the enumeration is redelivered through
     * {@link #registriesChanged()} instead of slipping through unobserved.
     */
    private PluginScan scanPluginRows() {
        final Map<String, KeybindingTable.PluginRow> rows = new TreeMap<>();
        final java.util.Set<RuntimeActionRegistry> live = new java.util.HashSet<>();
        actionRouter.snapshot().forEach((pluginId, registries) -> {
            if (registries.isEmpty()) {
                return;
            }
            final ActionRegistry registry = registries.get(registries.size() - 1);
            if (!(registry instanceof RuntimeActionRegistry runtime)) {
                return;
            }
            live.add(runtime);
            synchronized (lock) {
                actionListeners.computeIfAbsent(runtime, target -> target.listen(this::registriesChanged));
            }
            runtime.snapshot().forEach((actionId, action) -> {
                final String key = KeybindingTable.pluginRowKey(pluginId, actionId);
                rows.put(
                        key,
                        new KeybindingTable.PluginRow(
                                key,
                                pluginId,
                                actionId,
                                pluginNames.apply(pluginId),
                                action.label(),
                                declaredStroke(action)));
            });
        });
        return new PluginScan(rows, live);
    }

    /** Applies an enumeration under {@link #lock}: drops stale listeners, replaces the rows. */
    private void applyScan(final PluginScan scan) {
        final java.util.Iterator<Map.Entry<RuntimeActionRegistry, Registration>> entries =
                actionListeners.entrySet().iterator();
        while (entries.hasNext()) {
            final Map.Entry<RuntimeActionRegistry, Registration> entry = entries.next();
            if (!scan.registries().contains(entry.getKey())) {
                entry.getValue().close();
                entries.remove();
            }
        }
        table.setPluginRows(scan.rows());
    }

    private String declaredStroke(final ActionRegistry.Action action) {
        try {
            return action.defaultShortcut().map(KeyStrokeCodec::display).orElse("");
        } catch (RuntimeException invalid) {
            diagnostic.accept("keybindings: invalid declared default shortcut on action " + action.id());
            return "";
        }
    }

    /**
     * Writes the current state. Serialized on its own monitor so the last writer always
     * persists the newest complete snapshot; the write itself runs without the mutation
     * lock so a slow disk cannot stall binding changes.
     */
    private final Object persistLock = new Object();

    private void persist() {
        synchronized (persistLock) {
            final KeybindingStore.Snapshot snap;
            synchronized (lock) {
                snap = currentSnapshot();
            }
            try {
                store.save(snap);
            } catch (IOException failure) {
                diagnostic.accept("keybindings: persistence failed: " + failure.getMessage());
            }
        }
    }

    /**
     * Returns the current user keybinding deltas suitable for portable profile export.
     *
     * @return immutable keybinding delta snapshot
     */
    public KeybindingStore.Snapshot exportDeltaSnapshot() {
        synchronized (lock) {
            return currentSnapshot();
        }
    }

    /**
     * Atomically persists {@code snapshot} via {@link KeybindingStore#save} and reloads the
     * in-memory keybinding table so imported overrides take effect immediately.
     *
     * @param snapshot validated keybinding delta snapshot to persist
     * @throws IOException when writing the store file fails
     */
    public void importDeltaSnapshot(final KeybindingStore.Snapshot snapshot) throws IOException {
        Objects.requireNonNull(snapshot, "snapshot");
        synchronized (persistLock) {
            store.save(snapshot);
        }
        load();
    }

    private KeybindingStore.Snapshot currentSnapshot() {
        final Map<String, String> pluginStates = new TreeMap<>(table.pluginBindingStates());
        final Map<String, String> nativeStates = new TreeMap<>();
        final Map<String, String> nativeKeys = new TreeMap<>();
        final List<KeybindingStore.CustomNative> customs = new ArrayList<>();
        for (KeybindingTable.NativeRow row : table.nativeRows().values()) {
            if (row.state() != KeybindingTable.State.UNSET) {
                nativeStates.put(row.id(), encodeState(row.state(), row.boundStroke()));
            }
            if (row.custom()) {
                customs.add(new KeybindingStore.CustomNative(row.id(), row.label(), row.nativeStroke(), row.order()));
            } else if (!row.nativeStroke().equals(catalogStrokes.get(row.id()))) {
                // Persisted only when a row's forward target diverges from what the host
                // itself reported (e.g. a setNativeStroke override or a stale catalog).
                nativeKeys.put(row.id(), row.nativeStroke());
            }
        }
        return new KeybindingStore.Snapshot(
                Map.copyOf(pluginStates), Map.copyOf(nativeStates), Map.copyOf(nativeKeys), customs, List.of());
    }

    private static String encodeState(final KeybindingTable.State state, final String stroke) {
        return switch (state) {
            case BOUND -> "BOUND:" + stroke;
            case DISABLED -> "DISABLED";
            case UNSET -> "";
        };
    }

    private String nextCustomId() {
        int index = 1;
        while (table.nativeRows().containsKey("custom." + index)) {
            index++;
        }
        return "custom." + index;
    }

    private static boolean isPluginRow(final String rowId) {
        return rowId.startsWith("plugin:");
    }

    private record ValidatedProfile(
            Map<String, String> pluginStates,
            Map<String, KeybindingTable.Binding> nativeStates,
            Map<String, String> nativeKeyOverrides,
            List<KeybindingStore.CustomNative> customs) {}

    private record ProfileDocument(
            Integer version,
            Map<String, String> pluginStates,
            Map<String, String> nativeStates,
            Map<String, String> nativeKeyOverrides,
            List<ProfileCustomNative> customs) {}

    private record ProfileCustomNative(String id, String label, String nativeStroke, int order) {}
}
