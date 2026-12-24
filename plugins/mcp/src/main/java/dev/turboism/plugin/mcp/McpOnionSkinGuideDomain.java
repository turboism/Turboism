package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.guide.GuideImageId;
import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest;
import dev.turboism.sdk.cubism.guide.ModelGuideImageService;
import dev.turboism.sdk.cubism.guide.ModelGuideImageTransform;
import dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate;
import dev.turboism.sdk.cubism.onionskin.OnionSkinColor;
import dev.turboism.sdk.cubism.onionskin.OnionSkinDisplayTarget;
import dev.turboism.sdk.cubism.onionskin.OnionSkinFrameSideSettings;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerDirection;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState;
import dev.turboism.sdk.cubism.onionskin.OnionSkinService;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSettingsPatch;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot;
import dev.turboism.sdk.cubism.onionskin.OnionSkinView;
import dev.turboism.sdk.cubism.onionskin.OnionSkinViewSettings;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exposes Cubism Editor Onion Skin controls and Model Guide Image operations over MCP without
 * leaking host filesystem paths.
 */
final class McpOnionSkinGuideDomain {

    static final String ONION_SKIN_GET = "turboism.onionskin.get";
    static final String ONION_SKIN_CONFIGURE = "turboism.onionskin.configure";
    static final String ONION_SKIN_MARKERS = "turboism.onionskin.markers";
    static final String GUIDE_IMAGES_LIST = "turboism.guide_images.list";
    static final String GUIDE_IMAGES_IMPORT = "turboism.guide_images.import";
    static final String GUIDE_IMAGES_UPDATE = "turboism.guide_images.update";
    static final String GUIDE_IMAGES_REMOVE = "turboism.guide_images.remove";

    private static final int MAX_GUIDE_IMAGE_BYTES = 64 * 1024 * 1024;
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg");
    private static final List<String> VIEW_NAMES =
            Arrays.stream(OnionSkinView.values()).map(Enum::name).toList();
    private static final List<String> DISPLAY_TARGET_NAMES =
            Arrays.stream(OnionSkinDisplayTarget.values()).map(Enum::name).toList();
    private static final List<String> DIRECTION_NAMES =
            Arrays.stream(OnionSkinMarkerDirection.values()).map(Enum::name).toList();

    private static final String NAME_KEY = "name";
    private static final String TITLE_KEY = "title";
    private static final String DESCRIPTION_KEY = "description";
    private static final String INPUT_KEY = "inputSchema";
    private static final String OUTPUT_KEY = "outputSchema";
    private static final String ANNOTATIONS_KEY = "annotations";
    private static final String OK = "ok";
    private static final String AVAILABILITY = "availability";
    private static final String AVAILABLE = "AVAILABLE";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String CODE = "code";
    private static final String MESSAGE = "message";
    private static final String CONTENT = "content";
    private static final String TYPE = "type";
    private static final String TEXT = "text";
    private static final String STRUCTURED = "structuredContent";
    private static final String IS_ERROR = "isError";

    private static final String SUCCESS = "OK";
    private static final String INVALID = "INVALID_ARGUMENT";
    private static final String NOT_FOUND = "NOT_FOUND";
    private static final String DENIED = "PERMISSION_DENIED";
    private static final String GRANT_UNAVAILABLE = "GRANT_UNAVAILABLE";
    private static final String UNKNOWN = "OUTCOME_UNKNOWN";

    private static final String ONION_SKIN_UNAVAILABLE_MESSAGE = "The active host has no available Onion Skin service";
    private static final String ONION_SKIN_DENIED_MESSAGE = "The plugin lacks permission for Onion Skin operations";
    private static final String GUIDE_IMAGE_UNAVAILABLE_MESSAGE =
            "Model Guide Images require Cubism Editor 5.2.00 or later and an active modeling session";
    private static final String GUIDE_IMAGE_DENIED_MESSAGE =
            "The plugin lacks permission for Model Guide Image operations";

