package dev.turboism.test.ui;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.ui.BoundingBoxOverlayButton;
import dev.turboism.sdk.ui.ChoiceDialogRequest;
import dev.turboism.sdk.ui.ChoiceDialogResultListener;
import dev.turboism.sdk.ui.CollapsibleSectionContribution;
import dev.turboism.sdk.ui.ColorPickerResultListener;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.FormDialogRequest;
import dev.turboism.sdk.ui.FormDialogResultListener;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import dev.turboism.sdk.ui.ViewportSnapshot;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextSourceSnapshot;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Recording test fake for {@link UiHostCapabilityService}.
 */
public class RecordingUiHost implements UiHostCapabilityService {

    /**
     * Captured invocation of {@link #openColorPicker(String, String, String, ColorPickerResultListener)}.
     *
     * @param id color picker request identifier
     * @param title dialog title
     * @param initialColorHex initial color hex string, or {@code null}
     */
    public record ColorPickerCall(String id, String title, String initialColorHex) {
        /**
         * Validates required color picker call arguments.
         *
         * @param id color picker request identifier
         * @param title dialog title
         * @param initialColorHex initial color hex string, or {@code null}
         */
        public ColorPickerCall {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
        }

        /**
         * Returns the initial color hex value supplied to the color picker.
         *
         * @return initial color hex string, or {@code null}
         */
        public String initial() {
            return initialColorHex;
        }
    }

    /** Recorded status notifications. */
    public final List<StatusNotification> notifications = new CopyOnWriteArrayList<>();

    /** Recorded dialog and confirmation requests. */
    public final List<DialogRequest> dialogs = new CopyOnWriteArrayList<>();

    /** Active embedded panel contributions. */
    public final List<EmbeddedPanelContribution> embeddedPanels = new CopyOnWriteArrayList<>();

    /** Alias for {@link #embeddedPanels}. */
    public final List<EmbeddedPanelContribution> panels = embeddedPanels;

    /** Active collapsible section contributions. */
    public final List<CollapsibleSectionContribution> collapsibleSections = new CopyOnWriteArrayList<>();

    /** Alias for {@link #collapsibleSections}. */
    public final List<CollapsibleSectionContribution> sections = collapsibleSections;

    /** Recorded color picker invocations. */
    public final List<ColorPickerCall> colorPickers = new CopyOnWriteArrayList<>();

    /** Recorded color picker result listeners in invocation order. */
    public final List<ColorPickerResultListener> colorPickerListeners = new CopyOnWriteArrayList<>();

    /** Active overlay contributions. */
    public final List<OverlayContribution> overlays = new CopyOnWriteArrayList<>();

    /** Active bounding box overlay button contributions. */
    public final List<BoundingBoxOverlayButton> boundingBoxButtons = new CopyOnWriteArrayList<>();

    /** Active context menu contributions. */
    public final List<ContextMenuRegistry.ContextMenuContribution> contextMenuContributions =
            new CopyOnWriteArrayList<>();

    /** Active main toolbar contributions. */
    public final List<MainToolbarRegistry.MainToolbarContribution> mainToolbarContributions =
            new CopyOnWriteArrayList<>();

    /** Active palette toolbar contributions. */
    public final List<PaletteToolbarRegistry.PaletteToolbarContribution> paletteToolbarContributions =
            new CopyOnWriteArrayList<>();

    /** Active vertical toolbar contributions. */
    public final List<VerticalToolbarContribution> verticalToolbarContributions = new CopyOnWriteArrayList<>();

    /** Active horizontal toolbar contributions. */
    public final List<HorizontalToolbarContribution> horizontalToolbarContributions = new CopyOnWriteArrayList<>();

    /** Recorded embedded panel activation requests. */
    public final List<EmbeddedPanelId> activatedPanels = new CopyOnWriteArrayList<>();

    /** Recorded floating embedded panel activation requests. */
    public final List<EmbeddedPanelId> floatingActivatedPanels = new CopyOnWriteArrayList<>();

