package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers.CalculationOrderEntry;
import dev.turboism.sdk.cubism.model.ParameterControllers.CalculationOrderUpdate;
import dev.turboism.sdk.cubism.model.ParameterControllers.ControllerSpec;
import dev.turboism.sdk.cubism.model.ParameterControllers.PointPosition;
import dev.turboism.sdk.cubism.model.ParameterControllers.PointSpec;
import dev.turboism.sdk.cubism.model.ParameterControllers.PreviewBakeResult;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Native Parameter Controller authoring and query b. */
public final class NativeParameterControllerBridge implements ParameterControllerBridgeOperations {

    private final ParameterControllerContext context;
    private final ParameterControllerReadSupport readSupport;
    private final ParameterControllerWriteDispatchSupport writeDispatchSupport;

    /**
     * Creates a new native parameter controller bridge bound to the given resolver.
     * @param resolver verified member resolver
     */
    public NativeParameterControllerBridge(VerifiedMemberResolver resolver) {
        this.context = new ParameterControllerContext(resolver);
        final ParameterControllerHostSupport hostSupport = new ParameterControllerHostSupport(context);
        final ParameterControllerBakeAndCacheOps bakeAndCacheOps = new ParameterControllerBakeAndCacheOps(hostSupport);
        this.readSupport = new ParameterControllerReadSupport(hostSupport, bakeAndCacheOps);
        final ParameterControllerPointOps pointOps = new ParameterControllerPointOps(hostSupport);
        final ParameterControllerLineOps lineOps = new ParameterControllerLineOps(hostSupport);
        final ParameterControllerCrudAndOrderOps crudAndOrderOps = new ParameterControllerCrudAndOrderOps(hostSupport);
        final ParameterControllerWriteExecutor writeExecutor =
                new ParameterControllerWriteExecutor(hostSupport, readSupport, pointOps, lineOps, crudAndOrderOps);
        this.writeDispatchSupport = new ParameterControllerWriteDispatchSupport(
                hostSupport, pointOps, lineOps, crudAndOrderOps, writeExecutor);
    }

    GeneratedParameterControllerCallSites handles() {
        return context.handles();
    }

    @Override
    public void close() {
        context.close();
    }

    @Override
    public boolean isParamCtrlSupportedTrack(Object track) {
        return readSupport.isParamCtrlSupportedTrack(track);
    }

    @Override
    public List<ParameterControllerMarker> listControllers(Object src) {
        return readSupport.listControllers(src);
    }

    @Override
    public List<ParameterControllerMarker> listControllersForTrack(Object track) {
        return readSupport.listControllersForTrack(track);
    }

    @Override
    public List<ParameterControllerPoint> listPoints(Object src) {
        return readSupport.listPoints(src);
    }

    @Override
    public List<ParameterControllerPoint> listPointsForTrack(Object track) {
        return readSupport.listPointsForTrack(track);
    }

    @Override
    public PreviewBakeResult bake(
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model) {
        return readSupport.bake(guard, coord, rt, id, src, model);
    }

    @Override
    public PreviewBakeResult bake(
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            Collection<String> headGuids) {
        return readSupport.bake(guard, coord, rt, id, src, model, headGuids);
    }

    @Override
    public PreviewBakeResult previewBake(
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model) {
        return readSupport.previewBake(guard, coord, rt, id, src, model);
    }

    @Override
    public PreviewBakeResult previewBakeForScene(
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object model) {
        return readSupport.previewBakeForScene(guard, coord, rt, id, scene, model);
    }

    @Override
    public PreviewBakeResult previewBakeForScene(
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object model,
            Runnable onBaked) {
        return readSupport.previewBakeForScene(guard, coord, rt, id, scene, model, onBaked);
    }

    @Override
    public PreviewBakeResult bakeForScene(
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object model,
            Collection<String> headGuids,
            Runnable onBaked) {
        return readSupport.bakeForScene(guard, coord, rt, id, scene, model, headGuids, onBaked);
    }

    @Override
    public boolean hasPreviewCacheForFrame(Object src, int frame) {
        return readSupport.hasPreviewCacheForFrame(src, frame);
    }

