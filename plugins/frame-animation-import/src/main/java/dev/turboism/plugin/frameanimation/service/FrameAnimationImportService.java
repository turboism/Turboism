package dev.turboism.plugin.frameanimation.service;

import dev.turboism.plugin.frameanimation.domain.AtlasFrame;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportPlan;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportResult;
import dev.turboism.plugin.frameanimation.domain.FrameItem;
import dev.turboism.plugin.frameanimation.domain.FrameSource;
import dev.turboism.plugin.frameanimation.slice.FrameImageProcessor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables.SourceGeometryRequest;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * High-level orchestration service for frame animation import within an atomic authoring transaction.
 */
public final class FrameAnimationImportService {

    private final PluginLogger logger;

    public FrameAnimationImportService() {
        this(null);
    }

    public FrameAnimationImportService(final PluginLogger logger) {
        this.logger = logger;
    }

    /**
     * Executes the frame animation import plan atomically inside an authoring transaction.
     *
     * @param model active Cubism model
     * @param plan validated import plan
     * @param transactions authoring transaction coordinator
     * @return transaction result containing the FrameAnimationImportResult
     */
    public AuthoringTransactionResult<FrameAnimationImportResult> execute(
            final CubismModel model,
            final FrameAnimationImportPlan plan,
            final AuthoringTransactionService transactions) {
        return execute(model, plan, transactions, FrameProgress.NONE);
    }

    public AuthoringTransactionResult<FrameAnimationImportResult> execute(
            final CubismModel model,
            final FrameAnimationImportPlan plan,
            final AuthoringTransactionService transactions,
            final FrameProgress progress) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(transactions, "transactions");

        final AuthoringTransactionOptions options =
                AuthoringTransactionOptions.of("Import Frame Animation: " + plan.partName());

        final int total = plan.frames().size();
        progress.update(FrameProgress.Stage.MESHES, FrameProgress.START, total);
        final var result = transactions.execute(options, () -> assemble(model, plan, transactions, progress));
        if (result.outcome() == AuthoringTransactionOutcome.COMMITTED) {
            progress.update(FrameProgress.Stage.DONE, total, total);
        }
        return result;
    }

    private static final String PHASE_TIMING = "Frame import milliseconds: meshes=%d bindings=%d";
    private static final String FRAME_LABEL = "frame_%d_%s";

    private FrameAnimationImportResult assemble(
            final CubismModel model, final FrameAnimationImportPlan plan,
            final AuthoringTransactionService transactions, final FrameProgress progress) {
        final long started = System.nanoTime();
        if (logger != null) {
            logger.info("Starting frame animation import: " + plan.partName() + " ("
                    + plan.frames().size() + " frames)");
        }

        // 1. Create container Part for all frame meshes
        final Part part = model.parts().create(plan.partName(), null, -1);

        // Determine placement center on canvas (auto-center to model canvas center if 0,0)
        float targetCenterX = plan.centerX();
        float targetCenterY = plan.centerY();
        if (targetCenterX == 0f && targetCenterY == 0f) {
            try {
                final var canvas = model.canvas();
                targetCenterX = canvas.widthPixels() / 2.0f - canvas.originXPixels();
                targetCenterY = canvas.heightPixels() / 2.0f - canvas.originYPixels();
            } catch (Exception e) {
                // Fallback to (0, 0) if canvas metrics are unexposed
            }
        }

        final var parent = Optional.of(part.id());
        final var requests = new ArrayList<SourceGeometryRequest>(plan.frames().size());
        for (final FrameSource frame : plan.frames()) {

            // Construct normalized source geometry matching image dimensions (eliminating phase shift)
            final ArtMeshGeometry sourceGeometry = frame instanceof AtlasFrame tile
                    ? FrameMeshAssembler.atlasGeometry(tile, plan.flipVertical())
                    : FrameMeshAssembler.createSourceGeometry(frame.width(), frame.height(), plan.flipVertical());

            // Calculate visible canvas coordinates centered on model canvas
            final List<Point2> defaultPositions = FrameMeshAssembler.createDefaultPositions(
                    frame.width(), frame.height(), plan.anchor(), targetCenterX, targetCenterY);

            requests.add(new SourceGeometryRequest(frame.name(), parent, sourceGeometry, defaultPositions));
        }
        final List<Drawable> createdMeshes = model.drawables().createManyWithSourceGeometry(requests);
        final var createdMeshIds = createdMeshes.stream().map(Drawable::id).toList();
        final int total = plan.frames().size();
        progress.update(FrameProgress.Stage.TEXTURES, FrameProgress.START, total);
        final var textures = model.textures();
        final var images = plan.frames().stream().filter(AtlasFrame.class::isInstance)
                .map(AtlasFrame.class::cast).map(AtlasFrame::page).distinct().toList();
        final Runnable bind = () -> {
            final var pages = new IdentityHashMap<AuthorizedImageContent, ModelImageId>();
            int bound = FrameProgress.START;
            for (final FrameSource frame : plan.frames()) {
                bindTexture(textures, frame, createdMeshIds.get(bound), pages);
                progress.update(FrameProgress.Stage.TEXTURES, ++bound, total);
            }
        };
        if (images.size() > SINGLE_PAGE) textures.withImagePredecode(images, bind);
        else bind.run();

        final long assembled = System.nanoTime();
        progress.update(FrameProgress.Stage.KEYS, FrameProgress.START, total);
        final Parameter parameter = FrameKeyformBinder.getOrCreateParameter(model, plan.parameterConfig());
        FrameKeyformBinder.bindFrameOpacities(
                model, parameter, createdMeshes, plan.displayStrategy(), plan.bindingMode(),
                work -> transactions.batchStoredSourceWrites(() -> {
                    createdMeshes.forEach(mesh -> mesh.setDrawOrder(plan.drawOrder()));
                    work.run();
                }), progress);
        progress.update(FrameProgress.Stage.COMMIT, total, total);

        if (logger != null) {
            final var nanos = java.util.concurrent.TimeUnit.NANOSECONDS;
            logger.info(PHASE_TIMING.formatted(
                    nanos.toMillis(assembled - started), nanos.toMillis(System.nanoTime() - assembled)));
            logger.info("Frame animation import finished: created " + createdMeshes.size() + " meshes bound to "
                    + parameter.id().value());
        }

        return new FrameAnimationImportResult(
                part.id(), parameter.id(), createdMeshIds, plan.frames().size());
    }

    private static final int SINGLE_PAGE = 1;

    private static void bindTexture(
            final ModelTextures textures,
            final FrameSource frame,
            final ArtMeshId target,
            final IdentityHashMap<AuthorizedImageContent, ModelImageId> pages) {
        if (frame instanceof FrameItem item) {
            final String label = FRAME_LABEL.formatted(item.index(), item.name());
            textures.registerImageAndBind(FrameImageProcessor.toAuthorizedImage(item.image(), label), target);
            return;
        }
        final AuthorizedImageContent page = ((AtlasFrame) frame).page();
        final ModelImageId existing = pages.get(page);
        if (existing == null) {
            pages.put(page, textures.registerImageAndBind(page, target).modelImageId());
        } else {
            textures.bindModelImage(existing, target);
        }
    }
}