    /** Recorded directory open requests. */
    public final List<StoragePath> openedDirectories = new CopyOnWriteArrayList<>();

    /** Recorded file chooser requests. */
    public final List<FileChooserRequest> fileRequests = new CopyOnWriteArrayList<>();

    /** Recorded embedded panel registrations. */
    public final List<Registration> registrations = new CopyOnWriteArrayList<>();

    /**
     * Configured response returned by {@link #requestFile(FileChooserRequest)} and
     * {@link #choose(ChoiceDialogRequest)}.
     */
    public volatile Optional<String> chosenFile = Optional.empty();

    /** Configured boolean response returned by {@link #confirmDialog(DialogRequest)}. */
    public volatile boolean confirmResult = true;

    /** Optional exception thrown by {@link #confirmDialog(DialogRequest)} when non-null. */
    public volatile RuntimeException confirmFailure;

    private volatile DialogRequest lastConfirmRequest;
    private volatile FileChooserRequest lastFileChooserRequest;
    private volatile ChoiceDialogRequest lastChoiceRequest;
    private volatile ChoiceDialogResultListener lastChoiceListener;
    private volatile FormDialogRequest lastFormRequest;
    private volatile FormDialogResultListener lastFormListener;
    private volatile ContextSourceSnapshot contextSource;
    private volatile ViewportSnapshot viewport;
    private volatile UiHostColorMode colorMode = UiHostColorMode.LIGHT;
    private volatile Locale locale = Locale.getDefault();

    /** Creates a recording UI host with empty file selection and affirmative confirmations. */
    public RecordingUiHost() {}

    /**
     * Creates a recording UI host with a preconfigured chosen file result.
     *
     * @param chosenFile file path returned by file and choice dialogs
     */
    public RecordingUiHost(final Optional<String> chosenFile) {
        this(chosenFile, true);
    }

    /**
     * Creates a recording UI host with preconfigured file selection and confirmation results.
     *
     * @param chosenFile file path returned by file and choice dialogs
     * @param confirmResult result returned by confirmation dialogs
     */
    public RecordingUiHost(final Optional<String> chosenFile, final boolean confirmResult) {
        this.chosenFile = Objects.requireNonNull(chosenFile, "chosenFile");
        this.confirmResult = confirmResult;
    }

    /**
     * Returns an immutable snapshot of recorded status notifications.
     *
     * @return recorded status notifications
     */
    public List<StatusNotification> notifications() {
        return List.copyOf(notifications);
    }

    /**
     * Returns the most recently recorded status notification, if any.
     *
     * @return optional last status notification
     */
    public Optional<StatusNotification> lastNotification() {
        return notifications.isEmpty() ? Optional.empty() : Optional.of(notifications.get(notifications.size() - 1));
    }

    /**
     * Returns an immutable snapshot of recorded dialog requests.
     *
     * @return recorded dialog requests
     */
    public List<DialogRequest> dialogs() {
        return List.copyOf(dialogs);
    }

    /**
     * Returns the most recent confirmation dialog request.
     *
     * @return last confirmation dialog request, or {@code null}
     */
    public DialogRequest lastConfirmRequest() {
        return lastConfirmRequest;
    }

    /**
     * Configures the boolean result returned by {@link #confirmDialog(DialogRequest)}.
     *
     * @param confirmResult confirmation result to return
     */
    public void setConfirmResult(final boolean confirmResult) {
        this.confirmResult = confirmResult;
    }

    /**
     * Configures a runtime exception to throw from {@link #confirmDialog(DialogRequest)}.
     *
     * @param confirmFailure exception to throw, or {@code null} to clear
     */
    public void setConfirmFailure(final RuntimeException confirmFailure) {
        this.confirmFailure = confirmFailure;
    }

    /**
     * Configures the chosen file path returned by file and choice dialogs.
     *
     * @param chosenFile chosen file path, or {@code null} for empty
     */
    public void setChosenFile(final String chosenFile) {
        this.chosenFile = Optional.ofNullable(chosenFile);
    }

