package dev.turboism.plugin.psdclipmaskimport.ui;

import dev.turboism.plugin.psd.PsdSources;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskImportProgress;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlan;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlanner;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.*;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;

/** Keeps file reads on the import worker and source selection on the event thread. */
public final class PsdSourceDialog {
    private static final String TITLE = "psd.clip-mask-import.sources";
    private static final String ADD = "psd.clip-mask-import.sources.add";
    private static final String CANCEL = "psd.clip-mask-import.sources.cancel";
    private static final String CONFIRM = "psd.clip-mask-import.sources.confirm";
    private static final String EMPTY_SOURCES = "psd.clip-mask-import.sources.empty";
    private static final String ERROR_DENIED = "psd.clip-mask-import.sources.error.denied";
    private static final String ERROR_READ = "psd.clip-mask-import.sources.error.read";
    private static final String ERROR_UNAVAILABLE = "psd.clip-mask-import.sources.error.unavailable";
    private static final String RELATIONSHIP = "psd.clip-mask-import.sources.relationship";
    private static final String SUMMARY = "psd.clip-mask-import.sources.summary";
    private static final String EMPTY = "psd.clip-mask-import.no-write.none";
    private static final String HEADER = "%s  %s  (%d/%d)";
    private static final String COLLAPSED = "▶", EXPANDED = "▼";
    private static final String COUNT = "%s (%d/%d)";
    private static final String CANCEL_ACTION = "cancel-psd-sources";
    private static final int VIEW_WIDTH = 760, VIEW_HEIGHT = 420, GAP = 8, SCROLL_STEP = 40;
    private static final String CHECK_STATE = "JButton.selectedState", PARTIAL = "indeterminate";

    /** User action selected in the PSD source dialog. */
    public enum Choice {
        /** Dismiss the dialog without importing. */
        CLOSE,
        /** Confirm the selected relationships and proceed with import. */
        CONFIRM,
        /** Add an external PSD file to the source list. */
        ADD
    }

    /** Factory creating modal dialogs for the source picker view. */
    @FunctionalInterface
    public interface DialogFactory {
        /**
         * Creates a Swing dialog.
         *
         * @param owner parent window
         * @param title dialog title
         * @param modal whether the dialog is modal
         * @return newly created dialog
         */
        JDialog create(Window owner, String title, boolean modal);
    }

    /** Strategy for presenting a {@link View} and returning the user's {@link Choice}. */
    @FunctionalInterface
    public interface Prompt {
        /**
         * Displays the view and blocks until the user chooses an action.
         *
         * @param view dialog view to present
         * @param externalCount number of external PSD files currently attached
         * @return chosen action, or {@code null} when canceled
         */
        Choice show(View view, int externalCount);
    }

    /**
     * Confirmed PSD source selection returned by {@link #choose}.
     *
     * @param sources chosen internal and external PSD sources
     * @param plan previewed clip-mask plan
     * @param included included source layer references
     */
    public record Selection(PsdSources sources, PsdClipMaskPlan plan, Set<PsdClipMaskPlan.SourceRef> included) {}

    private PsdSourceDialog() {}

    /**
     * Prompts the user on the EDT to choose PSD sources and relationships to import.
     *
     * @param context plugin context
     * @param model active Cubism model
     * @param planner clip-mask planner
     * @param progress progress surface for file loading
     * @return confirmed selection, or {@code null} when canceled
     */
    public static Selection choose(
            PluginContext context, CubismModel model, PsdClipMaskPlanner planner, PsdClipMaskImportProgress progress) {
        return choose(context, model, planner, progress, PsdSourceDialog::showOnEdt);
    }

