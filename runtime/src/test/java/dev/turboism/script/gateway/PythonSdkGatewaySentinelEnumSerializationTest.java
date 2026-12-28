package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupSyncTarget;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link PythonSdkGatewaySession#toWire(Object)} serializes service sentinel enums
 * (package-private {@code Unavailable*Service} enums, nested {@code Unavailable} enums, and any
 * non-public or non-SDK enum implementing a public SDK interface) as {@code $h} object handles
 * while preserving {@code $e} enum serialization for public generated SDK enums such as
 * {@link AutoMeshResult.Cancelled} and {@link BackupSyncTarget.Noop}.
 */
final class PythonSdkGatewaySentinelEnumSerializationTest {

    private static final String OWNER_ID = "exec:gateway-sentinel-enum";
    private static final String SDK_PACKAGE_PREFIX = "dev.turboism.sdk.";
    private static final Set<String> ALLOWED_WIRE_ENUM_TYPES_WITH_SDK_INTERFACE =
            Set.of(AutoMeshResult.Cancelled.class.getName(), BackupSyncTarget.Noop.class.getName());

    @Test
    void allTopLevelUnavailableServiceSentinelsSerializeAsObjectHandles() throws Exception {
        final Map<Object, Class<?>> sentinels = new LinkedHashMap<>();
        sentinels.put(AnimationParameterBookmarkService.unavailable(), AnimationParameterBookmarkService.class);
        sentinels.put(ExternalAppLinkService.unavailable(), ExternalAppLinkService.class);
        sentinels.put(OwDiagnosticsService.unavailable(), OwDiagnosticsService.class);
        sentinels.put(OwHitAreaService.unavailable(), OwHitAreaService.class);
        sentinels.put(OwModelSettingsService.unavailable(), OwModelSettingsService.class);
        sentinels.put(OwMotionService.unavailable(), OwMotionService.class);
        sentinels.put(OwPreviewService.unavailable(), OwPreviewService.class);
        sentinels.put(OwProjectService.unavailable(), OwProjectService.class);
        sentinels.put(OwUserDataService.unavailable(), OwUserDataService.class);
        sentinels.put(ShapeCopyPasteService.unavailable(), ShapeCopyPasteService.class);

        try (Harness harness = new Harness()) {
            for (final Map.Entry<Object, Class<?>> entry : sentinels.entrySet()) {
                final Object sentinel = entry.getKey();
                final Class<?> expectedInterface = entry.getValue();
                final Enum<?> enumSentinel = assertInstanceOf(Enum.class, sentinel);

                assertTrue(
                        PythonSdkGatewaySession.isUnavailableSentinel(sentinel),
                        "Expected isUnavailableSentinel=true for "
                                + enumSentinel.getDeclaringClass().getName());
                assertTrue(
                        PythonSdkGatewaySession.shouldSerializeEnumAsHandle(enumSentinel),
                        "Expected shouldSerializeEnumAsHandle=true for "
                                + enumSentinel.getDeclaringClass().getName());

                final Map<?, ?> wire = assertInstanceOf(Map.class, harness.session.toWire(sentinel));
                assertNotNull(wire.get("$h"), "Expected $h handle for " + expectedInterface.getName());
                assertNull(wire.get("$e"), "Must not encode sentinel as $e for " + expectedInterface.getName());
                assertEquals(expectedInterface.getName(), wire.get("$t"));
            }

            final Map<?, ?> externalAppWire =
                    assertInstanceOf(Map.class, harness.session.toWire(ExternalAppLinkService.unavailable()));
            final long externalAppHandle = ((Number) externalAppWire.get("$h")).longValue();
            final int isAvailableMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ExternalAppLinkService.class.getName(), "isAvailable", new Object[0], harness.session);
            assertTrue(isAvailableMethodId >= 0, "Expected ExternalAppLinkService.isAvailable in dispatch table");
            assertEquals(
                    Boolean.FALSE,
                    harness.session.handleInvoke(isAvailableMethodId, externalAppHandle, List.of()),
                    "Remote isAvailable() on serialized ExternalAppLinkService sentinel handle must return false");

            final Map<?, ?> owProjectWire =
                    assertInstanceOf(Map.class, harness.session.toWire(OwProjectService.unavailable()));
            final long owProjectHandle = ((Number) owProjectWire.get("$h")).longValue();
            final int capabilitiesMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    OwProjectService.class.getName(), "capabilities", new Object[0], harness.session);
            assertTrue(capabilitiesMethodId >= 0, "Expected OwProjectService.capabilities in dispatch table");
            final IllegalStateException unavailableFailure = assertThrows(
                    IllegalStateException.class,
                    () -> harness.session.handleInvoke(capabilitiesMethodId, owProjectHandle, List.of()),
                    "Remote capabilities() on serialized OwProjectService sentinel handle must dispatch to sentinel");
            assertTrue(
                    unavailableFailure.getMessage().contains("unavailable"),
                    "Expected unavailable sentinel message, got: " + unavailableFailure.getMessage());
        }
    }

    @Test
    void backupSyncTargetNoopPreservesGeneratedSdkEnumEncodingAndSupportsRemoteSync() throws Exception {
        final BackupSyncTarget noop = BackupSyncTarget.noop();
        final Enum<?> noopEnum = assertInstanceOf(Enum.class, noop);

        assertFalse(
                PythonSdkGatewaySession.isUnavailableSentinel(noop),
                "BackupSyncTarget.Noop is a valid no-op target, not an Unavailable service sentinel");
        assertFalse(
                PythonSdkGatewaySession.shouldSerializeEnumAsHandle(noopEnum),
                "Public generated SDK enum BackupSyncTarget.Noop must preserve $e encoding for Python SdkEnum identity");

        try (Harness harness = new Harness()) {
            final Map<?, ?> wire = assertInstanceOf(Map.class, harness.session.toWire(noop));
            assertEquals(BackupSyncTarget.Noop.class.getName(), wire.get("$e"));
            assertEquals("INSTANCE", wire.get("v"));
            assertNull(wire.get("$h"));

            final int syncMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    BackupSyncTarget.Noop.class.getName(), "sync", new Object[] {List.of()}, harness.session);
            assertTrue(syncMethodId >= 0, "Expected BackupSyncTarget.Noop.sync in dispatch table");
            assertNull(
                    harness.session.handleInvoke(syncMethodId, wire, List.of(List.of())),
                    "Remote sync([]) on $e-encoded BackupSyncTarget.Noop.INSTANCE must succeed");
        }
    }

    @Test
    void markerInterfaceAndPlainValueEnumsKeepWireEnumEncoding() throws Exception {
        assertFalse(PythonSdkGatewaySession.isUnavailableSentinel(AutoMeshResult.Cancelled.INSTANCE));
        assertFalse(PythonSdkGatewaySession.shouldSerializeEnumAsHandle(AutoMeshResult.Cancelled.INSTANCE));
        assertFalse(PythonSdkGatewaySession.isUnavailableSentinel(EventPriority.NORMAL));
        assertFalse(PythonSdkGatewaySession.shouldSerializeEnumAsHandle(EventPriority.NORMAL));
        assertFalse(PythonSdkGatewaySession.isUnavailableSentinel(UnavailablePlainValueEnum.VALUE));
        assertFalse(PythonSdkGatewaySession.shouldSerializeEnumAsHandle(UnavailablePlainValueEnum.VALUE));

        try (Harness harness = new Harness()) {
            final Map<?, ?> cancelledWire =
                    assertInstanceOf(Map.class, harness.session.toWire(AutoMeshResult.Cancelled.INSTANCE));
            assertEquals(AutoMeshResult.Cancelled.class.getName(), cancelledWire.get("$e"));
            assertEquals("INSTANCE", cancelledWire.get("v"));
            assertNull(cancelledWire.get("$h"));

            final Map<?, ?> priorityWire = assertInstanceOf(Map.class, harness.session.toWire(EventPriority.NORMAL));
            assertEquals(EventPriority.class.getName(), priorityWire.get("$e"));
            assertEquals("NORMAL", priorityWire.get("v"));
            assertNull(priorityWire.get("$h"));
        }
    }

    @Test
    void constantSpecificEnumSubclassUsesDeclaringClassForClassification() throws Exception {
        final Enum<?> anonymousBodySentinel = UnavailableAnonymousBodyTarget.INSTANCE;
        assertFalse(
                anonymousBodySentinel.getClass().equals(anonymousBodySentinel.getDeclaringClass()),
                "Test fixture must exercise constant-specific anonymous subclass ($1)");

        assertTrue(PythonSdkGatewaySession.isUnavailableSentinel(anonymousBodySentinel));
        assertTrue(PythonSdkGatewaySession.shouldSerializeEnumAsHandle(anonymousBodySentinel));

        try (Harness harness = new Harness()) {
            final Map<?, ?> wire = assertInstanceOf(Map.class, harness.session.toWire(anonymousBodySentinel));
            assertNotNull(wire.get("$h"));
            assertNull(wire.get("$e"));
            assertEquals(BackupSyncTarget.class.getName(), wire.get("$t"));
        }
    }

    @Test
    void nonPublicOrExternalEnumImplementingPublicSdkInterfaceSerializesAsHandle() throws Exception {
        assertFalse(PythonSdkGatewaySession.isUnavailableSentinel(PrivateNoopBackupTarget.INSTANCE));
        assertTrue(PythonSdkGatewaySession.shouldSerializeEnumAsHandle(PrivateNoopBackupTarget.INSTANCE));

        try (Harness harness = new Harness()) {
            final Map<?, ?> wire =
                    assertInstanceOf(Map.class, harness.session.toWire(PrivateNoopBackupTarget.INSTANCE));
            assertNotNull(wire.get("$h"));
            assertNull(wire.get("$e"));
            assertEquals(BackupSyncTarget.class.getName(), wire.get("$t"));
        }
    }

    @Test
    void existingNestedUnavailableSentinelStillDetectedForAuthoringTransactions() {
        final AuthoringTransactionService unavailable = AuthoringTransactionService.unavailable();
        assertTrue(PythonSdkGatewaySession.isUnavailableSentinel(unavailable));
        assertTrue(PythonSdkGatewaySession.shouldSerializeEnumAsHandle(assertInstanceOf(Enum.class, unavailable)));
    }

    @Test
    void allSdkEnumsImplementingPublicSdkInterfacesAreClassifiedDeterministically() throws Exception {
        final List<Class<?>> sdkEnumsWithPublicInterface = scanSdkEnumsImplementingPublicSdkInterface();
        assertTrue(
                sdkEnumsWithPublicInterface.size() >= 12,
                "Expected classpath scan to discover SDK sentinel and marker enums, found: "
                        + sdkEnumsWithPublicInterface.size());

        try (Harness harness = new Harness()) {
            for (final Class<?> enumClass : sdkEnumsWithPublicInterface) {
                final Object[] constants = enumClass.getEnumConstants();
                if (constants == null || constants.length == 0) {
                    continue;
                }
                final Enum<?> sample = (Enum<?>) constants[0];
                final Map<?, ?> wire = assertInstanceOf(Map.class, harness.session.toWire(sample));

                if (ALLOWED_WIRE_ENUM_TYPES_WITH_SDK_INTERFACE.contains(enumClass.getName())) {
                    assertFalse(
                            PythonSdkGatewaySession.shouldSerializeEnumAsHandle(sample),
                            "Marker enum " + enumClass.getName() + " must remain $e");
                    assertEquals(enumClass.getName(), wire.get("$e"));
                    assertNull(wire.get("$h"));
                } else {
                    assertTrue(
                            PythonSdkGatewaySession.shouldSerializeEnumAsHandle(sample),
                            "SDK enum implementing a public SDK interface must serialize as $h handle: "
                                    + enumClass.getName());
                    assertNotNull(wire.get("$h"), "Expected $h handle for " + enumClass.getName());
                    assertNull(wire.get("$e"), "Unexpected $e encoding for " + enumClass.getName());
                    final String sdkType = assertInstanceOf(String.class, wire.get("$t"));
                    assertTrue(
                            sdkType.startsWith(SDK_PACKAGE_PREFIX),
                            "Expected public SDK $t type for " + enumClass.getName() + ", got " + sdkType);
                }
            }
        }
    }

    private static List<Class<?>> scanSdkEnumsImplementingPublicSdkInterface()
            throws IOException, URISyntaxException, ClassNotFoundException {
        final ClassLoader loader = BackupSyncTarget.class.getClassLoader();
        final List<Class<?>> matches = new ArrayList<>();
        final Enumeration<URL> resources = loader.getResources("dev/turboism/sdk");
        while (resources.hasMoreElements()) {
            final URL url = resources.nextElement();
            if ("file".equals(url.getProtocol())) {
                final Path root = Paths.get(url.toURI());
                try (Stream<Path> walk = Files.walk(root)) {
                    for (final Path path :
                            walk.filter(p -> p.toString().endsWith(".class")).toList()) {
                        final String relative = root.relativize(path).toString();
                        final String binaryName = SDK_PACKAGE_PREFIX
                                + relative.substring(0, relative.length() - ".class".length())
                                        .replace('/', '.')
                                        .replace('\\', '.');
                        collectIfSdkInterfaceEnum(loader, binaryName, matches);
                    }
                }
            } else if ("jar".equals(url.getProtocol())) {
                final String rawPath = url.getPath();
                final int sep = rawPath.indexOf("!/");
                final URI jarUri = URI.create(sep >= 0 ? rawPath.substring(0, sep) : rawPath);
                try (JarFile jar = new JarFile(Paths.get(jarUri).toFile())) {
                    final Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        final JarEntry entry = entries.nextElement();
                        final String name = entry.getName();
                        if (name.startsWith("dev/turboism/sdk/") && name.endsWith(".class")) {
                            final String binaryName = name.substring(0, name.length() - ".class".length())
                                    .replace('/', '.');
                            collectIfSdkInterfaceEnum(loader, binaryName, matches);
                        }
                    }
                }
            }
        }
        return matches;
    }

    private static void collectIfSdkInterfaceEnum(
            final ClassLoader loader, final String binaryName, final List<Class<?>> sink)
            throws ClassNotFoundException {
        final Class<?> cls = Class.forName(binaryName, false, loader);
        if (!cls.isEnum() || cls.isAnonymousClass() || Modifier.isAbstract(cls.getModifiers())) {
            // Enum classes with constant-specific bodies are abstract; check getEnumConstants() below.
            if (!cls.isEnum() || cls.isAnonymousClass()) {
                return;
            }
        }
        if (!GatewayPermissionPolicy.collectPublicSdkTypes(cls).isEmpty()) {
            sink.add(cls);
        }
    }

    private enum UnavailablePlainValueEnum {
        VALUE
    }

    private enum PrivateNoopBackupTarget implements BackupSyncTarget {
        INSTANCE;

        @Override
        public void sync(final List<BackupArtifactHandle> newArtifacts) {
            // no-op
        }
    }

    private enum UnavailableAnonymousBodyTarget implements BackupSyncTarget {
        INSTANCE {
            @Override
            public void sync(final List<BackupArtifactHandle> newArtifacts) {
                // no-op
            }
        }
    }

    private static final class Harness implements AutoCloseable {
        private final DisposableScope scope = new DisposableScope();
        private final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        private final PythonSdkGatewaySession session;

        private Harness() {
            this.handles.openBucket(OWNER_ID, scope);
            final FakePluginContext context = FakePluginContext.builder()
                    .permissions(List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)))
                    .build();
            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public void sendReleaseCallbacks(final List<Integer> callbackIds) {}
            };
            this.session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    null,
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(5));
        }

        @Override
        public void close() throws Exception {
            session.close();
            scope.close();
        }
    }

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