    /**
     * Configures the optional chosen file path returned by file and choice dialogs.
     *
     * @param chosenFile optional chosen file path
     */
    public void setChosenFile(final Optional<String> chosenFile) {
        this.chosenFile = Objects.requireNonNull(chosenFile, "chosenFile");
    }

    /**
     * Returns the configured chosen file result.
     *
     * @return optional chosen file path
     */
    public Optional<String> chosenFile() {
        return chosenFile;
    }

    /**
     * Returns an immutable snapshot of recorded file chooser requests.
     *
     * @return recorded file chooser requests
     */
    public List<FileChooserRequest> fileRequests() {
        return List.copyOf(fileRequests);
    }

    /**
     * Returns an immutable snapshot of recorded embedded panel registrations.
     *
     * @return recorded registrations
     */
    public List<Registration> registrations() {
        return List.copyOf(registrations);
    }

    /**
     * Returns the most recent file chooser request.
     *
     * @return last file chooser request, or {@code null}
     */
    public FileChooserRequest lastFileChooserRequest() {
        return lastFileChooserRequest;
    }

    /**
     * Returns the most recent choice dialog request.
     *
     * @return last choice dialog request, or {@code null}
     */
    public ChoiceDialogRequest lastChoiceRequest() {
        return lastChoiceRequest;
    }

    /**
     * Returns the most recent choice dialog result listener.
     *
     * @return last choice dialog listener, or {@code null}
     */
    public ChoiceDialogResultListener lastChoiceListener() {
        return lastChoiceListener;
    }

    /**
     * Returns the most recent form dialog request.
     *
     * @return last form dialog request, or {@code null}
     */
    public FormDialogRequest lastFormRequest() {
        return lastFormRequest;
    }

    /**
     * Returns the most recent form dialog result listener.
     *
     * @return last form dialog listener, or {@code null}
     */
    public FormDialogResultListener lastFormListener() {
        return lastFormListener;
    }

    /**
     * Returns an immutable snapshot of recorded color picker calls.
     *
     * @return recorded color picker calls
     */
    public List<ColorPickerCall> colorPickers() {
        return List.copyOf(colorPickers);
    }

    /**
     * Completes a recorded color picker listener with an accepted hex color.
     *
     * @param index zero-based index of the recorded color picker call
     * @param hex accepted color hex string
     */
    public void acceptColorPicker(final int index, final String hex) {
        colorPickerListeners.get(index).onResult(true, hex);
    }

    /**
     * Completes a recorded color picker listener as cancelled.
     *
     * @param index zero-based index of the recorded color picker call
     */
    public void cancelColorPicker(final int index) {
        colorPickerListeners.get(index).onResult(false, null);
    }

    /**
     * Returns an immutable snapshot of active embedded panel contributions.
     *
     * @return active embedded panels
     */
    public List<EmbeddedPanelContribution> embeddedPanels() {
        return List.copyOf(embeddedPanels);
    }

    /**
     * Alias for {@link #embeddedPanels()}.
     *
     * @return active embedded panels
     */
    public List<EmbeddedPanelContribution> panels() {
        return embeddedPanels();
    }

    /**
     * Returns an immutable snapshot of active collapsible section contributions.
     *
     * @return active collapsible sections
     */
    public List<CollapsibleSectionContribution> collapsibleSections() {
        return List.copyOf(collapsibleSections);
    }

    /**
     * Alias for {@link #collapsibleSections()}.
     *
     * @return active collapsible sections
     */
    public List<CollapsibleSectionContribution> sections() {
        return collapsibleSections();
    }

    /**
     * Returns an immutable snapshot of active vertical toolbar contributions.
     *
     * @return active vertical toolbars
     */
    public List<VerticalToolbarContribution> verticalToolbars() {
        return List.copyOf(verticalToolbarContributions);
    }

    /**
     * Returns an immutable snapshot of active horizontal toolbar contributions.
     *
     * @return active horizontal toolbars
     */
    public List<HorizontalToolbarContribution> horizontalToolbars() {
        return List.copyOf(horizontalToolbarContributions);
    }