    /**
     * Prompts the user via a custom {@link Prompt} to choose PSD sources and relationships to import.
     *
     * @param context plugin context
     * @param model active Cubism model
     * @param planner clip-mask planner
     * @param progress progress surface for file loading
     * @param prompt prompt implementation
     * @return confirmed selection, or {@code null} when canceled
     */
    public static Selection choose(
            PluginContext context,
            CubismModel model,
            PsdClipMaskPlanner planner,
            PsdClipMaskImportProgress progress,
            Prompt prompt) {
        var internal = model.psdDocuments();
        var external = new ArrayList<PsdClipMaskDocumentSnapshot>();
        var expanded = new HashSet<String>();
        var internalIds = new LinkedHashSet<String>();
        internal.forEach(doc -> internalIds.add(doc.documentId()));
        var excluded = new HashSet<PsdClipMaskPlan.SourceRef>();
        var i18n = context.localization();
        String errorMessage = null;
        while (!progress.cancellationRequested()) {
            final List<Drawable> drawables;
            final List<PsdClipMaskDocumentSnapshot> all;
            final PsdClipMaskPlanner.ModelState state;
            try (CubismModel.ReadScope ignored = model.openReadScope()) {
                drawables = model.drawables().all();
                all = new PsdSources(internalIds, external).resolve(internal, drawables);
                state = PsdClipMaskPlanner.snapshot(all, drawables);
            }
            var view = new View(
                    i18n,
                    all,
                    excluded,
                    expanded,
                    planner,
                    state,
                    new PsdThumbnails(drawables),
                    errorMessage,
                    TurboismWindowFactory::dialog);
            Choice choice = prompt.show(view, external.size());
            if (choice == null || progress.cancellationRequested()) return null;
            if (choice == Choice.CONFIRM) {
                var selected = new HashSet<String>();
                view.included.forEach(ref -> selected.add(ref.documentId()));
                var files = external.stream()
                        .filter(doc -> selected.contains(doc.documentId()))
                        .toList();
                var ids = new LinkedHashSet<>(internalIds);
                ids.retainAll(selected);
                return new Selection(new PsdSources(ids, files), view.plan, Set.copyOf(view.included));
            }
            if (choice != Choice.ADD || external.size() >= PsdSources.MAX_FILES) return null;
            errorMessage = null;
            var request = new UserFileRequest(
                    ADD,
                    i18n.text(ADD),
                    List.of(PsdSources.EXTENSION),
                    UserFileMode.READ,
                    UserFileLifetime.ONE_OPERATION);
            final UserFileRequestResult result;
            try {
                result = context.userFiles()
                        .request(request)
                        .toCompletableFuture()
                        .join();
            } catch (RuntimeException failure) {
                errorMessage = i18n.text(ERROR_UNAVAILABLE);
                continue;
            }
            switch (result.status()) {
                case CANCELED -> {
                    continue;
                }
                case DENIED -> {
                    errorMessage = i18n.text(ERROR_DENIED);
                    continue;
                }
                case UNAVAILABLE -> {
                    errorMessage = i18n.text(ERROR_UNAVAILABLE);
                    continue;
                }
                case GRANTED -> {
                    try (var handle = result.handle().orElseThrow()) {
                        String displayName = handle.displayName();
                        progress.preparing();
                        progress.show();
                        try {
                            var file = PsdSources.read(context.userFiles(), handle, external.size());
                            if (progress.cancellationRequested()) return null;
                            external.add(file);
                            expanded.add(file.documentId());
                        } catch (RuntimeException failure) {
                            if (progress.cancellationRequested()) return null;
                            errorMessage = i18n.format(ERROR_READ, displayName);
                        } finally {
                            progress.hide();
                        }
                    }
                }
            }
        }
        return null;
    }