    @Override
    public boolean hasPreviewCacheForFrameForScene(Object scene, int frame) {
        return readSupport.hasPreviewCacheForFrameForScene(scene, frame);
    }

    @Override
    public int countPreviewCachedFrames(Object src, int start, int end) {
        return readSupport.countPreviewCachedFrames(src, start, end);
    }

    @Override
    public int countPreviewCachedFramesForScene(Object scene, int start, int end) {
        return readSupport.countPreviewCachedFramesForScene(scene, start, end);
    }

    @Override
    public boolean refreshPreviewCache(EditorModelGuard guard, final String id, final Object src, final Object model) {
        return readSupport.refreshPreviewCache(guard, id, src, model);
    }

    @Override
    public boolean refreshPreviewCacheForScene(
            EditorModelGuard guard, final String id, final Object scene, final Object model) {
        return readSupport.refreshPreviewCacheForScene(guard, id, scene, model);
    }

    @Override
    public void clearPreviewCache(EditorModelGuard guard, final String id, final Object src, final Object model) {
        readSupport.clearPreviewCache(guard, id, src, model);
    }

    @Override
    public void clearPreviewCacheForScene(
            EditorModelGuard guard, final String id, final Object scene, final Object model) {
        readSupport.clearPreviewCacheForScene(guard, id, scene, model);
    }

    @Override
    public String exportJson(Object src) {
        return readSupport.exportJson(src);
    }

    @Override
    public String exportJsonForTrack(Object track) {
        return readSupport.exportJsonForTrack(track);
    }

    @Override
    public List<CalculationOrderEntry> calculationOrder(Object src) {
        return readSupport.calculationOrder(src);
    }

    @Override
    public List<CalculationOrderEntry> calculationOrderForScene(Object scene) {
        return readSupport.calculationOrderForScene(scene);
    }

    @Override
    public String upsertPoint(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object src, Object model, PointSpec spec) {
        return writeDispatchSupport.upsertPoint(guard, rt, id, src, model, spec);
    }

    @Override
    public String upsertPointForTrack(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object track, Object model, PointSpec spec) {
        return writeDispatchSupport.upsertPointForTrack(guard, rt, id, track, model, spec);
    }

    @Override
    public void movePoint(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String guid,
            PointPosition pos) {
        writeDispatchSupport.movePoint(guard, rt, id, src, model, guid, pos);
    }

    @Override
    public void movePointForTrack(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object track,
            Object model,
            String guid,
            PointPosition pos) {
        writeDispatchSupport.movePointForTrack(guard, rt, id, track, model, guid, pos);
    }

    @Override
    public void removePoint(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object src, Object model, String guid) {
        writeDispatchSupport.removePoint(guard, rt, id, src, model, guid);
    }

    @Override
    public void removePointForTrack(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object track, Object model, String guid) {
        writeDispatchSupport.removePointForTrack(guard, rt, id, track, model, guid);
    }

    @Override
    public void upsertController(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            ControllerSpec spec) {
        writeDispatchSupport.upsertController(guard, rt, id, src, model, spec);
    }

    @Override
    public void upsertControllerForTrack(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            ControllerSpec spec) {
        writeDispatchSupport.upsertControllerForTrack(guard, rt, id, scene, track, model, spec);
    }

    @Override
    public void removeController(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object src, Object model, String markerId) {
        writeDispatchSupport.removeController(guard, rt, id, src, model, markerId);
    }

    @Override
    public void removeControllerForTrack(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String markerId) {
        writeDispatchSupport.removeControllerForTrack(guard, rt, id, scene, track, model, markerId);
    }

    @Override
    public void importJson(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object src, Object model, String json) {
        writeDispatchSupport.importJson(guard, rt, id, src, model, json);
    }

    @Override
    public void importJsonForTrack(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object track, Object model, String json) {
        writeDispatchSupport.importJsonForTrack(guard, rt, id, track, model, json);
    }

    @Override
    public String convertToLineController(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String startGuid,
            String endGuid) {
        return writeDispatchSupport.convertToLineController(guard, rt, id, src, model, startGuid, endGuid);
    }