    /**
     * Returns an immutable snapshot of activated embedded panel identifiers.
     *
     * @return activated panel identifiers
     */
    public List<EmbeddedPanelId> activatedPanels() {
        return List.copyOf(activatedPanels);
    }

    /**
     * Returns the raw string identifiers of panels activated in floating mode.
     *
     * @return floating panel activation identifier strings
     */
    public List<String> floatingActivations() {
        return floatingActivatedPanels.stream().map(EmbeddedPanelId::value).toList();
    }

    /**
     * Returns an immutable snapshot of opened directory storage paths.
     *
     * @return opened directories
     */
    public List<StoragePath> openedDirectories() {
        return List.copyOf(openedDirectories);
    }

    /**
     * Returns an immutable snapshot of active overlay contributions.
     *
     * @return active overlays
     */
    public List<OverlayContribution> overlays() {
        return List.copyOf(overlays);
    }

    /**
     * Returns an immutable snapshot of active bounding box overlay button contributions.
     *
     * @return active bounding box buttons
     */
    public List<BoundingBoxOverlayButton> boundingBoxButtons() {
        return List.copyOf(boundingBoxButtons);
    }

    /**
     * Returns an immutable snapshot of active context menu contributions.
     *
     * @return active context menu contributions
     */
    public List<ContextMenuRegistry.ContextMenuContribution> contextMenuContributions() {
        return List.copyOf(contextMenuContributions);
    }

    /**
     * Returns an immutable snapshot of active main toolbar contributions.
     *
     * @return active main toolbar contributions
     */
    public List<MainToolbarRegistry.MainToolbarContribution> mainToolbarContributions() {
        return List.copyOf(mainToolbarContributions);
    }

    /**
     * Returns an immutable snapshot of active palette toolbar contributions.
     *
     * @return active palette toolbar contributions
     */
    public List<PaletteToolbarRegistry.PaletteToolbarContribution> paletteToolbarContributions() {
        return List.copyOf(paletteToolbarContributions);
    }

    /**
     * Overrides the context source snapshot reported by {@link #contextSource()}.
     *
     * @param contextSource context source snapshot, or {@code null} to revert to default
     */
    public void setContextSource(final ContextSourceSnapshot contextSource) {
        this.contextSource = contextSource;
    }

    /**
     * Overrides the viewport snapshot reported by {@link #viewport()}.
     *
     * @param viewport viewport snapshot, or {@code null} to revert to default
     */
    public void setViewport(final ViewportSnapshot viewport) {
        this.viewport = viewport;
    }

    /**
     * Overrides the color mode reported by {@link #currentColorMode()}.
     *
     * @param colorMode host color mode
     */
    public void setColorMode(final UiHostColorMode colorMode) {
        this.colorMode = Objects.requireNonNull(colorMode, "colorMode");
    }

    /**
     * Overrides the locale reported by {@link #hostLocale()}.
     *
     * @param locale host locale
     */
    public void setHostLocale(final Locale locale) {
        this.locale = Objects.requireNonNull(locale, "locale");
    }

    @Override
    public Registration contributeOverlay(final OverlayContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        overlays.add(contribution);
        return () -> overlays.remove(contribution);
    }

    @Override
    public Registration contributeBoundingBoxOverlayButton(final BoundingBoxOverlayButton contribution) {
        Objects.requireNonNull(contribution, "contribution");
        boundingBoxButtons.add(contribution);
        return () -> boundingBoxButtons.remove(contribution);
    }

