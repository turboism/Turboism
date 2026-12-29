package dev.turboism.plugin.historypanel.service;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskProgress;
import dev.turboism.sdk.task.TaskRejectionReason;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.task.TaskSubmissionStatus;
import dev.turboism.sdk.ui.PanelView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

final class HistoryPanelTestFixtures {

    static final class FakeHistory implements CubismHistory {

        HistorySnapshot snapshot;
        List<HistorySnapshot> subEditorSnapshots = List.of();

        FakeHistory(final HistorySnapshot snapshot) {
            this.snapshot = snapshot;
        }

        FakeHistory(final HistorySnapshot snapshot, final List<HistorySnapshot> subEditorSnapshots) {
            this.snapshot = snapshot;
            this.subEditorSnapshots = List.copyOf(subEditorSnapshots);
        }

        void push(final HistorySnapshot snapshot) {
            this.snapshot = snapshot;
        }

        void pushSubEditors(final List<HistorySnapshot> subEditorSnapshots) {
            this.subEditorSnapshots = List.copyOf(subEditorSnapshots);
        }

        @Override
        public HistorySnapshot snapshot() {
            return snapshot;
        }

        @Override
        public List<HistorySnapshot> subEditorSnapshots() {
            return subEditorSnapshots;
        }

        @Override
        public HistoryMoveResult moveTo(
                final long expectedGeneration, final long expectedRevision, final int position) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.UNAVAILABLE, snapshot, Optional.of("history.move.unavailable"));
        }
    }

    static final class RecordingUiHost extends dev.turboism.test.ui.RecordingUiHost {}

    /**
     * Records fixed-delay scheduling so the test can assert the cadence, drive
     * ticks deterministically, and observe idempotent handle cancellation.
     */
    static final class RecordingTaskScheduler implements PluginTaskScheduler {

        final List<FixedDelayTaskRequest> requests = new ArrayList<>();
        final List<TaskHandle> handles = new ArrayList<>();
        final boolean reject;

        RecordingTaskScheduler() {
            this(false);
        }

        RecordingTaskScheduler(final boolean reject) {
            this.reject = reject;
        }

        @Override
        public TaskSubmission submit(final PluginTaskRequest request) {
            throw new AssertionError("history panel must not use one-shot submit");
        }

        @Override
        public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
            requests.add(request);
            if (reject) {
                return new TaskSubmission(
                        TaskSubmissionStatus.REJECTED,
                        noOpHandle(request.id()),
                        Optional.of(TaskRejectionReason.BACKPRESSURE));
            }
            final TaskHandle handle = new TaskHandle() {
                boolean closed;

                @Override
                public TaskId id() {
                    return request.id();
                }

                @Override
                public TaskProgress progress() {
                    return new TaskProgress(0, Optional.empty());
                }

                @Override
                public boolean cancel() {
                    closed = true;
                    return true;
                }

                @Override
                public CompletionStage<TaskOutcome> completion() {
                    return null;
                }

                @Override
                public void close() {
                    if (!closed) {
                        closed = true;
                        closedCount++;
                    }
                }
            };
            handles.add(handle);
            return new TaskSubmission(TaskSubmissionStatus.ACCEPTED, handle, Optional.empty());
        }

        List<FixedDelayTaskRequest> requests() {
            return List.copyOf(requests);
        }

        List<TaskHandle> handles() {
            return List.copyOf(handles);
        }

        long closedHandles() {
            return closedCount;
        }

        void tick() {
            if (requests.isEmpty()) {
                throw new IllegalStateException("no poll task scheduled");
            }
            final FixedDelayTaskRequest request = requests.get(0);
            try {
                request.action().run(new CancellationToken() {
                    @Override
                    public boolean isCancellationRequested() {
                        return false;
                    }

                    @Override
                    public void checkCanceled() {}
                });
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        int closedCount;
    }

    static final class ThrowingTaskScheduler implements PluginTaskScheduler {

        @Override
        public TaskSubmission submit(final PluginTaskRequest request) {
            throw new AssertionError("history panel must not use one-shot submit");
        }

        @Override
        public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
            throw new IllegalStateException("scheduler unavailable");
        }
    }

    static TaskHandle noOpHandle(final TaskId id) {
        return new TaskHandle() {
            @Override
            public TaskId id() {
                return id;
            }

            @Override
            public TaskProgress progress() {
                return new TaskProgress(0, Optional.empty());
            }

            @Override
            public boolean cancel() {
                return false;
            }

            @Override
            public CompletionStage<TaskOutcome> completion() {
                return null;
            }

            @Override
            public void close() {}
        };
    }

    static HistoryPanelService service(final FakeHistory history, final RecordingUiHost uiHost) {
        return new HistoryPanelService(
                history, uiHost, new RecordingTaskScheduler(), new NullLogger(), new FakeLocalization());
    }

    static HistoryPanelService service(
            final FakeHistory history,
            final RecordingUiHost uiHost,
            final dev.turboism.sdk.i18n.PluginLocalization localization) {
        return new HistoryPanelService(history, uiHost, new RecordingTaskScheduler(), new NullLogger(), localization);
    }

    static dev.turboism.sdk.i18n.PluginLocalization bundleLocalization(final String localeId) {
        final String resource = "messages".equals(localeId)
                ? "META-INF/turboism/i18n/messages.properties"
                : "META-INF/turboism/i18n/messages_" + localeId + ".properties";
        final java.util.Properties properties = new java.util.Properties();
        try (java.io.InputStream stream =
                HistoryPanelTestFixtures.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("missing catalog resource " + resource);
            }
            properties.load(new java.io.StringReader(
                    new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
        final Locale locale =
                "messages".equals(localeId) ? Locale.ENGLISH : Locale.forLanguageTag(localeId.replace('_', '-'));
        return new dev.turboism.sdk.i18n.PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                final String value = properties.getProperty(key);
                if (value == null) {
                    throw new IllegalArgumentException("missing key in " + resource + ": " + key);
                }
                return value;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return new java.text.MessageFormat(text(key), locale).format(arguments);
            }

            @Override
            public boolean contains(final String key) {
                return properties.containsKey(key);
            }
        };
    }

    static final class RecordingLogger implements PluginLogger {

        final List<String> warns = new ArrayList<>();

        List<String> warns() {
            return List.copyOf(warns);
        }

        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {
            warns.add(message);
        }

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable failure) {}
    }

    static final class FakeLocalization implements dev.turboism.sdk.i18n.PluginLocalization {
        @Override
        public java.util.Locale locale() {
            return java.util.Locale.ENGLISH;
        }

        @Override
        public String text(final String key) {
            return switch (key) {
                case "history.panel.title" -> "History";
                case "history.panel.count" -> "{0,number,integer} {0,choice,0#entries|1#entry|1<entries}";
                case "history.panel.unavailable" -> "History unavailable";
                case "history.entry.no-detail" -> "no structured detail";
                case "history.entry.level.full" -> "full detail";
                case "history.entry.level.partial" -> "partial detail";
                case "history.entry.level.label_only" -> "label only";
                case "history.entry.fallback.edit" -> "Model edit";
                case "history.entry.fallback.group" -> "Grouped edit";
                case "history.entry.fallback.group-truncated" -> "Large grouped edit";
                case "history.entry.fallback.limit" -> "Complex edit";
                case "history.entry.fallback.partial" -> "Partial edit";
                case "history.entry.fallback.post-state-unavailable" -> "Edit (state unavailable)";
                case "history.entry.fallback.unmapped" -> "Editor action";
                case "history.entry.target.unknown" -> "unknown target";
                case "history.entry.context.default-form" -> " default shape";
                case "history.property.value" -> "value";
                case "history.property.name" -> "name";
                case "history.property.id" -> "ID";
                case "history.property.intensity" -> "intensity";
                case "history.property.drawable-a" -> "drawable A";
                case "history.property.drawable-b" -> "drawable B";
                case "history.property.opacity" -> "opacity";
                case "history.property.draw-order" -> "draw order";
                case "history.property.multiply-color" -> "multiply color";
                case "history.property.screen-color" -> "screen color";
                case "history.property.vertex-positions" -> "vertex positions";
                case "history.property.control-point-positions" -> "control point positions";
                case "history.property.angle" -> "angle";
                case "history.property.origin" -> "origin";
                case "history.property.scale" -> "scale";
                case "history.property.reflect-x" -> "reflect X";
                case "history.property.reflect-y" -> "reflect Y";
                case "history.property.translation" -> "translation";
                case "history.property.brush-guid" -> "brush";
                case "history.property.curve-type" -> "curve type";
                case "history.property.label-color" -> "label color";
                case "history.property.visible" -> "visibility";
                case "history.property.locked" -> "lock";
                case "history.property.culling" -> "backface culling";
                case "history.property.col" -> "columns";
                case "history.property.row" -> "rows";
                case "history.property.mesh-topology" -> "mesh";
                case "history.property.keyforms" -> "keyforms";
                case "history.property.keyform-bindings" -> "parameter bindings";
                case "history.property.selection" -> "selection";
                case "history.panel.empty" -> "No history yet";
                case "history.entry.action.context.default-form" -> "default shape";
                case "history.entry.action.add" -> "Add";
                case "history.entry.action.remove" -> "Remove";
                case "history.entry.action.move" -> "Move";
                case "history.entry.action.vertex-move" -> "Vertex move";
                case "history.entry.action.vertex-selection" -> "Select vertices";
                case "history.entry.action.control-point-move" -> "Control point edit";
                case "history.entry.action.selection" -> "Selection";
                case "history.sub-editor.animation" -> "Animation Editor";
                case "history.sub-editor.blend-shape" -> "BlendShape Editor";
                case "history.value.boolean.true" -> "Yes";
                case "history.value.boolean.false" -> "No";
                case "history.value.present" -> "Configured";
                case "history.value.unknown" -> "Unknown";
                case "history.value.form-animation.scope.local" -> "Local";
                case "history.value.form-animation.scope.global" -> "Global";
                case "history.value.list-separator" -> ", ";
                case "history.icon.art-mesh" -> "Artmesh icon";
                case "history.icon.warp-deformer" -> "Warp deformer icon";
                case "history.icon.rotation-deformer" -> "Rotation deformer icon";
                case "history.icon.part" -> "Part icon";
                case "history.relation.deformer-parent.set" -> "{0} is set under {1} as its child";
                case "history.relation.part-membership.join" -> "{0} joins {1}";
                case "history.relation.deformer-parent.detach" -> "{0} leaves deformer {1}";
                case "history.relation.part-membership.detach" -> "{0} leaves part {1}";
                case "history.target.art-mesh" -> "Artmesh";
                case "history.target.art-path" -> "ArtPath";
                case "history.target.parameter" -> "Parameter";
                case "history.target.parameter-group" -> "Parameter group";
                case "history.target.part" -> "Part";
                case "history.target.warp-deformer" -> "Warp deformer";
                case "history.target.rotation-deformer" -> "Rotation deformer";
                case "history.target.deformer" -> "Deformer";
                case "history.target.drawable" -> "Drawable";
                case "history.target.glue" -> "Glue";
                case "history.target.document" -> "Document";
                default -> key;
            };
        }

        @Override
        public String format(final String key, final Object... arguments) {
            if (key.equals("history.panel.count")) {
                return new java.text.MessageFormat(text(key), Locale.ENGLISH).format(arguments);
            }
            if (key.equals("history.entry.affected")) {
                return arguments[0] + " affected";
            }
            if (key.equals("history.entry.multi-target")) {
                return arguments[0] + " (" + arguments[1] + " objects)";
            }
            if (key.equals("history.entry.action.set")) {
                return "Set " + arguments[0];
            }
            if (key.equals("history.entry.action.set-range")) {
                return "Set " + arguments[0] + " (" + arguments[1] + " \u2192 " + arguments[2] + ")";
            }
            if (key.equals("history.entry.action.set-after")) {
                return "Set " + arguments[0] + " (" + arguments[1] + ")";
            }
            if (key.equals("history.entry.action.with-context")) {
                return arguments[0] + " \u00b7 " + arguments[1];
            }
            if (key.equals("history.entry.action.context.keyform")) {
                return "keyform [" + arguments[0] + "]";
            }
            if (key.equals("history.panel.sub-editor.header")) {
                return "Sub-editor History (" + arguments[0] + ")";
            }
            if (key.equals("history.panel.sub-editor.domain-header")) {
                return arguments[0] + " (" + arguments[1] + ")";
            }
            if (key.equals("history.value.reversed")) {
                return "Reversed (" + arguments[0] + ")";
            }
            if (key.equals("history.value.image-size")) {
                return "Image (" + arguments[0] + "\u00d7" + arguments[1] + ")";
            }
            if (key.equals("history.value.item-count")) {
                return arguments[0] + " items";
            }
            if (key.equals("history.value.entry-count")) {
                return arguments[0] + " entries";
            }
            if (key.equals("history.value.texture-count")) {
                return arguments[0] + " textures";
            }
            if (key.equals("history.value.form-animation.single-frame")) {
                return "Frame " + arguments[0] + " (" + arguments[1] + ", " + arguments[2] + " objects)";
            }
            if (key.equals("history.value.form-animation.single-frame-keys")) {
                return "Frame " + arguments[0] + " (" + arguments[1] + ", " + arguments[2] + " objects: " + arguments[3]
                        + ")";
            }
            if (key.equals("history.value.form-animation.all-frames")) {
                return "Global " + arguments[0] + " objects / " + arguments[1] + " frames, Local " + arguments[2]
                        + " objects / " + arguments[3] + " frames";
            }
            if (key.equals("history.value.auto-yure.sync")) {
                return "Sync: " + arguments[0];
            }
            if (key.equals("history.value.auto-yure.root")) {
                return "Root: " + arguments[0];
            }
            if (key.equals("history.value.auto-yure.flip")) {
                return "Flip: " + arguments[0];
            }
            if (key.equals("history.value.auto-yure.param")) {
                return "Parameter: " + arguments[0];
            }
            if (key.equals("history.value.auto-yure.enabled")) {
                return "Enabled: " + arguments[0];
            }
            if (key.equals("history.value.auto-yure.entries")) {
                return "Entries: " + arguments[0];
            }
            if (key.equals("history.value.auto-yure.targets")) {
                return "Targets: " + arguments[0];
            }
            if (key.equals("history.value.original-shape.available")) {
                return "Available: " + arguments[0];
            }
            if (key.equals("history.value.original-shape.auto-refresh")) {
                return "Auto refresh: " + arguments[0];
            }
            if (key.equals("history.value.original-shape.method")) {
                return "Method: " + arguments[0];
            }
            if (key.equals("history.value.original-shape.positions")) {
                return "Positions: " + arguments[0];
            }
            if (key.equals("history.entry.target.named")) {
                return arguments[0] + "(" + arguments[1] + ")";
            }
            if (key.equals("history.entry.context.coordinate")) {
                return arguments[0] + "=" + arguments[1];
            }
            if (key.equals("history.entry.context.keyform")) {
                return " at keyform [" + arguments[0] + "]";
            }
            if (key.equals("history.entry.change.set")) {
                return arguments[0] + "" + arguments[1] + " " + arguments[2] + " changed from " + arguments[3] + " to "
                        + arguments[4];
            }
            if (key.equals("history.entry.change.set-after")) {
                return arguments[0] + "" + arguments[1] + " " + arguments[2] + " changed to " + arguments[3];
            }
            if (key.equals("history.entry.change.set-before")) {
                return arguments[0] + "" + arguments[1] + " " + arguments[2] + " changed from " + arguments[3];
            }
            if (key.equals("history.entry.change.set-property")) {
                return arguments[0] + "" + arguments[1] + " " + arguments[2] + " changed";
            }
            if (key.equals("history.entry.change.add")) {
                return arguments[0] + "" + arguments[1] + " added";
            }
            if (key.equals("history.entry.change.remove")) {
                return arguments[0] + "" + arguments[1] + " removed";
            }
            if (key.equals("history.entry.change.move")) {
                return arguments[0] + "" + arguments[1] + " moved" + arguments[2];
            }
            return text(key);
        }

        @Override
        public boolean contains(final String key) {
            return true;
        }
    }

    static final class NullLogger implements PluginLogger {
        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {}

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable failure) {}
    }

    static PanelView render(final HistorySnapshot snapshot) {
        return service(new FakeHistory(snapshot), new RecordingUiHost()).render(snapshot);
    }
}
