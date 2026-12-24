package dev.turboism.plugin.psdclipmaskimport;

import dev.turboism.plugin.psd.PsdSources;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.*;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;

/** Keeps file reads on the import worker and source selection on the event thread. */
final class PsdSourceDialog {
    private static final String TITLE = "psd.clip-mask-import.sources";
    private static final String ADD = "psd.clip-mask-import.sources.add";
    private static final String CONFIRM = "psd.clip-mask-import.sources.confirm";
    private static final String RELATIONSHIP = "psd.clip-mask-import.sources.relationship";
    private static final String SUMMARY = "psd.clip-mask-import.sources.summary";
    private static final String EMPTY = "psd.clip-mask-import.no-write.none";
    private static final String HEADER = "%s  %s  (%d/%d)";
    private static final String COLLAPSED = "▶", EXPANDED = "▼";
    private static final String COUNT = "%s (%d/%d)";
    private static final int VIEW_WIDTH = 760, VIEW_HEIGHT = 420, GAP = 8, SCROLL_STEP = 40;
    private static final String CHECK_STATE = "JButton.selectedState", PARTIAL = "indeterminate";

    private enum Choice {
        CLOSE,
        CONFIRM,
        ADD
    }

    record Selection(PsdSources sources, PsdClipMaskPlan plan, Set<PsdClipMaskPlan.SourceRef> included) {}

    private PsdSourceDialog() {}

    static Selection choose(
            PluginContext context, CubismModel model, PsdClipMaskPlanner planner, PsdClipMaskImportProgress progress) {
        var internal = model.psdDocuments();
        var external = new ArrayList<PsdClipMaskDocumentSnapshot>();
        var expanded = new HashSet<String>();
        var internalIds = new LinkedHashSet<String>();
        internal.forEach(doc -> internalIds.add(doc.documentId()));
        var excluded = new HashSet<PsdClipMaskPlan.SourceRef>();
        var i18n = context.localization();
        while (!progress.cancellationRequested()) {
            final List<Drawable> drawables;
            final List<PsdClipMaskDocumentSnapshot> all;
            final PsdClipMaskPlanner.ModelState state;
            try (CubismModel.ReadScope ignored = model.openReadScope()) {
                drawables = model.drawables().all();
                all = new PsdSources(internalIds, external).resolve(internal, drawables);
                state = PsdClipMaskPlanner.snapshot(all, drawables);
            }
            var view = new View(i18n, all, excluded, expanded, planner, state, new PsdThumbnails(drawables));
            var prompt = new FutureTask<>(() -> {
                try (var thumbnails = view.thumbnails) {
                    return view.show(external.size());
                }
            });
            SwingUtilities.invokeLater(prompt);
            Choice choice;
            try {
                choice = prompt.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            } catch (ExecutionException failure) {
                throw new IllegalStateException(failure);
            }
            if (progress.cancellationRequested()) return null;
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
            var request = new UserFileRequest(
                    ADD,
                    i18n.text(ADD),
                    List.of(PsdSources.EXTENSION),
                    UserFileMode.READ,
                    UserFileLifetime.ONE_OPERATION);
            var result =
                    context.userFiles().request(request).toCompletableFuture().join();
            if (result.status() == UserFileRequestStatus.CANCELED) continue;
            try (var handle = result.handle().orElseThrow()) {
                var file = PsdSources.read(context.userFiles(), handle, external.size());
                external.add(file);
                expanded.add(file.documentId());
            }
        }
        return null;
    }

    private static final class View {
        private final PluginLocalization i18n;
        private final List<PsdClipMaskDocumentSnapshot> documents;
        private final Set<String> expanded;
        private final Set<PsdClipMaskPlan.SourceRef> excluded, included = new HashSet<>();
        private final PsdThumbnails thumbnails;
        private final PsdClipMaskPlanner planner;
        private final PsdClipMaskPlanner.ModelState state;
        private final Map<String, List<PsdRelationshipRows.Row>> rows = new LinkedHashMap<>();
        private final Map<String, PsdRelationshipList> lists = new LinkedHashMap<>();
        private final Map<String, Runnable> headers = new LinkedHashMap<>();
        private Choice choice = Choice.CLOSE;
        private PsdClipMaskPlan plan;
        private JButton confirm;
        private JLabel summary;

        View(
                PluginLocalization i18n,
                List<PsdClipMaskDocumentSnapshot> documents,
                Set<PsdClipMaskPlan.SourceRef> excluded,
                Set<String> expanded,
                PsdClipMaskPlanner planner,
                PsdClipMaskPlanner.ModelState state,
                PsdThumbnails thumbnails) {
            this.i18n = i18n;
            this.documents = documents;
            this.excluded = excluded;
            this.thumbnails = thumbnails;
            this.expanded = expanded;
            this.planner = planner;
            this.state = state;
            for (var doc : documents) rows.put(doc.documentId(), PsdRelationshipRows.rows(doc));
        }

        Choice show(int count) {
            var dialog = new JDialog((Window) null, i18n.text(TITLE), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            var body = new JPanel(new BorderLayout(GAP, GAP));
            body.setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));
            var sections = new JPanel();
            sections.setLayout(new BoxLayout(sections, BoxLayout.Y_AXIS));
            for (var doc : documents) sections.add(section(doc));
            var wrapper = new JPanel(new BorderLayout());
            wrapper.add(sections, BorderLayout.NORTH);
            var scroll = new JScrollPane(wrapper);
            scroll.setPreferredSize(new Dimension(VIEW_WIDTH, VIEW_HEIGHT));
            scroll.getVerticalScrollBar().setUnitIncrement(SCROLL_STEP);
            body.add(scroll, BorderLayout.CENTER);
            var heading = new JPanel(new BorderLayout(GAP, GAP));
            heading.setOpaque(false);
            heading.add(new JLabel(i18n.text(RELATIONSHIP)), BorderLayout.WEST);
            summary = new JLabel();
            heading.add(summary, BorderLayout.EAST);
            body.add(heading, BorderLayout.NORTH);
            var buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
            var add = new JButton(COUNT.formatted(i18n.text(ADD), count, PsdSources.MAX_FILES));
            add.setEnabled(count < PsdSources.MAX_FILES);
            add.addActionListener(event -> finish(dialog, Choice.ADD));
            buttons.add(add);
            confirm = new JButton(i18n.text(CONFIRM));
            confirm.addActionListener(event -> finish(dialog, Choice.CONFIRM));
            buttons.add(confirm);
            body.add(buttons, BorderLayout.SOUTH);
            refresh();
            dialog.setContentPane(body);
            dialog.getRootPane().setDefaultButton(confirm);
            dialog.pack();
            dialog.setLocationRelativeTo(null);
            dialog.setVisible(true);
            return choice;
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