    @Override
    public String convertToLineControllerForTrack(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String startGuid,
            String endGuid) {
        return writeDispatchSupport.convertToLineControllerForTrack(
                guard, rt, id, scene, track, model, startGuid, endGuid);
    }

    @Override
    public List<String> splitLineController(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object src, Object model, String lineGuid) {
        return writeDispatchSupport.splitLineController(guard, rt, id, src, model, lineGuid);
    }

    @Override
    public List<String> splitLineControllerForTrack(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String lineGuid) {
        return writeDispatchSupport.splitLineControllerForTrack(guard, rt, id, scene, track, model, lineGuid);
    }

    @Override
    public String reverseLineControllerDirection(
            EditorModelGuard guard, PhysicsAuthoringRuntime rt, String id, Object src, Object model, String lineGuid) {
        return writeDispatchSupport.reverseLineControllerDirection(guard, rt, id, src, model, lineGuid);
    }

    @Override
    public String reverseLineControllerDirectionForTrack(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String lineGuid) {
        return writeDispatchSupport.reverseLineControllerDirectionForTrack(
                guard, rt, id, scene, track, model, lineGuid);
    }

    @Override
    public void setCalculationOrder(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            List<CalculationOrderUpdate> order) {
        writeDispatchSupport.setCalculationOrder(guard, rt, id, src, model, order);
    }

    @Override
    public void setCalculationOrderForScene(
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object model,
            List<CalculationOrderUpdate> order) {
        writeDispatchSupport.setCalculationOrderForScene(guard, rt, id, scene, model, order);
    }

    private static <T> T withBridge(
            VerifiedMemberResolver resolver, Function<NativeParameterControllerBridge, T> action) {
        try (var b = new NativeParameterControllerBridge(resolver)) {
            return action.apply(b);
        }
    }

    private static void runWithBridge(
            VerifiedMemberResolver resolver, Consumer<NativeParameterControllerBridge> action) {
        try (var b = new NativeParameterControllerBridge(resolver)) {
            action.accept(b);
        }
    }

    /**
     * Checks whether the given native animation track supports Parameter Controllers.
     * @param resolver verified member resolver
     * @param track native track object
     * @return {@code true} if supported
     */
    public static boolean isParamCtrlSupportedTrack(VerifiedMemberResolver resolver, Object track) {
        return withBridge(resolver, b -> b.isParamCtrlSupportedTrack(track));
    }

    /**
     * Lists Parameter Controller markers for the active model.
     * @param resolver verified member resolver
     * @param src model source
     * @return immutable list of markers
     */
    public static List<ParameterControllerMarker> listControllers(VerifiedMemberResolver resolver, final Object src) {
        return withBridge(resolver, b -> b.listControllers(src));
    }

    /**
     * Lists Parameter Controller markers for a specific animation track.
     * @param resolver verified member resolver
     * @param track native animation track
     * @return immutable list of markers
     */
    public static List<ParameterControllerMarker> listControllersForTrack(
            VerifiedMemberResolver resolver, final Object track) {
        return withBridge(resolver, b -> b.listControllersForTrack(track));
    }

    /**
     * Lists Parameter Controller points for the active model.
     * @param resolver verified member resolver
     * @param src model source
     * @return immutable list of points
     */
    public static List<ParameterControllerPoint> listPoints(VerifiedMemberResolver resolver, final Object src) {
        return withBridge(resolver, b -> b.listPoints(src));
    }

    /**
     * Lists Parameter Controller points for a specific animation track.
     * @param resolver verified member resolver
     * @param track native animation track
     * @return immutable list of points
     */
    public static List<ParameterControllerPoint> listPointsForTrack(
            VerifiedMemberResolver resolver, final Object track) {
        return withBridge(resolver, b -> b.listPointsForTrack(track));
    }

    /**
     * Runs headless permanent bake for the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param coord authoring coordinator
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @return bake result
     */
    public static PreviewBakeResult previewBake(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            EditorAuthoringTransactionCoordinator coord,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model) {
        return withBridge(resolver, b -> b.bake(guard, coord, rt, id, src, model));
    }