    private static Choice showOnEdt(View view, int externalCount) {
        var prompt = new FutureTask<>(() -> {
            try (var thumbnails = view.thumbnails) {
                return view.show(externalCount);
            }
        });
        SwingUtilities.invokeLater(prompt);
        try {
            return prompt.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** Stateful Swing view for inspecting and toggling PSD clipping relationships. */
    public static final class View {
        private final PluginLocalization i18n;
        private final List<PsdClipMaskDocumentSnapshot> documents;
        private final Set<String> expanded;
        final Set<PsdClipMaskPlan.SourceRef> excluded, included = new HashSet<>();
        final PsdThumbnails thumbnails;
        private final PsdClipMaskPlanner planner;
        private final PsdClipMaskPlanner.ModelState state;
        final String errorMessage;
        private final DialogFactory dialogFactory;
        private final Map<String, List<PsdRelationshipRows.Row>> rows = new LinkedHashMap<>();
        private final Map<String, PsdRelationshipList> lists = new LinkedHashMap<>();
        private final Map<String, Runnable> headers = new LinkedHashMap<>();
        private Choice choice = Choice.CLOSE;
        PsdClipMaskPlan plan;
        private JButton confirm;
        private JLabel summary;

        View(
                PluginLocalization i18n,
                List<PsdClipMaskDocumentSnapshot> documents,
                Set<PsdClipMaskPlan.SourceRef> excluded,
                Set<String> expanded,
                PsdClipMaskPlanner planner,
                PsdClipMaskPlanner.ModelState state,
                PsdThumbnails thumbnails,
                String errorMessage,
                DialogFactory dialogFactory) {
            this.i18n = i18n;
            this.documents = documents;
            this.excluded = excluded;
            this.thumbnails = thumbnails;
            this.expanded = expanded;
            this.planner = planner;
            this.state = state;
            this.errorMessage = errorMessage;
            this.dialogFactory = dialogFactory;
            for (var doc : documents) rows.put(doc.documentId(), PsdRelationshipRows.rows(doc));
        }

        List<PsdClipMaskDocumentSnapshot> documents() {
            return documents;
        }

        Choice show(int count) {
            var dialog = buildDialog(count);
            if (dialog == null) return Choice.CLOSE;
            dialog.setVisible(true);
            return choice;
        }

        JDialog buildDialog(int count) {
            var dialog = dialogFactory.create(null, i18n.text(TITLE), true);
            if (dialog == null) return null;
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            var body = new JPanel(new BorderLayout(GAP, GAP));
            body.setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));
            final JScrollPane scroll;
            if (documents.isEmpty()) {
                var emptyPanel = new JPanel(new GridBagLayout());
                var emptyLabel = new JLabel(i18n.text(EMPTY_SOURCES));
                emptyLabel.setName("psd-sources-empty");
                emptyPanel.add(emptyLabel);
                scroll = new JScrollPane(emptyPanel);
            } else {
                var sections = new JPanel();
                sections.setLayout(new BoxLayout(sections, BoxLayout.Y_AXIS));
                for (var doc : documents) sections.add(section(doc));
                var wrapper = new JPanel(new BorderLayout());
                wrapper.add(sections, BorderLayout.NORTH);
                scroll = new JScrollPane(wrapper);
            }
            scroll.setPreferredSize(new Dimension(VIEW_WIDTH, VIEW_HEIGHT));
            scroll.getVerticalScrollBar().setUnitIncrement(SCROLL_STEP);
            thumbnails.attach(scroll.getViewport());
            body.add(scroll, BorderLayout.CENTER);

            var north = new JPanel(new BorderLayout(GAP, GAP));
            north.setOpaque(false);
            if (errorMessage != null && !errorMessage.isBlank()) {
                north.add(errorBanner(errorMessage), BorderLayout.NORTH);
            }
            var heading = new JPanel(new BorderLayout(GAP, GAP));
            heading.setOpaque(false);
            heading.add(new JLabel(i18n.text(RELATIONSHIP)), BorderLayout.WEST);
            summary = new JLabel();
            heading.add(summary, BorderLayout.EAST);
            north.add(heading, BorderLayout.SOUTH);
            body.add(north, BorderLayout.NORTH);

            var buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
            var add = new JButton(COUNT.formatted(i18n.text(ADD), count, PsdSources.MAX_FILES));
            add.setName("psd-sources-add");
            add.setEnabled(count < PsdSources.MAX_FILES);
            add.addActionListener(event -> finish(dialog, Choice.ADD));
            buttons.add(add);
            var cancel = new JButton(i18n.text(CANCEL));
            cancel.setName("psd-sources-cancel");
            cancel.addActionListener(event -> finish(dialog, Choice.CLOSE));
            buttons.add(cancel);
            confirm = new JButton(i18n.text(CONFIRM));
            confirm.setName("psd-sources-confirm");
            confirm.addActionListener(event -> finish(dialog, Choice.CONFIRM));
            buttons.add(confirm);
            body.add(buttons, BorderLayout.SOUTH);

            refresh();
            dialog.setContentPane(body);
            dialog.getRootPane().setDefaultButton(confirm);
            dialog.getRootPane()
                    .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), CANCEL_ACTION);
            dialog.getRootPane().getActionMap().put(CANCEL_ACTION, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    finish(dialog, Choice.CLOSE);
                }
            });
            dialog.pack();
            dialog.setLocationRelativeTo(dialog.getOwner());
            return dialog;
        }

        private static JPanel errorBanner(String message) {
            var banner = new JPanel(new BorderLayout(GAP, 0));
            var errorColor = UIManager.getColor("Actions.Red");
            if (errorColor == null) errorColor = UIManager.getColor("Component.error.focusedBorderColor");
            if (errorColor == null) errorColor = new Color(0xB9, 0x1C, 0x1C);
            banner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(errorColor, 1), BorderFactory.createEmptyBorder(6, 10, 6, 10)));
            var label = new JLabel(message);
            label.setName("psd-sources-error");
            label.setForeground(errorColor);
            banner.add(label, BorderLayout.CENTER);
            return banner;
        }

        Choice currentChoice() {
            return choice;
        }

        void refreshPlanForTest() {
            included.clear();
            for (var entries : rows.values()) {
                for (var row : entries) if (!excluded.contains(row.ref())) included.add(row.ref());
            }
            plan = planner.planSelection(documents, state, included::contains);
        }

        private void finish(JDialog dialog, Choice next) {
            choice = next;
            dialog.dispose();
        }

        private JPanel section(PsdClipMaskDocumentSnapshot doc) {
            var id = doc.documentId();
            var section = new JPanel(new BorderLayout());
            var header = new JPanel(new FlowLayout(FlowLayout.LEADING));
            var check = new JCheckBox();
            check.getAccessibleContext().setAccessibleName(doc.relativePath());
            var entries = rows.get(id);
            check.setEnabled(!entries.isEmpty());
            check.addActionListener(event -> {
                for (var row : entries) {
                    if (check.isSelected()) excluded.remove(row.ref());
                    else excluded.add(row.ref());
                }
                refresh();
            });
            header.add(check);
            var toggle = new JButton();
            toggle.setToolTipText(id);
            toggle.setBorderPainted(false);
            toggle.setContentAreaFilled(false);
            header.add(toggle);
            section.add(header, BorderLayout.NORTH);
            var list = new PsdRelationshipList(entries, i18n, excluded, this::refresh, thumbnails);
            lists.put(id, list);
            JComponent detail = entries.isEmpty() ? new JLabel(i18n.text(EMPTY)) : list;
            section.add(detail, BorderLayout.CENTER);
            Runnable update = () -> {
                boolean open = expanded.contains(id);
                detail.setVisible(open);
                int count = (int) entries.stream()
                        .filter(row -> !excluded.contains(row.ref()))
                        .count();
                check.setSelected(count > 0 && count == entries.size());
                check.putClientProperty(CHECK_STATE, count > 0 && count < entries.size() ? PARTIAL : null);
                toggle.setText(
                        HEADER.formatted(open ? EXPANDED : COLLAPSED, doc.relativePath(), count, entries.size()));
                section.revalidate();
                section.repaint();
            };
            toggle.addActionListener(event -> {
                if (!expanded.add(id)) expanded.remove(id);
                update.run();
                list.updateNotes(notes);
            });
            headers.put(id, update);
            update.run();
            return section;
        }

        private Map<PsdClipMaskPlan.SourceRef, Set<String>> notes = Map.of();

        private void refresh() {
            included.clear();
            for (var entries : rows.values()) {
                for (var row : entries) if (!excluded.contains(row.ref())) included.add(row.ref());
            }
            plan = planner.planSelection(documents, state, included::contains);
            notes = PsdRelationshipRows.notes(plan, i18n);
            headers.values().forEach(Runnable::run);
            lists.values().forEach(list -> list.updateNotes(notes));
            summary.setText(i18n.format(
                    SUMMARY,
                    plan.assignments().size(),
                    plan.conflicts().size(),
                    plan.skips().size()));
            confirm.setEnabled(!plan.isEmpty());
        }
    }
}
