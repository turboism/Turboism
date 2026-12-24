package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.guide.GuideImageId;
import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest;
import dev.turboism.sdk.cubism.guide.ModelGuideImageService;
import dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerDirection;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState;
import dev.turboism.sdk.cubism.onionskin.OnionSkinService;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSettingsPatch;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot;
import dev.turboism.sdk.cubism.onionskin.OnionSkinView;
import dev.turboism.sdk.cubism.onionskin.OnionSkinViewSettings;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpOnionSkinGuideDomainTest {

    @Test
    void schemasAndUnavailableServicesFailClosedAndRemainDiscoverable() {
        final McpExecutionBridge execution = new McpExecutionBridge(new FakeDirectUiScheduler());
        final UserFileAccessService files = UserFileAccessService.unavailable();
        final McpFileGrantDomain grants = new McpFileGrantDomain(files, execution);
        final McpToolCatalog tools = new McpOnionSkinGuideDomain(
                        facade(OnionSkinService.unavailable(), ModelGuideImageService.unavailable()),
                        files,
                        grants,
                        execution)
                .tools();

        assertEquals(7, tools.definitions().size());
        assertTrue(tools.definitions().stream()
                .allMatch(d -> d.containsKey("inputSchema") && d.containsKey("outputSchema")));

        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpOnionSkinGuideDomain.ONION_SKIN_GET, Map.of()))
                        .get("availability"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpOnionSkinGuideDomain.ONION_SKIN_CONFIGURE,
                                Map.of("view", "ANIMATION", "enabled", true)))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpOnionSkinGuideDomain.ONION_SKIN_MARKERS, Map.of("operation", "get")))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpOnionSkinGuideDomain.GUIDE_IMAGES_LIST, Map.of()))
                        .get("availability"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpOnionSkinGuideDomain.GUIDE_IMAGES_UPDATE,
                                Map.of("guideImageId", "GuideImage_1", "visible", false)))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpOnionSkinGuideDomain.GUIDE_IMAGES_REMOVE, Map.of("guideImageId", "GuideImage_1")))
                        .get("code"));
    }

    @Test
    void onionSkinAndGuideImageWorkflowEnforcesFileGrants() throws IOException {
        final FakeOnionSkinService onionSkin = new FakeOnionSkinService();
        final FakeGuideImageService guideImages = new FakeGuideImageService();
        final byte[] pngBytes = createTinyPng(24, 18);
        final FakeReadFileService files = new FakeReadFileService(pngBytes);
        final McpExecutionBridge execution = new McpExecutionBridge(new FakeDirectUiScheduler());
        final McpFileGrantDomain grants = new McpFileGrantDomain(files, execution);
        final McpToolCatalog grantTools = grants.tools();
        final McpToolCatalog tools =
                new McpOnionSkinGuideDomain(facade(onionSkin, guideImages), files, grants, execution).tools();

        // Onion Skin configuration & markers workflow
        final Map<?, ?> initial = result(tools.call(McpOnionSkinGuideDomain.ONION_SKIN_GET, Map.of()));
        assertEquals(true, initial.get("ok"));

        final Map<?, ?> configured = result(tools.call(
                McpOnionSkinGuideDomain.ONION_SKIN_CONFIGURE,
                Map.of(
                        "view",
                        "ANIMATION",
                        "enabled",
                        true,
                        "displayTarget",
                        "ONION_SKIN_MARKERS",
                        "frameInterval",
                        2,
                        "offsetX",
                        10.5)));
        assertEquals(true, configured.get("ok"));
        final Map<?, ?> settings = (Map<?, ?>) configured.get("settings");
        assertEquals(true, settings.get("enabled"));
        assertEquals("ONION_SKIN_MARKERS", settings.get("displayTarget"));

        final Map<?, ?> added10 =
                result(tools.call(McpOnionSkinGuideDomain.ONION_SKIN_MARKERS, Map.of("operation", "add", "frame", 10)));
        assertEquals(true, added10.get("ok"));
        result(tools.call(McpOnionSkinGuideDomain.ONION_SKIN_MARKERS, Map.of("operation", "add", "frame", 25)));

        final Map<?, ?> locked = result(
                tools.call(McpOnionSkinGuideDomain.ONION_SKIN_MARKERS, Map.of("operation", "lock", "locked", true)));
        assertEquals(true, ((Map<?, ?>) locked.get("markers")).get("locked"));

        final Map<?, ?> nav = result(tools.call(
                McpOnionSkinGuideDomain.ONION_SKIN_MARKERS, Map.of("operation", "navigate", "direction", "NEXT")));
        assertEquals(true, nav.get("navigated"));
        assertEquals(10, ((Number) nav.get("targetFrame")).intValue());

        // Guide image import without valid grant fails closed
        final Map<?, ?> missingGrant = McpRequestRegistry.inSession(
                "session-guide",
                () -> result(tools.call(
                        McpOnionSkinGuideDomain.GUIDE_IMAGES_IMPORT,
                        Map.of("name", "Turnaround", "grantId", "nonexistent-grant"))));
        assertEquals(false, missingGrant.get("ok"));
        assertEquals("GRANT_UNAVAILABLE", missingGrant.get("code"));

        // Acquire explicit READ file grant and import guide image
        final String grantId = McpRequestRegistry.inSession("session-guide", () -> {
            final Map<?, ?> granted = result(grantTools.call(
                    McpFileGrantDomain.REQUEST,
                    Map.of(
                            "operationId", "op-guide-import",
                            "purpose", "Import Model Guide Image",
                            "mode", "READ",
                            "allowedExtensions", List.of("png"))));
            return (String) granted.get("grantId");
        });
        assertNotNull(grantId);

        final Map<?, ?> imported = McpRequestRegistry.inSession(
                "session-guide",
                () -> result(tools.call(
                        McpOnionSkinGuideDomain.GUIDE_IMAGES_IMPORT,
                        Map.of(
                                "name",
                                "Turnaround",
                                "grantId",
                                grantId,
                                "visible",
                                true,
                                "opacity",
                                0.8,
                                "transform",
                                Map.of("translateX", 12.0, "translateY", -6.0)))));
        assertEquals(true, imported.get("ok"));
        final Map<?, ?> importedGuide = (Map<?, ?>) imported.get("guideImage");
        final String guideId = (String) importedGuide.get("id");
        assertEquals("Turnaround", importedGuide.get("name"));
        assertEquals(24, ((Number) importedGuide.get("width")).intValue());
        assertEquals(18, ((Number) importedGuide.get("height")).intValue());

        // List, update, and remove
        final Map<?, ?> listed = result(tools.call(McpOnionSkinGuideDomain.GUIDE_IMAGES_LIST, Map.of()));
        assertEquals(1, ((List<?>) listed.get("guideImages")).size());

        final Map<?, ?> updated = result(tools.call(
                McpOnionSkinGuideDomain.GUIDE_IMAGES_UPDATE,
                Map.of("guideImageId", guideId, "visible", false, "opacity", 0.4)));
        assertEquals(true, updated.get("ok"));
        assertEquals(false, ((Map<?, ?>) updated.get("guideImage")).get("visible"));

        final Map<?, ?> removed =
                result(tools.call(McpOnionSkinGuideDomain.GUIDE_IMAGES_REMOVE, Map.of("guideImageId", guideId)));
        assertEquals(true, removed.get("ok"));
        assertEquals(true, removed.get("removed"));
        assertTrue(((List<?>) result(tools.call(McpOnionSkinGuideDomain.GUIDE_IMAGES_LIST, Map.of()))
                        .get("guideImages"))
                .isEmpty());
    }

    private static byte[] createTinyPng(final int width, final int height) throws IOException {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static Map<?, ?> result(final Map<String, Object> callResult) {
        return (Map<?, ?>) callResult.get("structuredContent");
    }

    private static CubismFacade facade(final OnionSkinService onionSkin, final ModelGuideImageService guideImages) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "onionSkin" -> onionSkin;
                    case "modelGuideImages" -> guideImages;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class FakeOnionSkinService implements OnionSkinService {
        private final Map<OnionSkinView, OnionSkinViewSettings> views = new EnumMap<>(OnionSkinView.class);
        private final TreeSet<Integer> frames = new TreeSet<>();
        private boolean locked;
        private int currentFrame;

        FakeOnionSkinService() {
            for (final OnionSkinView view : OnionSkinView.values()) {
                views.put(view, OnionSkinViewSettings.defaults(view));
            }
        }

        @Override
        public OnionSkinSnapshot snapshot() {
            return new OnionSkinSnapshot(
                    views.get(OnionSkinView.MODELING),
                    views.get(OnionSkinView.ANIMATION),
                    views.get(OnionSkinView.FORM_ANIMATION),
                    markers());
        }

        @Override
        public OnionSkinViewSettings updateSettings(final OnionSkinView view, final OnionSkinSettingsPatch patch) {
            final OnionSkinViewSettings updated = patch.applyTo(views.get(view));
            views.put(view, updated);
            return updated;
        }

        @Override
        public boolean setEnabled(final OnionSkinView view, final boolean enabled) {
            updateSettings(
                    view,
                    new OnionSkinSettingsPatch(
                            Optional.of(enabled),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty()));
            return enabled;
        }

        @Override
        public OnionSkinMarkerState markers() {
            return new OnionSkinMarkerState(new ArrayList<>(frames), locked, true);
        }

        @Override
        public OnionSkinMarkerState addMarker(final int frame) {
            frames.add(frame);
            return markers();
        }

        @Override
        public OnionSkinMarkerState removeMarker(final int frame) {
            frames.remove(frame);
            return markers();
        }

        @Override
        public OnionSkinMarkerState setMarkersLocked(final boolean locked) {
            this.locked = locked;
            return markers();
        }

        @Override
        public Optional<Integer> navigateMarker(final OnionSkinMarkerDirection direction) {
            final Integer target = direction == OnionSkinMarkerDirection.NEXT
                    ? frames.higher(currentFrame)
                    : frames.lower(currentFrame);
            if (target != null) {
                currentFrame = target;
            }
            return Optional.ofNullable(target);
        }

        @Override
        public Registration observe(final Consumer<OnionSkinSnapshot> listener) {
            return () -> {};
        }
    }

    private static final class FakeGuideImageService implements ModelGuideImageService {
        private final Map<GuideImageId, ModelGuideImage> images = new LinkedHashMap<>();
        private int seq = 1;

        @Override
        public List<ModelGuideImage> list() {
            return List.copyOf(images.values());
        }

        @Override
        public ModelGuideImage importImage(final ModelGuideImageImportRequest request) {
            try {
                final BufferedImage decoded = ImageIO.read(new java.io.ByteArrayInputStream(request.imageBytes()));
                final GuideImageId id = GuideImageId.of("GuideImage_" + seq++);
                final ModelGuideImage created = new ModelGuideImage(
                        id,
                        request.name(),
                        request.visible(),
                        request.opacity(),
                        request.transform(),
                        decoded.getWidth(),
                        decoded.getHeight(),
                        Optional.empty());
                images.put(id, created);
                return created;
            } catch (IOException failure) {
                throw new IllegalArgumentException(failure);
            }
        }

        @Override
        public ModelGuideImage setVisible(final GuideImageId id, final boolean visible) {
            return update(id, new ModelGuideImageUpdate(Optional.of(visible), Optional.empty(), Optional.empty()));
        }

        @Override
        public ModelGuideImage update(final GuideImageId id, final ModelGuideImageUpdate update) {
            final ModelGuideImage existing = images.get(id);
            if (existing == null) {
                throw new NoSuchElementException("Not found: " + id.value());
            }
            final ModelGuideImage updated = new ModelGuideImage(
                    existing.id(),
                    existing.name(),
                    update.visible().orElse(existing.visible()),
                    update.opacity().orElse(existing.opacity()),
                    update.transform().orElse(existing.transform()),
                    existing.width(),
                    existing.height(),
                    existing.artMeshId());
            images.put(id, updated);
            return updated;
        }

        @Override
        public boolean remove(final GuideImageId id) {
            return images.remove(id) != null;
        }

        @Override
        public Registration observe(final Consumer<List<ModelGuideImage>> listener) {
            return () -> {};
        }
    }

    private static final class FakeReadFileService implements UserFileAccessService {
        private final byte[] payload;

        FakeReadFileService(final byte[] payload) {
            this.payload = payload;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            final UserFileHandle handle = new UserFileHandle() {
                private UserFileHandleState state = UserFileHandleState.ACTIVE;

                @Override
                public String id() {
                    return "guide-handle-1";
                }

                @Override
                public String displayName() {
                    return "turnaround.png";
                }

                @Override
                public UserFileMode mode() {
                    return request.mode();
                }

                @Override
                public UserFileLifetime lifetime() {
                    return request.lifetime();
                }

                @Override
                public UserFileHandleState state() {
                    return state;
                }

                @Override
                public void revoke() {
                    state = UserFileHandleState.REVOKED;
                }

                @Override
                public void close() {
                    state = UserFileHandleState.CLOSED;
                }
            };
            return CompletableFuture.completedFuture(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(payload), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytesBounded(
                final UserFileHandle handle, final int maxBytes) {
            return readBytes(handle, maxBytes);
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(final UserFileHandle handle, final byte[] bytes) {
            throw new UnsupportedOperationException();
        }
    }
}