    /**
     * Upserts a Parameter Controller point on the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param spec point specification
     * @return point GUID
     */
    public static String upsertPoint(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            PointSpec spec) {
        return withBridge(resolver, b -> b.upsertPoint(guard, rt, id, src, model, spec));
    }

    /**
     * Upserts a Parameter Controller point on a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param track native animation track
     * @param model native model
     * @param spec point specification
     * @return point GUID
     */
    public static String upsertPointForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object track,
            Object model,
            PointSpec spec) {
        return withBridge(resolver, b -> b.upsertPointForTrack(guard, rt, id, track, model, spec));
    }

    /**
     * Moves a Parameter Controller point on the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param guid point GUID
     * @param pos target pos
     */
    public static void movePoint(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String guid,
            PointPosition pos) {
        runWithBridge(resolver, b -> b.movePoint(guard, rt, id, src, model, guid, pos));
    }

    /**
     * Moves a Parameter Controller point on a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param track native animation track
     * @param model native model
     * @param guid point GUID
     * @param pos target pos
     */
    public static void movePointForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object track,
            Object model,
            String guid,
            PointPosition pos) {
        runWithBridge(resolver, b -> b.movePointForTrack(guard, rt, id, track, model, guid, pos));
    }

    /**
     * Removes a Parameter Controller point on the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param guid point GUID
     */
    public static void removePoint(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String guid) {
        runWithBridge(resolver, b -> b.removePoint(guard, rt, id, src, model, guid));
    }

    /**
     * Removes a Parameter Controller point on a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param track native animation track
     * @param model native model
     * @param guid point GUID
     */
    public static void removePointForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object track,
            Object model,
            String guid) {
        runWithBridge(resolver, b -> b.removePointForTrack(guard, rt, id, track, model, guid));
    }

    /**
     * Exports Parameter Controllers JSON for the active model.
     * @param resolver verified member resolver
     * @param src model source
     * @return serialized JSON
     */
    public static String exportJson(VerifiedMemberResolver resolver, Object src) {
        return withBridge(resolver, b -> b.exportJson(src));
    }

    /**
     * Exports Parameter Controllers JSON for a specific animation track.
     * @param resolver verified member resolver
     * @param track native animation track
     * @return serialized JSON
     */
    public static String exportJsonForTrack(VerifiedMemberResolver resolver, Object track) {
        return withBridge(resolver, b -> b.exportJsonForTrack(track));
    }

    /**
     * Upserts a Parameter Controller marker on the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param spec controller specification
     */
    public static void upsertController(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            ControllerSpec spec) {
        runWithBridge(resolver, b -> b.upsertController(guard, rt, id, src, model, spec));
    }

    /**
     * Upserts a Parameter Controller marker on a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param scene native scene
     * @param track native animation track
     * @param model native model
     * @param spec controller specification
     */
    public static void upsertControllerForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            ControllerSpec spec) {
        runWithBridge(resolver, b -> b.upsertControllerForTrack(guard, rt, id, scene, track, model, spec));
    }

    /**
     * Removes a Parameter Controller marker from the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param markerId marker GUID
     */
    public static void removeController(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String markerId) {
        runWithBridge(resolver, b -> b.removeController(guard, rt, id, src, model, markerId));
    }

    /**
     * Removes a Parameter Controller marker from a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param scene native scene
     * @param track native animation track
     * @param model native model
     * @param markerId marker GUID
     */
    public static void removeControllerForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String markerId) {
        runWithBridge(resolver, b -> b.removeControllerForTrack(guard, rt, id, scene, track, model, markerId));
    }

    /**
     * Imports Parameter Controllers JSON into the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param json JSON payload
     */
    public static void importJson(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String json) {
        runWithBridge(resolver, b -> b.importJson(guard, rt, id, src, model, json));
    }

    /**
     * Imports Parameter Controllers JSON into a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param track native animation track
     * @param model native model
     * @param json JSON payload
     */
    public static void importJsonForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object track,
            Object model,
            String json) {
        runWithBridge(resolver, b -> b.importJsonForTrack(guard, rt, id, track, model, json));
    }

    /**
     * Converts two single-point controllers on the active model into a line controller.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param startGuid start controller GUID
     * @param endGuid end controller GUID
     * @return created line controller GUID
     */
    public static String convertToLineController(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String startGuid,
            String endGuid) {
        return withBridge(resolver, b -> b.convertToLineController(guard, rt, id, src, model, startGuid, endGuid));
    }

    /**
     * Converts two single-point controllers on a specific animation track into a line controller.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param scene native scene
     * @param track native animation track
     * @param model native model
     * @param startGuid start controller GUID
     * @param endGuid end controller GUID
     * @return created line controller GUID
     */
    public static String convertToLineControllerForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String startGuid,
            String endGuid) {
        return withBridge(
                resolver,
                b -> b.convertToLineControllerForTrack(guard, rt, id, scene, track, model, startGuid, endGuid));
    }

    /**
     * Splits a line controller on the active model into two single-point controllers.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param lineGuid line controller GUID
     * @return created single-point controller GUIDs
     */
    public static List<String> splitLineController(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String lineGuid) {
        return withBridge(resolver, b -> b.splitLineController(guard, rt, id, src, model, lineGuid));
    }

    /**
     * Splits a line controller on a specific animation track into two single-point controllers.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param scene native scene
     * @param track native animation track
     * @param model native model
     * @param lineGuid line controller GUID
     * @return created single-point controller GUIDs
     */
    public static List<String> splitLineControllerForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String lineGuid) {
        return withBridge(resolver, b -> b.splitLineControllerForTrack(guard, rt, id, scene, track, model, lineGuid));
    }

    /**
     * Reverses a line controller's direction on the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param lineGuid line controller GUID
     * @return replacement line controller GUID
     */
    public static String reverseLineControllerDirection(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            String lineGuid) {
        return withBridge(resolver, b -> b.reverseLineControllerDirection(guard, rt, id, src, model, lineGuid));
    }

    /**
     * Reverses a line controller's direction on a specific animation track.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param scene native scene
     * @param track native animation track
     * @param model native model
     * @param lineGuid line controller GUID
     * @return replacement line controller GUID
     */
    public static String reverseLineControllerDirectionForTrack(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object track,
            Object model,
            String lineGuid) {
        return withBridge(
                resolver, b -> b.reverseLineControllerDirectionForTrack(guard, rt, id, scene, track, model, lineGuid));
    }

    /**
     * Lists Parameter Controller calculation order entries for the active model.
     * @param resolver verified member resolver
     * @param src model source
     * @return immutable list of calculation order entries
     */
    public static List<CalculationOrderEntry> calculationOrder(VerifiedMemberResolver resolver, final Object src) {
        return withBridge(resolver, b -> b.calculationOrder(src));
    }

    /**
     * Lists Parameter Controller calculation order entries for a specific animation scene.
     * @param resolver verified member resolver
     * @param scene native scene
     * @return immutable list of calculation order entries
     */
    public static List<CalculationOrderEntry> calculationOrderForScene(
            VerifiedMemberResolver resolver, final Object scene) {
        return withBridge(resolver, b -> b.calculationOrderForScene(scene));
    }

    /**
     * Updates Parameter Controller calculation order for the active model.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param src model source
     * @param model native model
     * @param order requested updates
     */
    public static void setCalculationOrder(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object src,
            Object model,
            List<CalculationOrderUpdate> order) {
        runWithBridge(resolver, b -> b.setCalculationOrder(guard, rt, id, src, model, order));
    }

    /**
     * Updates Parameter Controller calculation order for a specific animation scene.
     * @param resolver verified member resolver
     * @param guard model guard
     * @param rt authoring runtime
     * @param id document id
     * @param scene native scene
     * @param model native model
     * @param order requested updates
     */
    public static void setCalculationOrderForScene(
            VerifiedMemberResolver resolver,
            EditorModelGuard guard,
            PhysicsAuthoringRuntime rt,
            String id,
            Object scene,
            Object model,
            List<CalculationOrderUpdate> order) {
        runWithBridge(resolver, b -> b.setCalculationOrderForScene(guard, rt, id, scene, model, order));
    }
}
