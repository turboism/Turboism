package dev.turboism.adapter.cubism.externalapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ExternalAppIntegrationVerificationManifest;
import dev.turboism.mapping.verification.IntegrationExternalAppAliases;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult.Status;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class RuntimeExternalAppLinkServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @BeforeEach
    void resetSyntheticHost() {
        SyntheticHost.reset();
    }

    @Test
    void failClosedWhenResolverIsNullOrUnauthorized() {
        final RuntimeExternalAppLinkService service = new RuntimeExternalAppLinkService(null, null, null, FIXED_CLOCK);

        assertFalse(service.isAvailable());
        assertFalse(service.installCallbackBridge());
        assertFalse(service.status().available());
        assertEquals(List.of(), service.activeSessions());
        assertEquals(List.of(), service.listAuthorizedClients());
        assertEquals(
                Status.UNAVAILABLE,
                service.start(new ExternalAppLinkConfig(22033, false)).status());
        assertEquals(Status.UNAVAILABLE, service.stop().status());
        assertEquals(
                Status.UNAVAILABLE,
                service.restart(new ExternalAppLinkConfig(22033, false)).status());
        assertFalse(service.getAuth("token-1234567890", null).available());
        assertEquals(
                Status.UNAVAILABLE,
                service.setAuth("token-1234567890", null, true).status());
        assertEquals(
                Status.UNAVAILABLE, service.revokeAuth("token-1234567890", null).status());
        assertEquals(Status.UNAVAILABLE, service.saveAuth().status());
        assertEquals(Status.UNAVAILABLE, service.clearOldAuth().status());
        assertEquals(Status.UNAVAILABLE, service.resetAuth().status());
    }

    @Test
    void startStopRestartAndRollbackRestorePriorConfigurationAndRunningState() {
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final VerifiedMemberResolver configResolver = createConfigResolver("5.3.05");
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, configResolver, null, FIXED_CLOCK);

        assertTrue(service.isAvailable());
        assertEquals(Status.NOT_CONNECTED, service.stop().status());

        // Start succeeds and applies port + remote policy + config persistence.
        final ExternalAppOperationResult started = service.start(new ExternalAppLinkConfig(23000, true));
        assertEquals(Status.OK, started.status(), started.message());
        assertTrue(started.snapshot().connected());
        assertEquals(23000, started.snapshot().port());
        assertTrue(started.snapshot().allowRemoteConnections());
        assertEquals(Boolean.TRUE, SyntheticConfig.INSTANCE.values.get("CExternalAppSettingDialog.RemoteConnect"));

        // Starting when already connected returns ALREADY_CONNECTED without altering port.
        final ExternalAppOperationResult already = service.start(new ExternalAppLinkConfig(24000, false));
        assertEquals(Status.ALREADY_CONNECTED, already.status());
        assertEquals(23000, SyntheticHost.SERVER.port);

        // Restart failure rolls back port, remote flag, config, AND restarts the previously-running server.
        SyntheticHost.SERVER.failOnPort = 25000;
        final ExternalAppOperationResult failedRestart = service.restart(new ExternalAppLinkConfig(25000, false));
        assertEquals(Status.FAILED, failedRestart.status());
        assertTrue(SyntheticHost.SERVER.connected, "rollback must restore prior running state");
        assertEquals(23000, SyntheticHost.SERVER.port, "rollback must restore prior port");
        assertTrue(SyntheticHost.remoteConnect, "rollback must restore prior remote policy");
        assertEquals(
                Boolean.TRUE,
                SyntheticConfig.INSTANCE.values.get("CExternalAppSettingDialog.RemoteConnect"),
                "rollback must restore persisted remote config");

        // Successful restart updates port and remote flag.
        SyntheticHost.SERVER.failOnPort = -1;
        final ExternalAppOperationResult restarted = service.restart(new ExternalAppLinkConfig(24000, false));
        assertEquals(Status.OK, restarted.status());
        assertTrue(restarted.snapshot().connected());
        assertEquals(24000, restarted.snapshot().port());
        assertFalse(restarted.snapshot().allowRemoteConnections());

        // Stop succeeds.
        final ExternalAppOperationResult stopped = service.stop();
        assertEquals(Status.OK, stopped.status());
        assertFalse(stopped.snapshot().connected());

        // Start failure when previously stopped rolls back port/remote/config and leaves server stopped.
        SyntheticHost.SERVER.failOnPort = 25000;
        final ExternalAppOperationResult failedStart = service.start(new ExternalAppLinkConfig(25000, true));
        assertEquals(Status.FAILED, failedStart.status());
        assertFalse(SyntheticHost.SERVER.connected, "failed start from stopped state must stay stopped");
        assertEquals(24000, SyntheticHost.SERVER.port);
        assertFalse(SyntheticHost.remoteConnect);
    }

    @Test
    void callbackBridgeChainsPreExistingHostCallbackEmitsEventAndRestoresOnClose() {
        final AtomicInteger existingCalls = new AtomicInteger();
        final SyntheticFunction0 preExisting = () -> {
            existingCalls.incrementAndGet();
            return null;
        };
        SyntheticHost.SERVER.callback = preExisting;
        SyntheticHost.SERVER.sessions.add(new SyntheticSession(
                "sess-1", "SampleApp", "raw-secret-token-12345", "https://origin.test", true, true));

        final List<ExternalAppLinkStateChangedEvent> events = new ArrayList<>();
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, events::add, FIXED_CLOCK);

        assertTrue(service.installCallbackBridge());
        assertTrue(SyntheticHost.SERVER.callback != preExisting);

        // Trigger the installed callback as the Cubism host does when state/sessions change.
        SyntheticHost.SERVER.connected = true;
        SyntheticHost.SERVER.callback.invoke();

        assertEquals(1, existingCalls.get(), "pre-existing host callback must still be invoked");
        assertEquals(1, events.size(), "state-change event must be published");
        final ExternalAppLinkStateChangedEvent event = events.get(0);
        assertEquals(FIXED_NOW, event.occurredAt());
        assertTrue(event.status().connected());
        assertEquals(1, event.activeSessions().size());
        final ExternalAppSessionSummary summary = event.activeSessions().get(0);
        assertEquals("sess-1", summary.sessionId());
        assertEquals("SampleApp", summary.clientName());
        assertEquals("raw-...2345", summary.maskedToken());
        assertEquals("https://origin.test", summary.origin());
        assertTrue(summary.authorized());
        assertTrue(summary.connected());

        // Closing restores the original host callback.
        service.close();
        assertSame(preExisting, SyntheticHost.SERVER.callback);
    }

    @Test
    void v2AuthSupportsOriginScopedCrudSaveClearOldAndReset() {
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, null, FIXED_CLOCK);

        final String token = "v2-secret-token-abcdef";
        final String origin = "https://client.example";

        final ExternalAppAuthState initial = service.getAuth(token, origin);
        assertTrue(initial.available());
        assertFalse(initial.known());
        assertFalse(initial.authorized());

        final ExternalAppOperationResult granted = service.setAuth(token, origin, true);
        assertEquals(Status.OK, granted.status());
        assertFalse(granted.message().contains(token), "result message must not echo raw token");

        final ExternalAppAuthState afterGrant = service.getAuth(token, origin);
        assertTrue(afterGrant.known());
        assertTrue(afterGrant.authorized());

        final List<ExternalAppAuthorizedClient> clients = service.listAuthorizedClients();
        assertEquals(1, clients.size());
        assertEquals("v2-s...cdef", clients.get(0).maskedToken());
        assertEquals(origin, clients.get(0).origin());
        assertTrue(clients.get(0).authorized());

        final ExternalAppOperationResult revoked = service.revokeAuth(token, origin);
        assertEquals(Status.OK, revoked.status());
        assertFalse(service.getAuth(token, origin).authorized());
        assertEquals(1, SyntheticAuthManager.INSTANCE.saveCalls);

        assertEquals(Status.OK, service.saveAuth().status());
        assertEquals(2, SyntheticAuthManager.INSTANCE.saveCalls);

        assertEquals(Status.OK, service.clearOldAuth().status());
        assertEquals(1, SyntheticAuthManager.INSTANCE.clearOldCalls);

        assertEquals(Status.OK, service.resetAuth().status());
        assertEquals(1, SyntheticAuthManager.INSTANCE.resetCalls);
        assertTrue(service.listAuthorizedClients().isEmpty());
    }

    @Test
    void v1AuthUsesTwoArgSetGetAndResetReturnsUnsupportedVersionWithoutCallingClear() {
        final VerifiedMemberResolver resolver = createResolver("5.1.01", false);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, null, FIXED_CLOCK);

        final String token = "v1-secret-token-123456";
        assertEquals(
                Status.OK,
                service.setAuth(token, "https://ignored.example", true).status());
        final ExternalAppAuthState state = service.getAuth(token, "https://ignored.example");
        assertTrue(state.available());
        assertTrue(state.known());
        assertTrue(state.authorized());

        final List<ExternalAppAuthorizedClient> clients = service.listAuthorizedClients();
        assertEquals(1, clients.size());
        assertEquals("", clients.get(0).origin());

        final ExternalAppOperationResult resetResult = service.resetAuth();
        assertEquals(Status.UNSUPPORTED_VERSION, resetResult.status());
        assertEquals(0, SyntheticAuthManager.INSTANCE.resetCalls);
        assertEquals(0, SyntheticAuthManager.INSTANCE.clearCalls);
        assertEquals(1, service.listAuthorizedClients().size(), "v1 resetAuth must not wipe auth table");
    }

    private static VerifiedMemberResolver createResolver(final String version, final boolean v2Auth) {
        final String manager = internalName(SyntheticManager.class);
        final String server = internalName(SyntheticServer.class);
        final String companion = internalName(SyntheticCompanion.class);
        final String session = internalName(SyntheticSession.class);
        final String authMgr = internalName(SyntheticAuthManager.class);
        final String authData = internalName(SyntheticAuthData.class);
        final String authEntry = internalName(SyntheticAuthEntry.class);
        final String fn0 = internalName(SyntheticFunction0.class);

        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.MANAGER,
                manager,
                "INSTANCE",
                "L" + manager + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.INSTANCE,
                manager,
                "getInstance",
                "()L" + server + ";",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.STOP, manager, "stop", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.START, server, "start", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.CONNECTED, server, "isConnected", "()Z", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.GET_PORT, server, "getPort", "()I", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SET_PORT, server, "setPort", "(I)V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSIONS,
                server,
                "getSessions",
                "()Ljava/util/List;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.CALLBACK_FIELD,
                server,
                "callback",
                "L" + fn0 + ";",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SET_CALLBACK,
                server,
                "setCallback",
                "(L" + fn0 + ";)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.COMPANION,
                server,
                "COMPANION",
                "L" + companion + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.staticMethod(
                IntegrationExternalAppAliases.GET_REMOTE,
                server,
                "isRemoteConnect",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SET_REMOTE,
                companion,
                "setRemoteConnect",
                "(Z)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_ID,
                session,
                "getId",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_NAME,
                session,
                "getName",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_TOKEN,
                session,
                "getToken",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_AUTHORIZED,
                session,
                "isAuthorized",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_CONNECTED,
                session,
                "isConnected",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        if (v2Auth) {
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.SESSION_ORIGIN,
                    session,
                    "getOrigin",
                    "()Ljava/lang/String;",
                    StaticSelector.ACCESS_PUBLIC));
        }

        // Auth selectors
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.AUTH_INSTANCE,
                authMgr,
                "INSTANCE",
                "L" + authMgr + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_EXISTS,
                authMgr,
                "isExist",
                "(Ljava/lang/String;)Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_SAVE, authMgr, "save", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_LOAD, authMgr, "load", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_CLEAR, authMgr, "clear", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_CLEAR_OLD,
                authMgr,
                "clearOldData",
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_GET_DATA,
                authMgr,
                "getData",
                "()L" + authData + ";",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_DATA_GET_APPS,
                authData,
                "getApps",
                "()Ljava/util/Map;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_ENTRY_ACCESS_TIME,
                authEntry,
                "getAccessTime",
                "()J",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_ENTRY_AUTHORIZED,
                authEntry,
                "isAuthorized",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_ENTRY_UNAUTHORIZED,
                authEntry,
                "isUnauthorized",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));

        if (v2Auth) {
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_GET_V2,
                    authMgr,
                    "getAuth",
                    "(Ljava/lang/String;Ljava/lang/String;)Z",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_SET_V2,
                    authMgr,
                    "setAuth",
                    "(Ljava/lang/String;Ljava/lang/String;Z)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_RESET, authMgr, "reset", "()V", StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_ENTRY_ORIGIN,
                    authEntry,
                    "getOrigin",
                    "()Ljava/lang/String;",
                    StaticSelector.ACCESS_PUBLIC));
        } else {
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_GET_V1,
                    authMgr,
                    "getAuth",
                    "(Ljava/lang/String;)Z",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_SET_V1,
                    authMgr,
                    "setAuth",
                    "(Ljava/lang/String;Z)V",
                    StaticSelector.ACCESS_PUBLIC));
        }

        return TestVerifiedResolvers.create(
                version,
                ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                Set.of(ExternalAppIntegrationVerificationManifest.CAPABILITY_ID),
                Map.of(ExternalAppIntegrationVerificationManifest.CAPABILITY_ID, List.of("structure")),
                selectors,
                RuntimeExternalAppLinkServiceTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver createConfigResolver(final String version) {
        final String cfg = internalName(SyntheticConfig.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.field(
                        "cubism.editor-command.config.instance",
                        cfg,
                        "INSTANCE",
                        "L" + cfg + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        "cubism.editor-command.config.read",
                        cfg,
                        "read",
                        "(Ljava/lang/String;Z)Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-command.config.write",
                        cfg,
                        "write",
                        "(Ljava/lang/String;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                version,
                "editor-top-menu",
                Set.of("cubism.editor-command.config"),
                Map.of("cubism.editor-command.config", List.of("structure")),
                selectors,
                RuntimeExternalAppLinkServiceTest.class.getClassLoader());
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    @FunctionalInterface
    public interface SyntheticFunction0 {
        Object invoke();
    }

    public static final class SyntheticHost {
        static final SyntheticServer SERVER = new SyntheticServer();
        static boolean remoteConnect;

        static void reset() {
            SERVER.connected = false;
            SERVER.port = 22033;
            SERVER.failOnPort = -1;
            SERVER.callback = null;
            SERVER.sessions.clear();
            remoteConnect = false;
            SyntheticAuthManager.INSTANCE.resetState();
            SyntheticConfig.INSTANCE.values.clear();
        }
    }

    public static final class SyntheticManager {
        public static final SyntheticManager INSTANCE = new SyntheticManager();

        public SyntheticServer getInstance() {
            return SyntheticHost.SERVER;
        }

        public void stop() {
            SyntheticHost.SERVER.connected = false;
        }
    }

    public static final class SyntheticCompanion {
        public void setRemoteConnect(final boolean allow) {
            SyntheticHost.remoteConnect = allow;
        }
    }

    public static final class SyntheticServer {
        public static final SyntheticCompanion COMPANION = new SyntheticCompanion();

        public boolean connected;
        public int port = 22033;
        public int failOnPort = -1;
        public SyntheticFunction0 callback;
        public final List<SyntheticSession> sessions = new ArrayList<>();

        public void start() {
            if (port == failOnPort) {
                throw new IllegalStateException("Bind failed on port " + port);
            }
            connected = true;
        }

        public boolean isConnected() {
            return connected;
        }

        public int getPort() {
            return port;
        }

        public void setPort(final int port) {
            this.port = port;
        }

        public List<SyntheticSession> getSessions() {
            return List.copyOf(sessions);
        }

        public void setCallback(final SyntheticFunction0 callback) {
            this.callback = callback;
        }

        public static boolean isRemoteConnect() {
            return SyntheticHost.remoteConnect;
        }
    }

    public static final class SyntheticSession {
        private final String id;
        private final String name;
        private final String token;
        private final String origin;
        private final boolean authorized;
        private final boolean connected;

        public SyntheticSession(
                final String id,
                final String name,
                final String token,
                final String origin,
                final boolean authorized,
                final boolean connected) {
            this.id = id;
            this.name = name;
            this.token = token;
            this.origin = origin;
            this.authorized = authorized;
            this.connected = connected;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getToken() {
            return token;
        }

        public String getOrigin() {
            return origin;
        }

        public boolean isAuthorized() {
            return authorized;
        }

        public boolean isConnected() {
            return connected;
        }
    }

    public static final class SyntheticAuthEntry {
        public long accessTime = 1700000000000L;
        public boolean authorized;
        public boolean unauthorized;
        public String origin = "";

        public long getAccessTime() {
            return accessTime;
        }

        public boolean isAuthorized() {
            return authorized;
        }

        public boolean isUnauthorized() {
            return unauthorized;
        }

        public String getOrigin() {
            return origin;
        }
    }

    public static final class SyntheticAuthData {
        public final Map<String, SyntheticAuthEntry> apps = new LinkedHashMap<>();

        public Map<String, SyntheticAuthEntry> getApps() {
            return apps;
        }
    }

    public static final class SyntheticAuthManager {
        public static final SyntheticAuthManager INSTANCE = new SyntheticAuthManager();

        public final SyntheticAuthData data = new SyntheticAuthData();
        public int saveCalls;
        public int clearOldCalls;
        public int resetCalls;
        public int clearCalls;

        void resetState() {
            data.apps.clear();
            saveCalls = 0;
            clearOldCalls = 0;
            resetCalls = 0;
            clearCalls = 0;
        }

        public boolean isExist(final String token) {
            return data.apps.containsKey(token);
        }

        public boolean getAuth(final String token) {
            final SyntheticAuthEntry entry = data.apps.get(token);
            return entry != null && entry.authorized;
        }

        public boolean getAuth(final String token, final String origin) {
            final SyntheticAuthEntry entry = data.apps.get(token);
            if (entry == null || !entry.authorized) {
                return false;
            }
            return origin == null || origin.isEmpty() || origin.equals(entry.origin);
        }

        public void setAuth(final String token, final boolean authorized) {
            final SyntheticAuthEntry entry = data.apps.computeIfAbsent(token, k -> new SyntheticAuthEntry());
            entry.authorized = authorized;
            entry.unauthorized = !authorized;
        }

        public void setAuth(final String token, final String origin, final boolean authorized) {
            final SyntheticAuthEntry entry = data.apps.computeIfAbsent(token, k -> new SyntheticAuthEntry());
            entry.origin = origin == null ? "" : origin;
            entry.authorized = authorized;
            entry.unauthorized = !authorized;
        }

        public void save() {
            saveCalls++;
        }

        public void load() {}

        public void clearOldData() {
            clearOldCalls++;
        }

        public void reset() {
            resetCalls++;
            data.apps.clear();
        }

        public void clear() {
            clearCalls++;
            data.apps.clear();
        }

        public SyntheticAuthData getData() {
            return data;
        }
    }

    public static final class SyntheticConfig {
        public static final SyntheticConfig INSTANCE = new SyntheticConfig();
        public final Map<String, Object> values = new LinkedHashMap<>();

        public Object read(final String key, final boolean defaultValue) {
            return values.getOrDefault(key, defaultValue);
        }

        public void write(final String key, final Object value) {
            if (value == null) {
                values.remove(key);
            } else {
                values.put(key, value);
            }
        }
    }
}