    private final CubismFacade cubism;
    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    McpOnionSkinGuideDomain(
            final CubismFacade cubism,
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.userFiles = Objects.requireNonNull(userFiles, "userFiles");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        onionSkinGetDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        execution,
                        this::getOnionSkin),
                McpRegisteredTool.typed(
                        onionSkinConfigureDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        execution,
                        this::configureOnionSkin),
                McpRegisteredTool.typed(
                        onionSkinMarkersDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        execution,
                        this::manageOnionSkinMarkers),
                McpRegisteredTool.typed(
                        guideImagesListDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        execution,
                        arguments -> listGuideImages()),
                McpRegisteredTool.typed(
                        guideImagesImportDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.DIRECT,
                        false,
                        execution,
                        this::importGuideImage),
                McpRegisteredTool.typed(
                        guideImagesUpdateDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        execution,
                        this::updateGuideImage),
                McpRegisteredTool.typed(
                        guideImagesRemoveDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        execution,
                        this::removeGuideImage)));
    }

    private Map<String, Object> getOnionSkin(final Map<String, Object> arguments) {
        final Object rawView = arguments.get("view");
        final OnionSkinView requestedView;
        if (rawView != null) {
            requestedView = parseView(rawView);
            if (requestedView == null) {
                return failure(INVALID, "Invalid Onion Skin view; expected MODELING, ANIMATION, or FORM_ANIMATION");
            }
        } else {
            requestedView = null;
        }
        try {
            final OnionSkinService service = cubism.onionSkin();
            final boolean available = service.isAvailable();
            final OnionSkinSnapshot snapshot = service.snapshot();
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put(OK, available);
            out.put(AVAILABILITY, available ? AVAILABLE : UNAVAILABLE);
            out.put(CODE, available ? SUCCESS : UNAVAILABLE);
            out.put(MESSAGE, available ? "Read Onion Skin state" : ONION_SKIN_UNAVAILABLE_MESSAGE);
            if (requestedView != null) {
                out.put("view", requestedView.name());
                out.put("settings", viewSettingsMap(snapshot.settingsFor(requestedView)));
            } else {
                out.put("snapshot", snapshotMap(snapshot));
            }
            return envelope(out);
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, ONION_SKIN_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, ONION_SKIN_UNAVAILABLE_MESSAGE);
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed reading Onion Skin state"));
        }
    }

    private Map<String, Object> configureOnionSkin(final Map<String, Object> arguments) {
        final OnionSkinView view = parseView(arguments.get("view"));
        if (view == null) {
            return failure(INVALID, "Supply a valid view: MODELING, ANIMATION, or FORM_ANIMATION");
        }
        final Boolean enabled = optionalBoolean(arguments.get("enabled"));
        if (arguments.containsKey("enabled") && enabled == null) {
            return failure(INVALID, "enabled must be a boolean");
        }
        final OnionSkinSettingsPatch patch;
        try {
            patch = parseSettingsPatch(arguments);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid Onion Skin settings patch"));
        }
        final boolean patchEmpty = patch.equals(OnionSkinSettingsPatch.empty());
        if (enabled == null && patchEmpty) {
            return failure(INVALID, "Supply enabled and/or at least one Onion Skin setting to update");
        }
        try {
            final OnionSkinService service = cubism.onionSkin();
            if (!service.isAvailable()) {
                return failure(UNAVAILABLE, ONION_SKIN_UNAVAILABLE_MESSAGE);
            }
            if (enabled != null && patchEmpty) {
                service.setEnabled(view, enabled);
                return envelope(properties(
                        entry(OK, true),
                        entry(AVAILABILITY, AVAILABLE),
                        entry(CODE, SUCCESS),
                        entry(MESSAGE, "Updated Onion Skin enabled state for " + view.name()),
                        entry("view", view.name()),
                        entry("settings", viewSettingsMap(service.settings(view)))));
            }
            final OnionSkinViewSettings updated = service.updateSettings(view, patch);
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, "Updated Onion Skin configuration for " + view.name()),
                    entry("view", view.name()),
                    entry("settings", viewSettingsMap(updated))));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, ONION_SKIN_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, ONION_SKIN_UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid Onion Skin configuration"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed updating Onion Skin configuration"));
        }
    }

    private Map<String, Object> manageOnionSkinMarkers(final Map<String, Object> arguments) {
        final String operation = nonBlankString(arguments.get("operation"));
        if (operation == null) {
            return failure(INVALID, "Supply operation: get, add, remove, lock, or navigate");
        }
        final String op = operation.toLowerCase(Locale.ROOT);
        try {
            final OnionSkinService service = cubism.onionSkin();
            if (!service.isAvailable()) {
                return failure(UNAVAILABLE, ONION_SKIN_UNAVAILABLE_MESSAGE);
            }
            return switch (op) {
                case "get" -> {
                    final OnionSkinMarkerState markers = service.markers();
                    yield envelope(properties(
                            entry(OK, true),
                            entry(AVAILABILITY, AVAILABLE),
                            entry(CODE, SUCCESS),
                            entry(MESSAGE, "Read Onion Skin markers"),
                            entry("markers", markerStateMap(markers))));
                }
                case "add" -> {
                    final Integer frame = optionalInt(arguments.get("frame"));
                    if (frame == null || frame < 0) {
                        yield failure(INVALID, "Supply a non-negative integer frame for operation=add");
                    }
                    final OnionSkinMarkerState markers = service.addMarker(frame);
                    yield envelope(properties(
                            entry(OK, true),
                            entry(AVAILABILITY, AVAILABLE),
                            entry(CODE, SUCCESS),
                            entry(MESSAGE, "Added Onion Skin marker at frame " + frame),
                            entry("markers", markerStateMap(markers))));
                }
                case "remove" -> {
                    final Integer frame = optionalInt(arguments.get("frame"));
                    if (frame == null || frame < 0) {
                        yield failure(INVALID, "Supply a non-negative integer frame for operation=remove");
                    }
                    final OnionSkinMarkerState markers = service.removeMarker(frame);
                    yield envelope(properties(
                            entry(OK, true),
                            entry(AVAILABILITY, AVAILABLE),
                            entry(CODE, SUCCESS),
                            entry(MESSAGE, "Removed Onion Skin marker at frame " + frame),
                            entry("markers", markerStateMap(markers))));
                }
                case "lock" -> {
                    final Boolean locked = optionalBoolean(arguments.get("locked"));
                    if (locked == null) {
                        yield failure(INVALID, "Supply a boolean locked value for operation=lock");
                    }
                    final OnionSkinMarkerState markers = service.setMarkersLocked(locked);
                    yield envelope(properties(
                            entry(OK, true),
                            entry(AVAILABILITY, AVAILABLE),
                            entry(CODE, SUCCESS),
                            entry(MESSAGE, locked ? "Locked Onion Skin markers" : "Unlocked Onion Skin markers"),
                            entry("markers", markerStateMap(markers))));
                }
                case "navigate" -> {
                    final OnionSkinMarkerDirection direction = parseDirection(arguments.get("direction"));
                    if (direction == null) {
                        yield failure(INVALID, "Supply direction NEXT or PREVIOUS for operation=navigate");
                    }
                    final Optional<Integer> target = service.navigateMarker(direction);
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put(OK, true);
                    out.put(AVAILABILITY, AVAILABLE);
                    out.put(CODE, SUCCESS);
                    out.put(
                            MESSAGE,
                            target.map(f -> "Navigated to Onion Skin marker at frame " + f)
                                    .orElse("No Onion Skin marker found in direction " + direction.name()));
                    out.put("direction", direction.name());
                    out.put("navigated", target.isPresent());
                    target.ifPresent(frame -> out.put("targetFrame", frame));
                    yield envelope(out);
                }
                default -> failure(INVALID, "Unsupported marker operation: " + operation);
            };
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, ONION_SKIN_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, ONION_SKIN_UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid Onion Skin marker arguments"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed executing Onion Skin marker operation"));
        }
    }

    private Map<String, Object> listGuideImages() {
        try {
            final ModelGuideImageService service = cubism.modelGuideImages();
            final boolean available = service.isAvailable();
            final List<Map<String, Object>> items = available
                    ? service.list().stream()
                            .map(McpOnionSkinGuideDomain::guideImageMap)
                            .toList()
                    : List.of();
            return envelope(properties(
                    entry(OK, available),
                    entry(AVAILABILITY, available ? AVAILABLE : UNAVAILABLE),
                    entry(CODE, available ? SUCCESS : UNAVAILABLE),
                    entry(MESSAGE, available ? "Listed Model Guide Images" : GUIDE_IMAGE_UNAVAILABLE_MESSAGE),
                    entry("guideImages", items)));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, GUIDE_IMAGE_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, GUIDE_IMAGE_UNAVAILABLE_MESSAGE);
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed listing Model Guide Images"));
        }
    }

    private Map<String, Object> importGuideImage(final Map<String, Object> arguments) {
        final String name = nonBlankString(arguments.get("name"));
        final String grantId = nonBlankString(arguments.get("grantId"));
        if (name == null || grantId == null) {
            return failure(INVALID, "Supply a nonblank name and a READ image grantId (png, jpg, or jpeg)");
        }
        final Boolean visibleObj = optionalBoolean(arguments.get("visible"));
        if (arguments.containsKey("visible") && visibleObj == null) {
            return failure(INVALID, "visible must be a boolean");
        }
        final boolean visible = visibleObj == null || visibleObj;
        final Float opacityObj = optionalFloat(arguments.get("opacity"));
        if (arguments.containsKey("opacity") && opacityObj == null) {
            return failure(INVALID, "opacity must be a number in [0.0, 1.0]");
        }
        final float opacity = opacityObj == null ? 1.0f : opacityObj;
        final ModelGuideImageTransform transform;
        try {
            transform = arguments.containsKey("transform")
                    ? parseTransform(arguments.get("transform"))
                    : ModelGuideImageTransform.identity();
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid guide image transform"));
        }
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease = grants.consume(session, grantId, UserFileMode.READ, IMAGE_EXTENSIONS)) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), MAX_GUIDE_IMAGE_BYTES));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                return failure(INVALID, "Failed to read authorized guide image payload");
            }
            final byte[] imageBytes = read.value().get();
            final ModelGuideImageImportRequest request =
                    new ModelGuideImageImportRequest(name, imageBytes, visible, opacity, transform);
            final ModelGuideImage imported =
                    execution.ui(() -> cubism.modelGuideImages().importImage(request));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, "Imported Model Guide Image"),
                    entry("guideImage", guideImageMap(imported))));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, GUIDE_IMAGE_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, GUIDE_IMAGE_UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid Model Guide Image import arguments"));
        } catch (IllegalStateException failure) {
            if (GRANT_UNAVAILABLE.equals(failure.getMessage())) {
                return failure(GRANT_UNAVAILABLE, "The requested file grant is absent, expired, or consumed");
            }
            return failure(UNKNOWN, safeMessage(failure, "Failed importing Model Guide Image"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed importing Model Guide Image"));
        }
    }

    private Map<String, Object> updateGuideImage(final Map<String, Object> arguments) {
        final String idRaw = nonBlankString(arguments.get("guideImageId"));
        if (idRaw == null) {
            return failure(INVALID, "Supply a nonblank guideImageId");
        }
        final Boolean visible = optionalBoolean(arguments.get("visible"));
        if (arguments.containsKey("visible") && visible == null) {
            return failure(INVALID, "visible must be a boolean");
        }
        final Float opacity = optionalFloat(arguments.get("opacity"));
        if (arguments.containsKey("opacity") && opacity == null) {
            return failure(INVALID, "opacity must be a number in [0.0, 1.0]");
        }
        final ModelGuideImageTransform transform;
        try {
            transform = arguments.containsKey("transform") ? parseTransform(arguments.get("transform")) : null;
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid guide image transform"));
        }
        final ModelGuideImageUpdate update;
        try {
            update = new ModelGuideImageUpdate(
                    Optional.ofNullable(visible), Optional.ofNullable(opacity), Optional.ofNullable(transform));
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid guide image update"));
        }
        if (update.visible().isEmpty()
                && update.opacity().isEmpty()
                && update.transform().isEmpty()) {
            return failure(INVALID, "Supply at least one property to update: visible, opacity, or transform");
        }
        try {
            final ModelGuideImageService service = cubism.modelGuideImages();
            if (!service.isAvailable()) {
                return failure(UNAVAILABLE, GUIDE_IMAGE_UNAVAILABLE_MESSAGE);
            }
            final GuideImageId id = GuideImageId.of(idRaw);
            final ModelGuideImage updated = (visible != null && opacity == null && transform == null)
                    ? service.setVisible(id, visible)
                    : service.update(id, update);
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, "Updated Model Guide Image"),
                    entry("guideImage", guideImageMap(updated))));
        } catch (NoSuchElementException failure) {
            return failure(NOT_FOUND, safeMessage(failure, "Model Guide Image not found"));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, GUIDE_IMAGE_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, GUIDE_IMAGE_UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid Model Guide Image update arguments"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed updating Model Guide Image"));
        }
    }

    private Map<String, Object> removeGuideImage(final Map<String, Object> arguments) {
        final String idRaw = nonBlankString(arguments.get("guideImageId"));
        if (idRaw == null) {
            return failure(INVALID, "Supply a nonblank guideImageId");
        }
        try {
            final ModelGuideImageService service = cubism.modelGuideImages();
            if (!service.isAvailable()) {
                return failure(UNAVAILABLE, GUIDE_IMAGE_UNAVAILABLE_MESSAGE);
            }
            final boolean removed = service.remove(GuideImageId.of(idRaw));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, removed ? "Removed Model Guide Image" : "Model Guide Image was not found"),
                    entry("guideImageId", idRaw),
                    entry("removed", removed)));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, GUIDE_IMAGE_DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, GUIDE_IMAGE_UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid guideImageId"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, "Failed removing Model Guide Image"));
        }
    }

    private static OnionSkinSettingsPatch parseSettingsPatch(final Map<String, Object> arguments) {
        final Boolean enabled = parseOptionalBoolField(arguments, "enabled");
        final OnionSkinDisplayTarget displayTarget =
                arguments.containsKey("displayTarget") ? requireDisplayTarget(arguments.get("displayTarget")) : null;
        final Integer frameInterval = parseOptionalIntField(arguments, "frameInterval");
        Float pastFrameCount = null;
        Integer pastOpacityDropOff = null;
        OnionSkinColor pastTintColor = null;
        if (arguments.containsKey("past")) {
            final OnionSkinFrameSideSettings past = parseFrameSide(arguments.get("past"));
            pastFrameCount = past.frameCount();
            pastOpacityDropOff = past.opacityDropOff();
            pastTintColor = past.tintColor();
        }
        Float futureFrameCount = null;
        Integer futureOpacityDropOff = null;
        OnionSkinColor futureTintColor = null;
        if (arguments.containsKey("future")) {
            final OnionSkinFrameSideSettings future = parseFrameSide(arguments.get("future"));
            futureFrameCount = future.frameCount();
            futureOpacityDropOff = future.opacityDropOff();
            futureTintColor = future.tintColor();
        }
        final Float offsetX = parseOptionalFloatField(arguments, "offsetX");
        final Float offsetY = parseOptionalFloatField(arguments, "offsetY");
        final Boolean displayInFront = parseOptionalBoolField(arguments, "displayInFront");
        final Boolean showWhilePlaying = parseOptionalBoolField(arguments, "showWhilePlaying");
        final Boolean modelImageEnabled = parseOptionalBoolField(arguments, "modelImageEnabled");
        final Boolean lineEnabled = parseOptionalBoolField(arguments, "lineEnabled");
        final Float keyformSize = parseOptionalFloatField(arguments, "keyformSize");
        final OnionSkinColor modelingColor =
                arguments.containsKey("modelingColor") ? parseColor(arguments.get("modelingColor")) : null;
        return new OnionSkinSettingsPatch(
                Optional.ofNullable(enabled),
                Optional.ofNullable(displayTarget),
                Optional.ofNullable(frameInterval),
                Optional.ofNullable(pastFrameCount),
                Optional.ofNullable(pastOpacityDropOff),
                Optional.ofNullable(pastTintColor),
                Optional.ofNullable(futureFrameCount),
                Optional.ofNullable(futureOpacityDropOff),
                Optional.ofNullable(futureTintColor),
                Optional.ofNullable(offsetX),
                Optional.ofNullable(offsetY),
                Optional.ofNullable(displayInFront),
                Optional.ofNullable(showWhilePlaying),
                Optional.ofNullable(modelImageEnabled),
                Optional.ofNullable(lineEnabled),
                Optional.ofNullable(keyformSize),
                Optional.ofNullable(modelingColor));
    }

    private static Boolean parseOptionalBoolField(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key)) {
            return null;
        }
        final Boolean value = optionalBoolean(arguments.get(key));
        if (value == null) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
    }

    private static Integer parseOptionalIntField(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key)) {
            return null;
        }
        final Integer value = optionalInt(arguments.get(key));
        if (value == null) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return value;
    }

    private static Float parseOptionalFloatField(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key)) {
            return null;
        }
        final Float value = optionalFloat(arguments.get(key));
        if (value == null) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value;
    }

    private static OnionSkinDisplayTarget requireDisplayTarget(final Object raw) {
        final OnionSkinDisplayTarget target = parseDisplayTarget(raw);
        if (target == null) {
            throw new IllegalArgumentException("displayTarget must be one of " + DISPLAY_TARGET_NAMES);
        }
        return target;
    }

    private static OnionSkinFrameSideSettings parseFrameSide(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Frame side settings must be an object");
        }
        final Float frameCount = optionalFloat(map.get("frameCount"));
        final Integer opacityDropOff = optionalInt(map.get("opacityDropOff"));
        if (frameCount == null || opacityDropOff == null) {
            throw new IllegalArgumentException("Frame side settings require frameCount and opacityDropOff");
        }
        final OnionSkinColor tintColor = parseColor(map.get("tintColor"));
        return new OnionSkinFrameSideSettings(frameCount, opacityDropOff, tintColor);
    }

    private static OnionSkinColor parseColor(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Color must be an object with red, green, blue (0-255)");
        }
        final Integer red = optionalInt(map.get("red"));
        final Integer green = optionalInt(map.get("green"));
        final Integer blue = optionalInt(map.get("blue"));
        final Integer alpha = map.containsKey("alpha") ? optionalInt(map.get("alpha")) : 255;
        if (red == null || green == null || blue == null || alpha == null) {
            throw new IllegalArgumentException("Color requires integer red, green, blue, and optional alpha channels");
        }
        return new OnionSkinColor(red, green, blue, alpha);
    }

    private static ModelGuideImageTransform parseTransform(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("transform must be an object");
        }
        final float translateX = map.containsKey("translateX") ? requireFloat(map.get("translateX"), "translateX") : 0f;
        final float translateY = map.containsKey("translateY") ? requireFloat(map.get("translateY"), "translateY") : 0f;
        final float scaleX = map.containsKey("scaleX") ? requireFloat(map.get("scaleX"), "scaleX") : 1.0f;
        final float scaleY = map.containsKey("scaleY") ? requireFloat(map.get("scaleY"), "scaleY") : 1.0f;
        final float rotationDegrees =
                map.containsKey("rotationDegrees") ? requireFloat(map.get("rotationDegrees"), "rotationDegrees") : 0.0f;
        return new ModelGuideImageTransform(translateX, translateY, scaleX, scaleY, rotationDegrees);
    }

    private static float requireFloat(final Object raw, final String name) {
        final Float value = optionalFloat(raw);
        if (value == null) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        return value;
    }

    private static Map<String, Object> snapshotMap(final OnionSkinSnapshot snapshot) {
        return properties(
                entry("modeling", viewSettingsMap(snapshot.modeling())),
                entry("animation", viewSettingsMap(snapshot.animation())),
                entry("formAnimation", viewSettingsMap(snapshot.formAnimation())),
                entry("markers", markerStateMap(snapshot.markers())));
    }

    private static Map<String, Object> viewSettingsMap(final OnionSkinViewSettings settings) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("view", settings.view().name());
        out.put("enabled", settings.enabled());
        out.put("displayTarget", settings.displayTarget().name());
        out.put("frameInterval", settings.frameInterval());
        out.put("past", frameSideMap(settings.past()));
        out.put("future", frameSideMap(settings.future()));
        out.put("offsetX", settings.offsetX());
        out.put("offsetY", settings.offsetY());
        out.put("displayInFront", settings.displayInFront());
        out.put("showWhilePlaying", settings.showWhilePlaying());
        out.put("modelImageEnabled", settings.modelImageEnabled());
        out.put("lineEnabled", settings.lineEnabled());
        out.put("keyformSize", settings.keyformSize());
        out.put("modelingColor", colorMap(settings.modelingColor()));
        return out;
    }

    private static Map<String, Object> frameSideMap(final OnionSkinFrameSideSettings side) {
        return properties(
                entry("frameCount", side.frameCount()),
                entry("opacityDropOff", side.opacityDropOff()),
                entry("tintColor", colorMap(side.tintColor())));
    }

    private static Map<String, Object> colorMap(final OnionSkinColor color) {
        return properties(
                entry("red", color.red()),
                entry("green", color.green()),
                entry("blue", color.blue()),
                entry("alpha", color.alpha()));
    }

    private static Map<String, Object> markerStateMap(final OnionSkinMarkerState markers) {
        return properties(
                entry("sceneAvailable", markers.sceneAvailable()),
                entry("frames", markers.frames()),
                entry("locked", markers.locked()));
    }

    private static Map<String, Object> guideImageMap(final ModelGuideImage image) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", image.id().value());
        out.put("name", image.name());
        out.put("visible", image.visible());
        out.put("opacity", image.opacity());
        out.put("transform", transformMap(image.transform()));
        out.put("width", image.width());
        out.put("height", image.height());
        image.artMeshId().ifPresent(artMeshId -> out.put("artMeshId", artMeshId));
        return out;
    }

    private static Map<String, Object> transformMap(final ModelGuideImageTransform transform) {
        return properties(
                entry("translateX", transform.translateX()),
                entry("translateY", transform.translateY()),
                entry("scaleX", transform.scaleX()),
                entry("scaleY", transform.scaleY()),
                entry("rotationDegrees", transform.rotationDegrees()));
    }

    private static Map<String, Object> colorSchema() {
        return object(
                properties(
                        entry("red", integer(0, 255)),
                        entry("green", integer(0, 255)),
                        entry("blue", integer(0, 255)),
                        entry("alpha", integer(0, 255))),
                List.of("red", "green", "blue"));
    }

    private static Map<String, Object> frameSideSchema() {
        return object(
                properties(
                        entry("frameCount", numberSchema()),
                        entry("opacityDropOff", integer(0, 10)),
                        entry("tintColor", colorSchema())),
                List.of("frameCount", "opacityDropOff", "tintColor"));
    }

    private static Map<String, Object> viewSettingsSchema() {
        return object(
                properties(
                        entry("view", enumSchema(VIEW_NAMES)),
                        entry("enabled", booleanSchema()),
                        entry("displayTarget", enumSchema(DISPLAY_TARGET_NAMES)),
                        entry("frameInterval", integer(1, Integer.MAX_VALUE)),
                        entry("past", frameSideSchema()),
                        entry("future", frameSideSchema()),
                        entry("offsetX", numberSchema()),
                        entry("offsetY", numberSchema()),
                        entry("displayInFront", booleanSchema()),
                        entry("showWhilePlaying", booleanSchema()),
                        entry("modelImageEnabled", booleanSchema()),
                        entry("lineEnabled", booleanSchema()),
                        entry("keyformSize", numberSchema()),
                        entry("modelingColor", colorSchema())),
                List.of(
                        "view",
                        "enabled",
                        "displayTarget",
                        "frameInterval",
                        "past",
                        "future",
                        "offsetX",
                        "offsetY",
                        "displayInFront",
                        "showWhilePlaying",
                        "modelImageEnabled",
                        "lineEnabled",
                        "keyformSize",
                        "modelingColor"));
    }

    private static Map<String, Object> markerStateSchema() {
        return object(
                properties(
                        entry("sceneAvailable", booleanSchema()),
                        entry("frames", array(nonNegativeInteger())),
                        entry("locked", booleanSchema())),
                List.of("sceneAvailable", "frames", "locked"));
    }

    private static Map<String, Object> snapshotSchema() {
        return object(
                properties(
                        entry("modeling", viewSettingsSchema()),
                        entry("animation", viewSettingsSchema()),
                        entry("formAnimation", viewSettingsSchema()),
                        entry("markers", markerStateSchema())),
                List.of("modeling", "animation", "formAnimation", "markers"));
    }

    private static Map<String, Object> transformSchema(final boolean allRequired) {
        final Map<String, Object> props = properties(
                entry("translateX", numberSchema()),
                entry("translateY", numberSchema()),
                entry("scaleX", numberSchema()),
                entry("scaleY", numberSchema()),
                entry("rotationDegrees", numberSchema()));
        return allRequired
                ? object(props, List.of("translateX", "translateY", "scaleX", "scaleY", "rotationDegrees"))
                : object(props, List.of());
    }

    private static Map<String, Object> guideImageSchema() {
        return object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("visible", booleanSchema()),
                        entry("opacity", numberSchema()),
                        entry("transform", transformSchema(true)),
                        entry("width", nonNegativeInteger()),
                        entry("height", nonNegativeInteger()),
                        entry("artMeshId", stringSchema())),
                List.of("id", "name", "visible", "opacity", "transform", "width", "height"));
    }

    private static Map<String, Object> toolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema,
            final boolean readOnly,
            final boolean destructive,
            final boolean idempotent) {
        return properties(
                entry(NAME_KEY, name),
                entry(TITLE_KEY, title),
                entry(DESCRIPTION_KEY, description),
                entry(INPUT_KEY, inputSchema),
                entry(OUTPUT_KEY, outputSchema),
                entry(
                        ANNOTATIONS_KEY,
                        properties(
                                entry("readOnlyHint", readOnly),
                                entry("destructiveHint", destructive),
                                entry("idempotentHint", idempotent),
                                entry("openWorldHint", false))));
    }

    private static Map<String, Object> onionSkinGetDefinition() {
        return toolDefinition(
                ONION_SKIN_GET,
                "Get Onion Skin State",
                "Reads current Cubism Editor Onion Skin settings across Modeling, Animation, and Form"
                        + " Animation views plus active scene Onion Skin markers.",
                object(properties(entry("view", enumSchema(VIEW_NAMES))), List.of()),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("view", enumSchema(VIEW_NAMES)),
                                entry("settings", viewSettingsSchema()),
                                entry("snapshot", snapshotSchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                true,
                false,
                true);
    }

    private static Map<String, Object> onionSkinConfigureDefinition() {
        return toolDefinition(
                ONION_SKIN_CONFIGURE,
                "Configure Onion Skin",
                "Toggles Onion Skin preview and/or updates Onion Skin display target, frame counts,"
                        + " colors, offsets, or modeling overlay settings for one editor view.",
                object(
                        properties(
                                entry("view", enumSchema(VIEW_NAMES)),
                                entry("enabled", booleanSchema()),
                                entry("displayTarget", enumSchema(DISPLAY_TARGET_NAMES)),
                                entry("frameInterval", integer(1, Integer.MAX_VALUE)),
                                entry("past", frameSideSchema()),
                                entry("future", frameSideSchema()),
                                entry("offsetX", numberSchema()),
                                entry("offsetY", numberSchema()),
                                entry("displayInFront", booleanSchema()),
                                entry("showWhilePlaying", booleanSchema()),
                                entry("modelImageEnabled", booleanSchema()),
                                entry("lineEnabled", booleanSchema()),
                                entry("keyformSize", numberSchema()),
                                entry("modelingColor", colorSchema())),
                        List.of("view")),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("view", enumSchema(VIEW_NAMES)),
                                entry("settings", viewSettingsSchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> onionSkinMarkersDefinition() {
        return toolDefinition(
                ONION_SKIN_MARKERS,
                "Manage Onion Skin Markers",
                "Reads, adds, removes, locks/unlocks, or navigates Onion Skin timeline markers on the"
                        + " active animation scene.",
                object(
                        properties(
                                entry("operation", enumSchema(List.of("get", "add", "remove", "lock", "navigate"))),
                                entry("frame", nonNegativeInteger()),
                                entry("locked", booleanSchema()),
                                entry("direction", enumSchema(DIRECTION_NAMES))),
                        List.of("operation")),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("markers", markerStateSchema()),
                                entry("direction", enumSchema(DIRECTION_NAMES)),
                                entry("navigated", booleanSchema()),
                                entry("targetFrame", nonNegativeInteger())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> guideImagesListDefinition() {
        return toolDefinition(
                GUIDE_IMAGES_LIST,
                "List Model Guide Images",
                "Lists Model Guide Images on the active modeling document. Requires Cubism Editor"
                        + " 5.2.00 through 5.3.05; reports UNAVAILABLE on earlier versions.",
                object(properties(), List.of()),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("guideImages", array(guideImageSchema()))),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                true,
                false,
                true);
    }

    private static Map<String, Object> guideImagesImportDefinition() {
        return toolDefinition(
                GUIDE_IMAGES_IMPORT,
                "Import Model Guide Image",
                "Imports an authorized PNG/JPEG file (via explicit READ file grantId) as a Model Guide"
                        + " Image inside one native Editor Undo transaction. Requires Cubism 5.2.00+.",
                object(
                        properties(
                                entry("name", stringSchema()),
                                entry("grantId", id()),
                                entry("visible", booleanSchema()),
                                entry("opacity", numberSchema()),
                                entry("transform", transformSchema(false))),
                        List.of("name", "grantId")),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("guideImage", guideImageSchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> guideImagesUpdateDefinition() {
        return toolDefinition(
                GUIDE_IMAGES_UPDATE,
                "Update Model Guide Image",
                "Updates visibility, opacity, and/or 2D transform of an existing Model Guide Image"
                        + " inside one native Editor Undo transaction. Requires Cubism 5.2.00+.",
                object(
                        properties(
                                entry("guideImageId", id()),
                                entry("visible", booleanSchema()),
                                entry("opacity", numberSchema()),
                                entry("transform", transformSchema(false))),
                        List.of("guideImageId")),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("guideImage", guideImageSchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> guideImagesRemoveDefinition() {
        return toolDefinition(
                GUIDE_IMAGES_REMOVE,
                "Remove Model Guide Image",
                "Removes a Model Guide Image from the active modeling document inside one native"
                        + " Editor Undo transaction. Requires Cubism 5.2.00+.",
                object(properties(entry("guideImageId", id())), List.of("guideImageId")),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry("guideImageId", stringSchema()),
                                entry("removed", booleanSchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                true,
                false);
    }

    private static OnionSkinView parseView(final Object raw) {
        if (!(raw instanceof String text)) {
            return null;
        }
        try {
            return OnionSkinView.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static OnionSkinDisplayTarget parseDisplayTarget(final Object raw) {
        if (!(raw instanceof String text)) {
            return null;
        }
        try {
            return OnionSkinDisplayTarget.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static OnionSkinMarkerDirection parseDirection(final Object raw) {
        if (!(raw instanceof String text)) {
            return null;
        }
        try {
            return OnionSkinMarkerDirection.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String nonBlankString(final Object raw) {
        if (!(raw instanceof String text)) {
            return null;
        }
        final String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Boolean optionalBoolean(final Object raw) {
        return raw instanceof Boolean b ? b : null;
    }

    private static Integer optionalInt(final Object raw) {
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Number n) {
            final double d = n.doubleValue();
            if (Double.isFinite(d) && d == Math.rint(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) {
                return (int) d;
            }
        }
        return null;
    }

    private static Float optionalFloat(final Object raw) {
        if (raw instanceof Number n) {
            final float f = n.floatValue();
            if (Float.isFinite(f)) {
                return f;
            }
        }
        return null;
    }

    private static String safeMessage(final Throwable failure, final String fallback) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? fallback : msg;
    }

    private static Map<String, Object> failure(final String code, final String message) {
        return envelope(properties(
                entry(OK, false), entry(AVAILABILITY, UNAVAILABLE), entry(CODE, code), entry(MESSAGE, message)));
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                CONTENT,
                List.of(Map.of(TYPE, TEXT, TEXT, Json.stringify(output))),
                STRUCTURED,
                output,
                IS_ERROR,
                !Boolean.TRUE.equals(output.get(OK)));
    }
}
