package dev.turboism.adapter.cubism.shapecopypaste;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Verified headless implementation of {@link ShapeCopyPasteService}.
 *
 * <p>All host interactions are marshalled onto the UI thread via {@link EdtDispatch} (strictly
 * event-driven, no timers or polling), and copied shapes live in a bounded in-memory session table
 * so the host system clipboard is never polluted.</p>
 */
public final class VerifiedShapeCopyPasteService
        implements ShapeCopyPasteService, DeferredSemanticLifecycleScope.VetoGuarded {

    static final String UNDO_LABEL_BLEND_PASTE = "Headless Blend Paste";
    static final String UNDO_LABEL_MAPPED_PASTE = "Headless Mapped Paste";
    static final String UNDO_LABEL_CONSTRAINT_PASTE = "Headless Constraint Paste";

    private static final int MAX_SESSIONS = 64;
    private static final String TRANSACTION_PLUGIN_ID = "dev.turboism.runtime.shape-copy-paste";

    private final ShapeCopyPasteHostBridge bridge;
    private final UiRunner uiRunner;
    private final ShapeCopyPasteLifecycleEvents lifecycleEvents;
    private final TransactionLifecyclePort transactionLifecyclePort;
    private final Map<String, CopySession> sessions = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, CopySession> eldest) {
            return size() > MAX_SESSIONS;
        }
    };

    /** Functional interface for marshalling work onto the UI thread. */
    @FunctionalInterface
    public interface UiRunner {
        /**
         * Executes {@code work} synchronously on the UI thread and returns its result.
         *
         * @param <T> result type
         * @param label diagnostic operation label
         * @param work supplier to execute on the UI thread
         * @return result returned by {@code work}
         */
        <T> T run(String label, Supplier<T> work);
    }

    /** Narrow port decoupling shape copy/paste from {@code adapter.cubism.editor.transaction}. */
    public interface TransactionLifecyclePort {

        /**
         * Consults synchronous {@code AuthoringTransactionLifecycleEvent.BeforeVeto} subscribers.
         *
         * @param kind transaction kind
         * @param pluginId owning plugin or runtime identifier
         * @param label transaction label
         * @return veto reason if cancelled, or empty if admitted
         */
        Optional<String> veto(AuthoringTransactionLifecycleEvent.Kind kind, String pluginId, String label);

        /**
         * Announces synchronously that an admitted authoring transaction is starting.
         *
         * @param kind transaction kind
         * @param pluginId owning plugin or runtime identifier
         * @param label transaction label
         * @param transactionId unique transaction identifier
         */
        void before(AuthoringTransactionLifecycleEvent.Kind kind, String pluginId, String label, String transactionId);

        /**
         * Announces asynchronously that an authoring transaction completed.
         *
         * @param kind transaction kind
         * @param pluginId owning plugin or runtime identifier
         * @param label transaction label
         * @param transactionId unique transaction identifier
         * @param outcome transaction outcome
         */
        void on(
                AuthoringTransactionLifecycleEvent.Kind kind,
                String pluginId,
                String label,
                String transactionId,
                AuthoringTransactionOutcome outcome);

        /**
         * Announces asynchronously that an authoring transaction settled.
         *
         * @param kind transaction kind
         * @param pluginId owning plugin or runtime identifier
         * @param label transaction label
         * @param transactionId unique transaction identifier
         * @param outcome transaction outcome
         * @param succeeded whether the transaction succeeded
         */
        void after(
                AuthoringTransactionLifecycleEvent.Kind kind,
                String pluginId,
                String label,
                String transactionId,
                AuthoringTransactionOutcome outcome,
                boolean succeeded);

        /**
         * Returns a no-op port used when no session transaction lifecycle publisher is wired.
         *
         * @return no-op transaction lifecycle port
         */
        static TransactionLifecyclePort noOp() {
            return NoOpTransactionLifecyclePort.INSTANCE;
        }
    }

    private enum NoOpTransactionLifecyclePort implements TransactionLifecyclePort {
        INSTANCE;

        @Override
        public Optional<String> veto(
                final AuthoringTransactionLifecycleEvent.Kind kind, final String pluginId, final String label) {
            return Optional.empty();
        }

        @Override
        public void before(
                final AuthoringTransactionLifecycleEvent.Kind kind,
                final String pluginId,
                final String label,
                final String transactionId) {}

        @Override
        public void on(
                final AuthoringTransactionLifecycleEvent.Kind kind,
                final String pluginId,
                final String label,
                final String transactionId,
                final AuthoringTransactionOutcome outcome) {}

        @Override
        public void after(
                final AuthoringTransactionLifecycleEvent.Kind kind,
                final String pluginId,
                final String label,
                final String transactionId,
                final AuthoringTransactionOutcome outcome,
                final boolean succeeded) {}
    }

    /**
     * Creates a production service using {@link EdtDispatch#call(String, java.util.concurrent.Callable)}.
     *
     * @param bridge verified host bridge
     */
    public VerifiedShapeCopyPasteService(final ShapeCopyPasteHostBridge bridge) {
        this(bridge, defaultUiRunner(), new ShapeCopyPasteLifecycleEvents(), TransactionLifecyclePort.noOp());
    }

    /**
     * Creates a production service with session lifecycle and authoring transaction event
     * publishers.
     *
     * @param bridge verified host bridge
     * @param lifecycleEvents shape copy/paste lifecycle event publisher
     * @param transactionLifecyclePort authoring transaction lifecycle port
     */
    public VerifiedShapeCopyPasteService(
            final ShapeCopyPasteHostBridge bridge,
            final ShapeCopyPasteLifecycleEvents lifecycleEvents,
            final TransactionLifecyclePort transactionLifecyclePort) {
        this(bridge, defaultUiRunner(), lifecycleEvents, transactionLifecyclePort);
    }

    /**
     * Creates a service with an explicit UI runner (for deterministic unit testing).
     *
     * @param bridge verified host bridge
     * @param uiRunner UI thread marshaller
     */
    public VerifiedShapeCopyPasteService(final ShapeCopyPasteHostBridge bridge, final UiRunner uiRunner) {
        this(bridge, uiRunner, new ShapeCopyPasteLifecycleEvents(), TransactionLifecyclePort.noOp());
    }

    /**
     * Creates a service with an explicit UI runner and lifecycle event publishers (for
     * deterministic unit testing).
     *
     * @param bridge verified host bridge
     * @param uiRunner UI thread marshaller
     * @param lifecycleEvents shape copy/paste lifecycle event publisher
     * @param transactionLifecyclePort authoring transaction lifecycle port
     */
    public VerifiedShapeCopyPasteService(
            final ShapeCopyPasteHostBridge bridge,
            final UiRunner uiRunner,
            final ShapeCopyPasteLifecycleEvents lifecycleEvents,
            final TransactionLifecyclePort transactionLifecyclePort) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.uiRunner = Objects.requireNonNull(uiRunner, "uiRunner");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.transactionLifecyclePort = Objects.requireNonNull(transactionLifecyclePort, "transactionLifecyclePort");
    }

    private static UiRunner defaultUiRunner() {
        return new UiRunner() {
            @Override
            public <T> T run(final String label, final Supplier<T> work) {
                return EdtDispatch.call(label, work::get);
            }
        };
    }

    @Override
    public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
        Objects.requireNonNull(objectIds, "objectIds");
        final List<String> ids = List.copyOf(objectIds);
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("objectIds must not be empty");
        }
        for (final String id : ids) {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("objectIds must not contain blank IDs");
            }
        }
        return uiRunner.run("headless shape copy", () -> {
            if (bridge.isCanvasEditing()) {
                throw new IllegalStateException("Cannot copy shapes while canvas is currently editing");
            }
            final LinkedHashMap<String, ShapeCopyPasteHostBridge.CapturedShape> capturedById = new LinkedHashMap<>();
            final List<ShapeCopyEntry> entries = new ArrayList<>(ids.size());
            for (final String id : ids) {
                final ShapeCopyPasteHostBridge.ResolvedObject resolved = bridge.findObject(id)
                        .orElseThrow(() -> new IllegalArgumentException("Model object not found: " + id));
                if (!isKindSupported(resolved.kind())) {
                    throw new UnsupportedOperationException(
                            "Object kind " + resolved.kind() + " requires a newer Cubism Editor version");
                }
                final ShapeCopyPasteHostBridge.CapturedShape captured = bridge.captureShape(resolved);
                capturedById.put(id, captured);
                final ShapeCopyPasteHostBridge.ResolvedObject capturedSource = captured.source();
                entries.add(new ShapeCopyEntry(
                        capturedSource.objectId(),
                        capturedSource.kind(),
                        capturedSource.vertexCount(),
                        capturedSource.pointWeightCount()));
            }
            final String sessionId = UUID.randomUUID().toString();
            final String version = bridge.cubismVersion();
            synchronized (sessions) {
                sessions.put(
                        sessionId,
                        new CopySession(sessionId, version, List.copyOf(capturedById.values()), capturedById));
            }
            return new ShapeCopySnapshot(sessionId, entries, version);
        });
    }

    @Override
    public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return uiRunner.run("headless blend paste", () -> {
            if (request.usesPasteOptions() && !bridge.supportsPasteOptions()) {
                return failure(
                        Status.UNSUPPORTED_VERSION,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Selective attribute filtering and mirrored paste are not supported on Cubism "
                                + bridge.cubismVersion());
            }
            if (bridge.isCanvasEditing()) {
                return failure(
                        Status.INVALID_STATE,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Cannot blend paste while canvas is currently editing");
            }
            final CopySession session = lookupSession(request.sessionId());
            if (session == null) {
                return failure(
                        Status.NOT_FOUND,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Shape copy session not found: " + request.sessionId());
            }
            final List<ShapeCopyPasteHostBridge.CapturedShape> sources = session.ordered();
            final List<String> targetIds = request.targetObjectIds();
            if (sources.size() != 1 && sources.size() != targetIds.size()) {
                return failure(
                        Status.INVALID_ARGUMENT,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Source count (" + sources.size() + ") must be 1 or match target count (" + targetIds.size()
                                + ")");
            }
            final List<Map.Entry<ShapeCopyPasteHostBridge.CapturedShape, ShapeCopyPasteHostBridge.ResolvedObject>>
                    pairs = new ArrayList<>(targetIds.size());
            for (int i = 0; i < targetIds.size(); i++) {
                final String targetId = targetIds.get(i);
                final Optional<ShapeCopyPasteHostBridge.ResolvedObject> resolvedOpt = bridge.findObject(targetId);
                if (resolvedOpt.isEmpty()) {
                    return failure(
                            Status.NOT_FOUND,
                            request.blendWeight(),
                            request.overwriteKeyform(),
                            "Target model object not found: " + targetId);
                }
                final ShapeCopyPasteHostBridge.ResolvedObject target = resolvedOpt.get();
                if (!isKindSupported(target.kind())) {
                    return failure(
                            Status.UNSUPPORTED_VERSION,
                            request.blendWeight(),
                            request.overwriteKeyform(),
                            "Target object kind " + target.kind() + " is not supported on this Cubism version");
                }
                final ShapeCopyPasteHostBridge.CapturedShape source =
                        sources.size() == 1 ? sources.get(0) : sources.get(i);
                final String mismatch = validateCompatibility(source.source(), target);
                if (mismatch != null) {
                    return failure(Status.TYPE_MISMATCH, request.blendWeight(), request.overwriteKeyform(), mismatch);
                }
                pairs.add(Map.entry(source, target));
            }
            return executePasteWithLifecycle(
                    ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE,
                    ShapeCopyPasteLifecycleEvents.nonBlankOptional(String.join(",", targetIds)),
                    UNDO_LABEL_BLEND_PASTE,
                    request.blendWeight(),
                    request.overwriteKeyform(),
                    () -> {
                        bridge.applyBlendPaste(
                                pairs,
                                request.blendWeight(),
                                request.overwriteKeyform(),
                                UNDO_LABEL_BLEND_PASTE,
                                request.attributeFilter(),
                                request.mirrorConfig());
                        return new ShapeCopyPasteResult(
                                Status.EXECUTED,
                                targetIds,
                                request.blendWeight(),
                                request.overwriteKeyform(),
                                UNDO_LABEL_BLEND_PASTE,
                                "");
                    });
        });
    }

    @Override
    public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return uiRunner.run("headless mapped paste", () -> {
            if (!bridge.supportsMappedPaste()) {
                return failure(
                        Status.UNSUPPORTED_VERSION,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Multi-object mapped paste is not supported on Cubism " + bridge.cubismVersion());
            }
            if (request.usesPasteOptions() && !bridge.supportsPasteOptions()) {
                return failure(
                        Status.UNSUPPORTED_VERSION,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Selective attribute filtering and mirrored paste are not supported on Cubism "
                                + bridge.cubismVersion());
            }
            if (bridge.isCanvasEditing()) {
                return failure(
                        Status.INVALID_STATE,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Cannot mapped paste while canvas is currently editing");
            }
            final CopySession session = lookupSession(request.sessionId());
            if (session == null) {
                return failure(
                        Status.NOT_FOUND,
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "Shape copy session not found: " + request.sessionId());
            }
            final List<Map.Entry<ShapeCopyPasteHostBridge.CapturedShape, ShapeCopyPasteHostBridge.ResolvedObject>>
                    pairs = new ArrayList<>(request.mappings().size());
            final List<String> affectedIds = new ArrayList<>(request.mappings().size());
            for (final ShapeMappedPastePair mapping : request.mappings()) {
                final ShapeCopyPasteHostBridge.CapturedShape source =
                        session.byId().get(mapping.sourceObjectId());
                if (source == null) {
                    return failure(
                            Status.NOT_FOUND,
                            request.blendWeight(),
                            request.overwriteKeyform(),
                            "Source object not in copy session: " + mapping.sourceObjectId());
                }
                final Optional<ShapeCopyPasteHostBridge.ResolvedObject> targetOpt =
                        bridge.findObject(mapping.targetObjectId());
                if (targetOpt.isEmpty()) {
                    return failure(
                            Status.NOT_FOUND,
                            request.blendWeight(),
                            request.overwriteKeyform(),
                            "Target model object not found: " + mapping.targetObjectId());
                }
                final ShapeCopyPasteHostBridge.ResolvedObject target = targetOpt.get();
                if (!isKindSupported(target.kind())) {
                    return failure(
                            Status.UNSUPPORTED_VERSION,
                            request.blendWeight(),
                            request.overwriteKeyform(),
                            "Target object kind " + target.kind() + " is not supported on this Cubism version");
                }
                final String mismatch = validateCompatibility(source.source(), target);
                if (mismatch != null) {
                    return failure(Status.TYPE_MISMATCH, request.blendWeight(), request.overwriteKeyform(), mismatch);
                }
                pairs.add(Map.entry(source, target));
                affectedIds.add(target.objectId());
            }
            return executePasteWithLifecycle(
                    ShapeCopyPasteLifecycleEvent.Operation.MAPPED_PASTE,
                    ShapeCopyPasteLifecycleEvents.nonBlankOptional(String.join(",", affectedIds)),
                    UNDO_LABEL_MAPPED_PASTE,
                    request.blendWeight(),
                    request.overwriteKeyform(),
                    () -> {
                        bridge.applyMappedPaste(
                                pairs,
                                request.blendWeight(),
                                request.overwriteKeyform(),
                                UNDO_LABEL_MAPPED_PASTE,
                                request.attributeFilter(),
                                request.mirrorConfig());
                        return new ShapeCopyPasteResult(
                                Status.EXECUTED,
                                affectedIds,
                                request.blendWeight(),
                                request.overwriteKeyform(),
                                UNDO_LABEL_MAPPED_PASTE,
                                "");
                    });
        });
    }

    @Override
    public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return uiRunner.run("headless constraint paste", () -> {
            if (!bridge.supportsConstraintPaste()) {
                return failure(
                        Status.UNSUPPORTED_VERSION,
                        1.0f,
                        request.overwriteExisting(),
                        "Constraint paste is not supported on Cubism " + bridge.cubismVersion());
            }
            if (bridge.isCanvasEditing()) {
                return failure(
                        Status.INVALID_STATE,
                        1.0f,
                        request.overwriteExisting(),
                        "Cannot paste constraints while canvas is currently editing");
            }
            final Optional<ShapeCopyPasteHostBridge.ResolvedObject> sourceOpt =
                    bridge.findObject(request.sourceObjectId());
            if (sourceOpt.isEmpty()) {
                return failure(
                        Status.NOT_FOUND,
                        1.0f,
                        request.overwriteExisting(),
                        "Source model object not found: " + request.sourceObjectId());
            }
            final ShapeCopyPasteHostBridge.ResolvedObject source = sourceOpt.get();
            final List<ShapeCopyPasteHostBridge.ResolvedObject> targets =
                    new ArrayList<>(request.targetObjectIds().size());
            for (final String targetId : request.targetObjectIds()) {
                final Optional<ShapeCopyPasteHostBridge.ResolvedObject> targetOpt = bridge.findObject(targetId);
                if (targetOpt.isEmpty()) {
                    return failure(
                            Status.NOT_FOUND,
                            1.0f,
                            request.overwriteExisting(),
                            "Target model object not found: " + targetId);
                }
                targets.add(targetOpt.get());
            }
            return executePasteWithLifecycle(
                    ShapeCopyPasteLifecycleEvent.Operation.CONSTRAINT_PASTE,
                    ShapeCopyPasteLifecycleEvents.nonBlankOptional(request.sourceObjectId()),
                    UNDO_LABEL_CONSTRAINT_PASTE,
                    1.0f,
                    request.overwriteExisting(),
                    () -> {
                        bridge.applyConstraintPaste(
                                source, targets, request.overwriteExisting(), UNDO_LABEL_CONSTRAINT_PASTE);
                        return new ShapeCopyPasteResult(
                                Status.EXECUTED,
                                request.targetObjectIds(),
                                1.0f,
                                request.overwriteExisting(),
                                UNDO_LABEL_CONSTRAINT_PASTE,
                                "");
                    });
        });
    }

    @Override
    public PasteBlendSettingsSnapshot pasteBlendSettings() {
        return uiRunner.run("read paste-blend settings", bridge::readPasteBlendSettings);
    }

    @Override
    public PasteBlendSettingsSnapshot updatePasteBlendSettings(
            final boolean overwriteKeyform, final float blendWeight) {
        if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
            throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
        }
        return uiRunner.run("update paste-blend settings", () -> {
            if (bridge.isCanvasEditing()) {
                throw new IllegalStateException("Cannot update paste-blend settings while canvas is currently editing");
            }
            final Optional<String> detail =
                    Optional.of("overwriteKeyform=" + overwriteKeyform + ",blendWeight=" + blendWeight);
            final Optional<String> vetoReason =
                    lifecycleEvents.veto(ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS, detail);
            if (vetoReason.isPresent()) {
                throw new LifecycleOperationVetoedException("Update paste-blend settings", vetoReason.get());
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        lifecycleEvents.before(ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS, detail);
                        boolean succeeded = false;
                        try {
                            final PasteBlendSettingsSnapshot snapshot =
                                    bridge.writePasteBlendSettings(overwriteKeyform, blendWeight);
                            succeeded = true;
                            lifecycleEvents.on(ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS, detail);
                            return snapshot;
                        } finally {
                            lifecycleEvents.after(
                                    ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS, detail, succeeded);
                        }
                    },
                    Objects::nonNull);
        });
    }

    private ShapeCopyPasteResult executePasteWithLifecycle(
            final ShapeCopyPasteLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final String transactionLabel,
            final float blendWeight,
            final boolean overwriteKeyform,
            final Supplier<ShapeCopyPasteResult> hostWrite) {
        final Optional<String> vetoReason = lifecycleEvents.veto(operation, detail);
        if (vetoReason.isPresent()) {
            return failure(
                    Status.INVALID_STATE,
                    blendWeight,
                    overwriteKeyform,
                    transactionLabel + " vetoed by subscriber: " + vetoReason.get());
        }
        final Optional<String> txVetoReason = transactionLifecyclePort.veto(
                AuthoringTransactionLifecycleEvent.Kind.EXECUTE, TRANSACTION_PLUGIN_ID, transactionLabel);
        if (txVetoReason.isPresent()) {
            return failure(
                    Status.INVALID_STATE,
                    blendWeight,
                    overwriteKeyform,
                    transactionLabel + " vetoed by authoring transaction subscriber: " + txVetoReason.get());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final String transactionId = UUID.randomUUID().toString();
                    lifecycleEvents.before(operation, detail);
                    transactionLifecyclePort.before(
                            AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                            TRANSACTION_PLUGIN_ID,
                            transactionLabel,
                            transactionId);
                    boolean succeeded = false;
                    AuthoringTransactionOutcome txOutcome = AuthoringTransactionOutcome.ROLLED_BACK;
                    try {
                        final ShapeCopyPasteResult result = hostWrite.get();
                        succeeded = result != null && result.status() == Status.EXECUTED;
                        txOutcome = succeeded
                                ? AuthoringTransactionOutcome.COMMITTED
                                : AuthoringTransactionOutcome.ROLLED_BACK;
                        if (succeeded) {
                            lifecycleEvents.on(operation, detail);
                        }
                        transactionLifecyclePort.on(
                                AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                                TRANSACTION_PLUGIN_ID,
                                transactionLabel,
                                transactionId,
                                txOutcome);
                        return result;
                    } finally {
                        transactionLifecyclePort.after(
                                AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                                TRANSACTION_PLUGIN_ID,
                                transactionLabel,
                                transactionId,
                                txOutcome,
                                succeeded);
                        lifecycleEvents.after(operation, detail, succeeded);
                    }
                },
                result -> result != null && result.status() == Status.EXECUTED);
    }

    @Override
    public boolean releaseSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return false;
        }
        synchronized (sessions) {
            return sessions.remove(sessionId) != null;
        }
    }

    private CopySession lookupSession(final String sessionId) {
        synchronized (sessions) {
            return sessions.get(sessionId);
        }
    }

    private boolean isKindSupported(final ShapeObjectKind kind) {
        if (kind == ShapeObjectKind.PART || kind == ShapeObjectKind.ALIAS) {
            return bridge.supportsConstraintPaste();
        }
        return true;
    }

    private static String validateCompatibility(
            final ShapeCopyPasteHostBridge.ResolvedObject source,
            final ShapeCopyPasteHostBridge.ResolvedObject target) {
        if (source.kind() != target.kind()) {
            return "Object kind mismatch: source " + source.objectId() + " is " + source.kind() + ", target "
                    + target.objectId() + " is " + target.kind();
        }
        if (source.vertexCount() > 0 && target.vertexCount() > 0 && source.vertexCount() != target.vertexCount()) {
            return "Topology vertex count mismatch: source " + source.objectId() + " has " + source.vertexCount()
                    + " vertices, target " + target.objectId() + " has " + target.vertexCount();
        }
        return null;
    }

    private static ShapeCopyPasteResult failure(
            final Status status, final float weight, final boolean overwriteKeyform, final String message) {
        return new ShapeCopyPasteResult(status, List.of(), weight, overwriteKeyform, "", message);
    }

    private record CopySession(
            String sessionId,
            String cubismVersion,
            List<ShapeCopyPasteHostBridge.CapturedShape> ordered,
            Map<String, ShapeCopyPasteHostBridge.CapturedShape> byId) {}
}
