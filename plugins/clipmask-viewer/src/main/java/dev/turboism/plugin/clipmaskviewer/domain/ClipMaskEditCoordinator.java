package dev.turboism.plugin.clipmaskviewer.domain;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskAnalyzer.NormalizationEntry;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskAnalyzer.NormalizationPlan;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure SDK authoring and selection coordinator for the clip-mask viewer.
 *
 * <p>All mutations execute synchronously inside a single {@link AuthoringTransactionService}
 * scope so every normalization, removal, inversion toggle, or clear operation joins Cubism's
 * native Undo stack as one atomic step. When selection or write services are unavailable,
 * unauthorized, or no active model is present, every method fails closed into a typed result
 * without throwing uncaught exceptions.</p>
 */
public final class ClipMaskEditCoordinator {

    private static final String TX_NORMALIZE = "Clip Mask Viewer: Normalize Mask Order";
    private static final String TX_REMOVE_MASK = "Clip Mask Viewer: Remove Clipping Mask";
    private static final String TX_TOGGLE_INVERT = "Clip Mask Viewer: Toggle Inverted Mask";
    private static final String TX_CLEAR_MASKS = "Clip Mask Viewer: Clear Clipping Masks";

    private final PluginContext context;

    /**
     * Creates a new coordinator backed by {@code context}.
     *
     * @param context the plugin context
     */
    public ClipMaskEditCoordinator(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * @return {@code true} when a live {@link ModelSelectionService} is installed and available
     */
    public boolean isSelectionAvailable() {
        return selectionService().isAvailable();
    }

    /**
     * @return {@code true} when both {@link AuthoringTransactionService} and {@link
     *     CubismModelAccess} are installed and available
     */
    public boolean isEditingAvailable() {
        final CubismFacade cubism = cubismFacade();
        if (cubism == null) {
            return false;
        }
        final AuthoringTransactionService transactions = authoringTransactions(cubism);
        if (transactions == null || transactions == AuthoringTransactionService.unavailable()) {
            return false;
        }
        final CubismModelAccess modelAccess = modelAccess(cubism);
        return modelAccess != null && modelAccess.isAvailable();
    }

    /**
     * Resolves the best {@link ModelObjectReference} identifier for a clip-mask record: prefers
     * {@link ClipMaskRecord#id()} when present, falling back to {@link ClipMaskRecord#guid()} or
     * {@code fallbackGuid}.
     *
     * @param record optional clip-mask record
     * @param fallbackGuid optional fallback GUID
     * @return the resolved target ID, or {@code null} when neither is non-blank
     */
    public static String resolveTargetId(final ClipMaskRecord record, final String fallbackGuid) {
        if (record != null) {
            if (!record.id().isBlank()) {
                return record.id();
            }
            if (!record.guid().isBlank()) {
                return record.guid();
            }
        }
        if (fallbackGuid != null && !fallbackGuid.isBlank()) {
            return fallbackGuid;
        }
        return null;
    }

    /**
     * Selects a single ArtMesh in Cubism Editor.
     *
     * @param record optional clip-mask record
     * @param fallbackGuid optional fallback GUID when {@code record} is null
     * @param focusViewport whether to frame the viewport on the selected ArtMesh
     * @return typed selection result, never {@code null}
     */
    public ModelSelectionResult selectArtMesh(
            final ClipMaskRecord record, final String fallbackGuid, final boolean focusViewport) {
        final String targetId = resolveTargetId(record, fallbackGuid);
        if (targetId == null) {
            return ModelSelectionResult.notFound("Target ArtMesh identifier is missing.");
        }
        final ModelSelectionService service = selectionService();
        if (!service.isAvailable()) {
            return ModelSelectionResult.unavailable("Model selection service is unavailable.");
        }
        try {
            return service.selectObject(new ModelObjectReference(ModelObjectKind.ART_MESH, targetId), focusViewport);
        } catch (RuntimeException failure) {
            return classifySelectionFailure(failure);
        }
    }

    /**
     * Selects multiple ArtMeshes in Cubism Editor in a single batch call.
     *
     * @param records the target ArtMesh records
     * @param focusViewport whether to frame the viewport on the selected ArtMeshes
     * @return typed selection result, never {@code null}
     */
    public ModelSelectionResult selectArtMeshes(final List<ClipMaskRecord> records, final boolean focusViewport) {
        if (records == null || records.isEmpty()) {
            return ModelSelectionResult.notFound("No ArtMeshes to select.");
        }
        final Set<String> distinctIds = new LinkedHashSet<>();
        for (ClipMaskRecord record : records) {
            final String targetId = resolveTargetId(record, null);
            if (targetId != null) {
                distinctIds.add(targetId);
            }
        }
        if (distinctIds.isEmpty()) {
            return ModelSelectionResult.notFound("No valid ArtMesh identifiers found.");
        }
        final ModelSelectionService service = selectionService();
        if (!service.isAvailable()) {
            return ModelSelectionResult.unavailable("Model selection service is unavailable.");
        }
        final List<ModelObjectReference> references = new ArrayList<>(distinctIds.size());
        for (String id : distinctIds) {
            references.add(new ModelObjectReference(ModelObjectKind.ART_MESH, id));
        }
        try {
            return service.selectObjects(references, focusViewport);
        } catch (RuntimeException failure) {
            return classifySelectionFailure(failure);
        }
    }

    /**
     * Normalizes all order-conflicting ArtMeshes in {@code plan} within one authoring transaction.
     *
     * @param plan the conflict normalization plan
     * @return typed edit result
     */
    public EditResult normalizeOrderConflicts(final NormalizationPlan plan) {
        if (plan == null || plan.isEmpty()) {
            return EditResult.noChange();
        }
        return executeTransaction(TX_NORMALIZE, model -> {
            final DrawableIndex index = DrawableIndex.of(model);
            final List<ClipMaskReplacement> replacements =
                    new ArrayList<>(plan.entries().size());
            for (NormalizationEntry entry : plan.entries()) {
                final ClipMaskRecord record = entry.target();
                final Drawable target = index.require(record);
                final List<ArtMeshId> expectedMasks = resolveMaskIds(index, record.orderedMaskGuids());
                final List<ArtMeshId> canonicalMasks = resolveMaskIds(index, entry.canonicalMaskGuids());
                replacements.add(new ClipMaskReplacement(
                        target.id(), expectedMasks, record.inverted(), canonicalMasks, record.inverted()));
            }
            model.replaceArtMeshClipMasks(replacements);
            return replacements.size();
        });
    }

    /**
     * Removes a single mask GUID from {@code targetRecord} in one authoring transaction.
     *
     * <p>When at least one mask remains, commits through {@link
     * CubismModel#replaceArtMeshClipMasks(List)}. When the removed mask was the last mask, clears
     * both the clipping-mask list and inverted flag via {@link Drawable#setClippingMaskIds(List)}
     * and {@link Drawable#setInvertedMask(boolean)}.</p>
     *
     * @param targetRecord the user ArtMesh record
     * @param maskGuidToRemove the mask GUID to remove
     * @return typed edit result
     */
    public EditResult removeSingleMask(final ClipMaskRecord targetRecord, final String maskGuidToRemove) {
        if (targetRecord == null || maskGuidToRemove == null || maskGuidToRemove.isBlank()) {
            return EditResult.noChange();
        }
        final List<String> remaining =
                new ArrayList<>(targetRecord.orderedMaskGuids().size());
        boolean removed = false;
        for (String guid : targetRecord.orderedMaskGuids()) {
            if (!removed && guid.equals(maskGuidToRemove)) {
                removed = true;
            } else {
                remaining.add(guid);
            }
        }
        if (!removed) {
            return EditResult.noChange();
        }
        return executeTransaction(TX_REMOVE_MASK, model -> {
            final DrawableIndex index = DrawableIndex.of(model);
            final Drawable target = index.require(targetRecord);
            if (remaining.isEmpty()) {
                target.setClippingMaskIds(List.of());
                target.setInvertedMask(false);
            } else {
                final List<ArtMeshId> expectedMasks = resolveMaskIds(index, targetRecord.orderedMaskGuids());
                final List<ArtMeshId> replacementMasks = resolveMaskIds(index, remaining);
                model.replaceArtMeshClipMasks(List.of(new ClipMaskReplacement(
                        target.id(),
                        expectedMasks,
                        targetRecord.inverted(),
                        replacementMasks,
                        targetRecord.inverted())));
            }
            return 1;
        });
    }

    /**
     * Toggles the inverted-mask flag on {@code targetRecord} inside one authoring transaction.
     *
     * <p>Enabling inverted masks routes through {@link Drawable#setInvertedMask(boolean)} after
     * verifying the expected mask state so the host's Cubism 4.0+ target-version guard
     * ({@code CUB3-2528}) is always enforced. Disabling commits through {@link
     * CubismModel#replaceArtMeshClipMasks(List)}.</p>
     *
     * @param targetRecord the user ArtMesh record
     * @return typed edit result
     */
    public EditResult toggleInvertedMask(final ClipMaskRecord targetRecord) {
        if (targetRecord == null || !targetRecord.hasMasks()) {
            return EditResult.noChange();
        }
        final boolean nextInverted = !targetRecord.inverted();
        return executeTransaction(TX_TOGGLE_INVERT, model -> {
            final DrawableIndex index = DrawableIndex.of(model);
            final Drawable target = index.require(targetRecord);
            final List<ArtMeshId> expectedMasks = resolveMaskIds(index, targetRecord.orderedMaskGuids());
            if (nextInverted) {
                if (!target.maskIds().equals(expectedMasks) || target.invertedMask() != targetRecord.inverted()) {
                    throw new IllegalStateException("Clip-mask expected state does not match ArtMesh "
                            + target.id().value());
                }
                target.setInvertedMask(true);
            } else {
                model.replaceArtMeshClipMasks(
                        List.of(new ClipMaskReplacement(target.id(), expectedMasks, true, expectedMasks, false)));
            }
            return 1;
        });
    }

    /**
     * Clears all clipping masks and resets the inverted flag on {@code targetRecord} inside one
     * authoring transaction.
     *
     * @param targetRecord the user ArtMesh record
     * @return typed edit result
     */
    public EditResult clearAllMasks(final ClipMaskRecord targetRecord) {
        if (targetRecord == null || (!targetRecord.hasMasks() && !targetRecord.inverted())) {
            return EditResult.noChange();
        }
        return executeTransaction(TX_CLEAR_MASKS, model -> {
            final DrawableIndex index = DrawableIndex.of(model);
            final Drawable target = index.require(targetRecord);
            target.setClippingMaskIds(List.of());
            target.setInvertedMask(false);
            return 1;
        });
    }

    private EditResult executeTransaction(final String label, final ModelEditWork work) {
        final CubismFacade cubism = cubismFacade();
        if (cubism == null) {
            return EditResult.unavailable("Cubism host facade is unavailable.");
        }
        final AuthoringTransactionService transactions = authoringTransactions(cubism);
        if (transactions == null || transactions == AuthoringTransactionService.unavailable()) {
            return EditResult.unavailable("Authoring transaction service is unavailable.");
        }
        final CubismModelAccess modelAccess = modelAccess(cubism);
        if (modelAccess == null || !modelAccess.isAvailable()) {
            return EditResult.unavailable("Active Cubism model access is unavailable.");
        }
        final RuntimeException[] innerFailure = new RuntimeException[1];
        final AuthoringTransactionResult<Integer> result;
        try {
            result = transactions.execute(AuthoringTransactionOptions.of(label), () -> {
                try {
                    final CubismModel activeModel = modelAccess.active();
                    if (activeModel == null) {
                        throw new IllegalStateException("No active Cubism model.");
                    }
                    return work.apply(activeModel);
                } catch (RuntimeException failure) {
                    innerFailure[0] = failure;
                    throw failure;
                }
            });
        } catch (RuntimeException failure) {
            return classifyEditFailure(failure, null);
        }
        if (result == null) {
            return EditResult.failed("Transaction returned no result.");
        }
        if (result.changed()) {
            return EditResult.committed(result.value().orElse(0));
        }
        if (result.successful()) {
            return EditResult.noChange();
        }
        if (innerFailure[0] != null) {
            return classifyEditFailure(innerFailure[0], result.outcome());
        }
        final String diagnostic = result.diagnosticId().orElse(result.outcome().name());
        if (result.outcome() == AuthoringTransactionOutcome.UNAVAILABLE) {
            return EditResult.unavailable(diagnostic);
        }
        if (result.outcome() == AuthoringTransactionOutcome.ROLLED_BACK) {
            return EditResult.rolledBack(diagnostic);
        }
        return EditResult.failed(diagnostic);
    }

    private static EditResult classifyEditFailure(
            final RuntimeException failure, final AuthoringTransactionOutcome outcome) {
        final String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        if (isCubism40InvertedConstraint(failure, message)) {
            return EditResult.unsupportedVersion(message);
        }
        if (failure instanceof SecurityException || isPermissionDeniedMessage(message)) {
            return EditResult.unavailable(message);
        }
        if (failure instanceof UnsupportedOperationException || outcome == AuthoringTransactionOutcome.UNAVAILABLE) {
            return EditResult.unavailable(message);
        }
        if (outcome == AuthoringTransactionOutcome.ROLLED_BACK) {
            return EditResult.rolledBack(message);
        }
        return EditResult.failed(message);
    }

    private static boolean isCubism40InvertedConstraint(final RuntimeException failure, final String message) {
        if (!(failure instanceof UnsupportedOperationException)) {
            return false;
        }
        final String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("cub3-2528") || (lower.contains("4.0") && lower.contains("invert"));
    }

    private static boolean isPermissionDeniedMessage(final String message) {
        final String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("permission") || lower.contains("unauthorized") || lower.contains("denied");
    }

    private static ModelSelectionResult classifySelectionFailure(final RuntimeException failure) {
        final String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        if (failure instanceof SecurityException || isPermissionDeniedMessage(message)) {
            return ModelSelectionResult.denied(message);
        }
        return ModelSelectionResult.unavailable(message);
    }

    private static List<ArtMeshId> resolveMaskIds(final DrawableIndex index, final List<String> maskGuids) {
        final List<ArtMeshId> ids = new ArrayList<>(maskGuids.size());
        for (String maskGuid : maskGuids) {
            ids.add(index.requireByGuidOrId(maskGuid).id());
        }
        return ids;
    }

    private ModelSelectionService selectionService() {
        try {
            final PluginServiceDirectory directory = context.services();
            if (directory == null) {
                return ModelSelectionService.unavailable();
            }
            return directory.find(ModelSelectionService.class).orElse(ModelSelectionService.unavailable());
        } catch (RuntimeException unavailable) {
            return ModelSelectionService.unavailable();
        }
    }

    private CubismFacade cubismFacade() {
        try {
            return context.cubism();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static AuthoringTransactionService authoringTransactions(final CubismFacade cubism) {
        try {
            return cubism.authoringTransactions();
        } catch (RuntimeException unavailable) {
            return AuthoringTransactionService.unavailable();
        }
    }

    private static CubismModelAccess modelAccess(final CubismFacade cubism) {
        try {
            return cubism.model();
        } catch (RuntimeException unavailable) {
            return CubismModelAccess.unavailable();
        }
    }

    @FunctionalInterface
    private interface ModelEditWork {
        int apply(CubismModel model);
    }

    private static final class DrawableIndex {
        private final Map<String, Drawable> byGuid;
        private final Map<String, Drawable> byId;

        private DrawableIndex(final Map<String, Drawable> byGuid, final Map<String, Drawable> byId) {
            this.byGuid = byGuid;
            this.byId = byId;
        }

        private static DrawableIndex of(final CubismModel model) {
            final Map<String, Drawable> byGuid = new LinkedHashMap<>();
            final Map<String, Drawable> byId = new LinkedHashMap<>();
            final List<Drawable> drawables = model.drawables().all();
            for (Drawable drawable : drawables) {
                if (drawable == null) {
                    continue;
                }
                try {
                    final String guid = drawable.guid();
                    if (guid != null && !guid.isBlank()) {
                        byGuid.putIfAbsent(guid, drawable);
                    }
                } catch (RuntimeException ignored) {
                    // Fallback to ArtMeshId lookup when guid() is unavailable in a stub.
                }
                final ArtMeshId id = drawable.id();
                if (id != null && !id.value().isBlank()) {
                    byId.putIfAbsent(id.value(), drawable);
                }
            }
            return new DrawableIndex(byGuid, byId);
        }

        private Drawable require(final ClipMaskRecord record) {
            final Drawable byGuidMatch = byGuid.get(record.guid());
            if (byGuidMatch != null) {
                return byGuidMatch;
            }
            if (!record.id().isBlank()) {
                final Drawable byIdMatch = byId.get(record.id());
                if (byIdMatch != null) {
                    return byIdMatch;
                }
            }
            final Drawable fallback = byId.get(record.guid());
            if (fallback != null) {
                return fallback;
            }
            throw new IllegalStateException("ArtMesh is not present in the active model: " + record.displayName());
        }

        private Drawable requireByGuidOrId(final String key) {
            final Drawable byGuidMatch = byGuid.get(key);
            if (byGuidMatch != null) {
                return byGuidMatch;
            }
            final Drawable byIdMatch = byId.get(key);
            if (byIdMatch != null) {
                return byIdMatch;
            }
            throw new IllegalStateException("Mask ArtMesh is not present in the active model: " + key);
        }
    }

    /** Outcome status for a clip-mask authoring operation. */
    public enum EditStatus {
        /** One or more edits committed inside an authoring transaction. */
        COMMITTED,
        /** Operation was a no-op and left model state unchanged. */
        NO_CHANGE,
        /** Authoring or model service is unavailable, unauthorized, or no active model is open. */
        UNAVAILABLE,
        /** Enabling inverted masks requires a Cubism 4.0+ model target. */
        UNSUPPORTED_VERSION,
        /** Transaction failed and rolled back cleanly. */
        ROLLED_BACK,
        /** Operation failed without committing. */
        FAILED
    }

    /**
     * Typed outcome of one clip-mask authoring operation.
     *
     * @param status terminal status
     * @param affectedCount number of ArtMeshes modified
     * @param detail optional human-readable diagnostic detail
     */
    public record EditResult(EditStatus status, int affectedCount, String detail) {
        /**
         * Creates a validated {@code EditResult}.
         *
         * @param status terminal status
         * @param affectedCount number of ArtMeshes modified
         * @param detail optional human-readable diagnostic detail
         */
        public EditResult {
            status = Objects.requireNonNull(status, "status");
            if (affectedCount < 0) {
                throw new IllegalArgumentException("affectedCount must not be negative");
            }
            detail = detail == null ? "" : detail;
        }

        /** @return {@code true} when model state changed and committed */
        public boolean isCommitted() {
            return status == EditStatus.COMMITTED;
        }

        static EditResult committed(final int affectedCount) {
            return new EditResult(EditStatus.COMMITTED, affectedCount, "");
        }

        static EditResult noChange() {
            return new EditResult(EditStatus.NO_CHANGE, 0, "");
        }

        static EditResult unavailable(final String detail) {
            return new EditResult(EditStatus.UNAVAILABLE, 0, detail);
        }

        static EditResult unsupportedVersion(final String detail) {
            return new EditResult(EditStatus.UNSUPPORTED_VERSION, 0, detail);
        }

        static EditResult rolledBack(final String detail) {
            return new EditResult(EditStatus.ROLLED_BACK, 0, detail);
        }

        static EditResult failed(final String detail) {
            return new EditResult(EditStatus.FAILED, 0, detail);
        }
    }
}