    @Override
    public ContextSourceSnapshot contextSource() {
        if (contextSource != null) {
            return contextSource;
        }
        return new ContextSourceSnapshot(
                "ctx-1", "workspace", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    @Override
    public ViewportSnapshot viewport() {
        if (viewport != null) {
            return viewport;
        }
        return new ViewportSnapshot("viewport-1", 1920, 1080, 1.0);
    }

    @Override
    public Registration openDialog(final DialogRequest request) {
        Objects.requireNonNull(request, "request");
        dialogs.add(request);
        return () -> dialogs.remove(request);
    }

    @Override
    public boolean confirmDialog(final DialogRequest request) {
        Objects.requireNonNull(request, "request");
        dialogs.add(request);
        lastConfirmRequest = request;
        if (confirmFailure != null) {
            throw confirmFailure;
        }
        return confirmResult;
    }

    @Override
    public void openChoiceDialog(final ChoiceDialogRequest request, final ChoiceDialogResultListener listener) {
        this.lastChoiceRequest = Objects.requireNonNull(request, "request");
        this.lastChoiceListener = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public Optional<String> choose(final ChoiceDialogRequest request) {
        this.lastChoiceRequest = Objects.requireNonNull(request, "request");
        return chosenFile;
    }

    @Override
    public Registration contributeEmbeddedPanel(final EmbeddedPanelContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        embeddedPanels.removeIf(existing -> existing.id().equals(contribution.id()));
        embeddedPanels.add(contribution);
        final Registration registration =
                () -> embeddedPanels.removeIf(existing -> existing.id().equals(contribution.id()));
        registrations.add(registration);
        return registration;
    }

    @Override
    public void activateEmbeddedPanel(final EmbeddedPanelId panelId) {
        Objects.requireNonNull(panelId, "panelId");
        activatedPanels.add(panelId);
    }

    @Override
    public void activateEmbeddedPanelFloating(final EmbeddedPanelId panelId) {
        Objects.requireNonNull(panelId, "panelId");
        floatingActivatedPanels.add(panelId);
        activateEmbeddedPanel(panelId);
    }

    @Override
    public Registration contributeCollapsibleSection(final CollapsibleSectionContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        collapsibleSections.add(contribution);
        return () -> collapsibleSections.remove(contribution);
    }

    @Override
    public Optional<String> requestFile(final FileChooserRequest request) {
        this.lastFileChooserRequest = Objects.requireNonNull(request, "request");
        fileRequests.add(request);
        return chosenFile;
    }

    @Override
    public UiHostColorMode currentColorMode() {
        return colorMode;
    }

    @Override
    public Locale hostLocale() {
        return locale;
    }

    @Override
    public void openDirectory(final StoragePath directory) {
        Objects.requireNonNull(directory, "directory");
        openedDirectories.add(directory);
    }

    @Override
    public void openFormDialog(final FormDialogRequest request, final FormDialogResultListener listener) {
        this.lastFormRequest = Objects.requireNonNull(request, "request");
        this.lastFormListener = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public void openColorPicker(
            final String id,
            final String title,
            final String initialColorHex,
            final ColorPickerResultListener listener) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(listener, "listener");
        colorPickers.add(new ColorPickerCall(id, title, initialColorHex));
        colorPickerListeners.add(listener);
    }

    @Override
    public Registration notifyStatus(final StatusNotification notification) {
        Objects.requireNonNull(notification, "notification");
        notifications.add(notification);
        return () -> notifications.remove(notification);
    }

    @Override
    public Registration contributeContextMenu(final ContextMenuRegistry.ContextMenuContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        contextMenuContributions.add(contribution);
        return () -> contextMenuContributions.remove(contribution);
    }

    @Override
    public Registration contributeMainToolbar(final MainToolbarRegistry.MainToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        mainToolbarContributions.add(contribution);
        return () -> mainToolbarContributions.remove(contribution);
    }

    @Override
    public Registration contributePaletteToolbar(final PaletteToolbarRegistry.PaletteToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        paletteToolbarContributions.add(contribution);
        return () -> paletteToolbarContributions.remove(contribution);
    }

    @Override
    public Registration contributeVerticalToolbar(final VerticalToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        verticalToolbarContributions.add(contribution);
        return () -> verticalToolbarContributions.remove(contribution);
    }

    @Override
    public Registration contributeHorizontalToolbar(final HorizontalToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        horizontalToolbarContributions.add(contribution);
        return () -> horizontalToolbarContributions.remove(contribution);
    }

    @Override
    public Registration contributePaletteFilter(final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        return () -> {};
    }
}
