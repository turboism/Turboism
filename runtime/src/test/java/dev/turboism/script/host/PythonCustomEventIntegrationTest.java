package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.CorePluginDescriptor;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonCustomEventIntegrationTest {

    private static final String PY_PROVIDER = "dev.example.py-provider";
    private static final String JAVA_PROVIDER = "dev.example.java-provider";
    private static final String PY_CONSUMER = "dev.example.py-consumer";
    private static final String JAVA_CONSUMER = "dev.example.java-consumer";
    private static final String TOPIC_ALERT = "demo.alert";
    private static final String TOPIC_METRICS = "demo.metrics";
    private static final String TOPIC_PING = "demo.ping";
    private static final List<String> ALL_RESERVED_WIRE_TAGS = List.of(
            "$h", "$t", "$e", "$r", "$cls", "$cb", "$cbm", "$shm", "$arr", "$err", "$map", "$tx_ref", "$fut", "$stream",
            "$p");
    private static final String ENVELOPE_TYPE = PluginCustomEvent.class.getName();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path home;

    @Test
    void pythonProviderDeliversToPythonAndJavaConsumersAndRejectsHandleSmuggling() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 2, 16);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginDescriptor pyProviderDesc = descriptor(
                PY_PROVIDER,
                "1.3.0",
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_ALERT, "1.1.0", ENVELOPE_TYPE)),
                List.of());
        final PluginDescriptor pyConsumerDesc = descriptor(
                PY_CONSUMER,
                "1.0.0",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        PY_PROVIDER, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        PY_PROVIDER, TOPIC_ALERT, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));
        final PluginDescriptor javaConsumerDesc = descriptor(
                JAVA_CONSUMER,
                "1.0.0",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        PY_PROVIDER, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        PY_PROVIDER, TOPIC_ALERT, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));

        broker.preflight(pyProviderDesc);
        broker.preflight(pyConsumerDesc);
        broker.preflight(javaConsumerDesc);

        final RuntimeEventBroker.Owner pyProviderOwner = broker.admit(pyProviderDesc);
        final RuntimeEventBroker.Owner pyConsumerOwner = broker.admit(pyConsumerDesc);
        final RuntimeEventBroker.Owner javaConsumerOwner = broker.admit(javaConsumerDesc);

        final List<PluginPermission> eventPerms = List.of(
                permission(PermissionIds.TURBOISM_EVENT_PUBLISH),
                permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                permission(PermissionIds.TURBOISM_FILE_WRITE));
        final Set<String> permIds = Set.of(
                PermissionIds.TURBOISM_EVENT_PUBLISH,
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_FILE_WRITE);

        final PluginEventBus pyProviderBus =
                new PluginEventBus(broker, pyProviderOwner.key(), PermissionChecker.from(eventPerms));
        final PluginEventBus pyConsumerBus =
                new PluginEventBus(broker, pyConsumerOwner.key(), PermissionChecker.from(eventPerms));
        final PluginEventBus javaConsumerBus =
                new PluginEventBus(broker, javaConsumerOwner.key(), PermissionChecker.from(eventPerms));

        final CountDownLatch javaReceivedLatch = new CountDownLatch(1);
        final AtomicReference<PluginCustomEvent> javaReceived = new AtomicReference<>();
        javaConsumerBus.subscribeCustom(PY_PROVIDER, TOPIC_ALERT, EventPriority.NORMAL, event -> {
            javaReceived.set(event);
            javaReceivedLatch.countDown();
        });

        final Path pyConsumerDir = Files.createDirectories(home.resolve("plugins/py-consumer"));
        final Path pyConsumerDataDir = Files.createDirectories(home.resolve("data/py-consumer"));
        final Path pyConsumerOut = pyConsumerDataDir.resolve("received.txt");
        final Path pyConsumerEntry = pyConsumerDir.resolve("main.py");
        Files.writeString(
                pyConsumerEntry, """
                import json
                from pathlib import Path
                from turboism import EventPriority, subscribe_event

                OUT = Path("%s")
                records = []

                def _record(kind, event):
                    records.append({
                        "kind": kind,
                        "provider_id": event.provider_id,
                        "event_id": event.event_id,
                        "contract_version": event.contract_version,
                        "message": event.payload["message"],
                        "count": event.payload["count"],
                        "tags": event.payload["tags"],
                        "raw": list(event.payload["raw"]),
                    })
                    if len(records) >= 2:
                        tmp = OUT.with_suffix(".tmp")
                        tmp.write_text(json.dumps(records), encoding="utf-8")
                        tmp.replace(OUT)

                class ConsumerPlugin:
                    def init(self, ctx):
                        self.ctx = ctx
                        self.reg = None

                    @subscribe_event(provider_id="dev.example.py-provider", event_id="demo.alert", priority=EventPriority.LOW)
                    def on_annotated(self, event):
                        _record("annotated", event)

                    def enable(self):
                        self.reg = self.ctx.event_bus().subscribe_custom(
                            "dev.example.py-provider",
                            "demo.alert",
                            EventPriority.HIGH,
                            lambda event: _record("imperative", event),
                        )
                        # Undeclared topic subscription must fail cleanly.
                        try:
                            self.ctx.event_bus().subscribe_custom(
                                "dev.example.py-provider",
                                "demo.undeclared",
                                lambda event: None,
                            )
                            raise AssertionError("undeclared subscribe_custom unexpectedly succeeded")
                        except Exception:
                            pass

                    def disable(self):
                        if self.reg is not None:
                            self.reg.close()
                            self.reg = None

                PLUGIN = ConsumerPlugin()
                """.formatted(pyConsumerOut.toString().replace("\\", "\\\\")));

        final Path pyProviderDir = home.resolve("plugins/py-provider");
        Files.createDirectories(pyProviderDir);
        final Path pyProviderEntry = pyProviderDir.resolve("main.py");
        Files.writeString(pyProviderEntry, """
                class ProviderPlugin:
                    def init(self, ctx):
                        self.ctx = ctx

                    def enable(self):
                        # Host handle smuggling inside custom event payload must be rejected.
                        try:
                            self.ctx.event_bus().publish_custom("demo.alert", {"leaked": self.ctx})
                            raise AssertionError("handle smuggling unexpectedly succeeded")
                        except Exception:
                            pass

                        self.ctx.event_bus().publish_custom(
                            "demo.alert",
                            {
                                "message": "hello-from-python",
                                "count": 7,
                                "tags": ["a", "b"],
                                "raw": b"\\x01\\x02\\x03",
                                "nested": {"ok": True},
                            },
                        )

                PLUGIN = ProviderPlugin()
                """);

        final DisposableScope providerScope = new DisposableScope();
        final DisposableScope consumerScope = new DisposableScope();
        final PluginContext pyProviderCtx = FakePluginContext.builder()
                .descriptor(pyProviderDesc)
                .disposableScope(providerScope)
                .eventBus(pyProviderBus)
                .permissions(eventPerms)
                .build();
        final PluginContext pyConsumerCtx = FakePluginContext.builder()
                .descriptor(pyConsumerDesc)
                .disposableScope(consumerScope)
                .eventBus(pyConsumerBus)
                .paths(FakePluginPaths.of(pyConsumerDataDir))
                .permissions(eventPerms)
                .build();

        try (PythonHostManager host = new PythonHostManager(config, msg -> {}, scheduler)) {
            final PythonHostManager.PluginSession providerSession = host.initPlugin(
                    PY_PROVIDER,
                    pyProviderEntry,
                    "PLUGIN",
                    permIds,
                    pyProviderCtx,
                    providerScope,
                    null,
                    null,
                    pyProviderDesc);
            final PythonHostManager.PluginSession consumerSession = host.initPlugin(
                    PY_CONSUMER,
                    pyConsumerEntry,
                    "PLUGIN",
                    permIds,
                    pyConsumerCtx,
                    consumerScope,
                    null,
                    null,
                    pyConsumerDesc);

            assertEquals(pyProviderDesc, providerSession.gatewaySession().pluginDescriptor());
            assertEquals(pyConsumerDesc, consumerSession.gatewaySession().pluginDescriptor());

            pyProviderOwner.activate();
            pyConsumerOwner.activate();
            javaConsumerOwner.activate();

            host.enablePlugin(consumerSession);
            host.enablePlugin(providerSession);

            // Verify Java consumer received the Python-published custom event.
            assertTrue(javaReceivedLatch.await(10, TimeUnit.SECONDS), "Java consumer did not receive event");
            final PluginCustomEvent receivedByJava = javaReceived.get();
            assertEquals(PY_PROVIDER, receivedByJava.providerId());
            assertEquals(TOPIC_ALERT, receivedByJava.eventId());
            assertEquals("1.1.0", receivedByJava.contractVersion());
            assertEquals("hello-from-python", receivedByJava.payload().get("message"));
            assertEquals(7, ((Number) receivedByJava.payload().get("count")).intValue());
            assertEquals(List.of("a", "b"), receivedByJava.payload().get("tags"));
            assertArrayEquals(
                    new byte[] {1, 2, 3}, (byte[]) receivedByJava.payload().get("raw"));

            // Wait for Python consumer file written on async event callback (event-driven file check).
            final long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (!Files.exists(pyConsumerOut) && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(Files.exists(pyConsumerOut), "Python consumer did not receive both callbacks");
            final String content = Files.readString(pyConsumerOut);
            assertTrue(content.contains("\"kind\": \"imperative\""), content);
            assertTrue(content.contains("\"kind\": \"annotated\""), content);
            assertTrue(content.contains("\"provider_id\": \"dev.example.py-provider\""), content);
            assertTrue(content.contains("\"contract_version\": \"1.1.0\""), content);
            assertTrue(content.contains("\"message\": \"hello-from-python\""), content);

            host.disablePlugin(providerSession);
            host.disablePlugin(consumerSession);
            host.shutdownPlugin(providerSession);
            host.shutdownPlugin(consumerSession);
        } finally {
            providerScope.close();
            consumerScope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void javaProviderDeliversToPythonConsumer() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 2, 16);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginDescriptor javaProviderDesc = descriptor(
                JAVA_PROVIDER,
                "1.0.0",
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_METRICS, "1.0.0", ENVELOPE_TYPE)),
                List.of());
        final PluginDescriptor pyConsumerDesc = descriptor(
                PY_CONSUMER,
                "1.0.0",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        JAVA_PROVIDER, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        JAVA_PROVIDER, TOPIC_METRICS, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));

        final RuntimeEventBroker.Owner javaProviderOwner = broker.admit(javaProviderDesc);
        final RuntimeEventBroker.Owner pyConsumerOwner = broker.admit(pyConsumerDesc);

        final List<PluginPermission> eventPerms = List.of(
                permission(PermissionIds.TURBOISM_EVENT_PUBLISH),
                permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                permission(PermissionIds.TURBOISM_FILE_WRITE));
        final Set<String> permIds = Set.of(
                PermissionIds.TURBOISM_EVENT_PUBLISH,
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_FILE_WRITE);

        final PluginEventBus javaProviderBus =
                new PluginEventBus(broker, javaProviderOwner.key(), PermissionChecker.from(eventPerms));
        final PluginEventBus pyConsumerBus =
                new PluginEventBus(broker, pyConsumerOwner.key(), PermissionChecker.from(eventPerms));

        final Path pyPluginDir = Files.createDirectories(home.resolve("plugins/java-to-py-consumer"));
        final Path pyDataDir = Files.createDirectories(home.resolve("data/java-to-py-consumer"));
        final Path pyOut = pyDataDir.resolve("received.txt");
        final Path pyEntry = pyPluginDir.resolve("main.py");
        Files.writeString(pyEntry, """
                import json
                from pathlib import Path
                from turboism import EventPriority

                OUT = Path("%s")

                class MetricsConsumer:
                    def init(self, ctx):
                        self.ctx = ctx

                    def enable(self):
                        def on_metrics(event):
                            tmp = OUT.with_suffix(".tmp")
                            tmp.write_text(json.dumps({
                                "provider_id": event.provider_id,
                                "event_id": event.event_id,
                                "contract_version": event.contract_version,
                                "fps": event.payload["fps"],
                                "label": event.payload["label"],
                            }), encoding="utf-8")
                            tmp.replace(OUT)
                        self.reg = self.ctx.event_bus().subscribe_custom(
                            "dev.example.java-provider",
                            "demo.metrics",
                            EventPriority.NORMAL,
                            on_metrics,
                        )

                    def disable(self):
                        if getattr(self, "reg", None) is not None:
                            self.reg.close()

                PLUGIN = MetricsConsumer()
                """.formatted(pyOut.toString().replace("\\", "\\\\")));

        final DisposableScope consumerScope = new DisposableScope();
        final PluginContext pyConsumerCtx = FakePluginContext.builder()
                .descriptor(pyConsumerDesc)
                .disposableScope(consumerScope)
                .eventBus(pyConsumerBus)
                .paths(FakePluginPaths.of(pyDataDir))
                .permissions(eventPerms)
                .build();

        try (PythonHostManager host = new PythonHostManager(config, msg -> {}, scheduler)) {
            final PythonHostManager.PluginSession consumerSession = host.initPlugin(
                    PY_CONSUMER, pyEntry, "PLUGIN", permIds, pyConsumerCtx, consumerScope, null, null, pyConsumerDesc);
            javaProviderOwner.activate();
            pyConsumerOwner.activate();

            host.enablePlugin(consumerSession);
            javaProviderBus.publishCustom(TOPIC_METRICS, Map.of("fps", 60, "label", "from-java"));

            final long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (!Files.exists(pyOut) && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(Files.exists(pyOut), "Python consumer did not receive Java-published custom event");
            final String content = Files.readString(pyOut);
            assertTrue(content.contains("\"provider_id\": \"dev.example.java-provider\""), content);
            assertTrue(content.contains("\"event_id\": \"demo.metrics\""), content);
            assertTrue(content.contains("\"contract_version\": \"1.0.0\""), content);
            assertTrue(content.contains("\"fps\": 60"), content);
            assertTrue(content.contains("\"label\": \"from-java\""), content);

            host.disablePlugin(consumerSession);
            host.shutdownPlugin(consumerSession);
        } finally {
            consumerScope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void reservedWireTagKeysRoundTripJavaToPythonAndBackToJava() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 2, 16);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);

        final PluginDescriptor javaProviderDesc = descriptor(
                JAVA_PROVIDER,
                "1.0.0",
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_METRICS, "1.0.0", ENVELOPE_TYPE)),
                List.of());
        final PluginDescriptor pyRelayDesc = descriptor(
                PY_PROVIDER,
                "1.0.0",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        JAVA_PROVIDER, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_ALERT, "1.0.0", ENVELOPE_TYPE)),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        JAVA_PROVIDER, TOPIC_METRICS, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));
        final PluginDescriptor javaConsumerDesc = descriptor(
                JAVA_CONSUMER,
                "1.0.0",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        PY_PROVIDER, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        PY_PROVIDER, TOPIC_ALERT, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));

        broker.preflight(javaProviderDesc);
        broker.preflight(pyRelayDesc);
        broker.preflight(javaConsumerDesc);

        final RuntimeEventBroker.Owner javaProviderOwner = broker.admit(javaProviderDesc);
        final RuntimeEventBroker.Owner pyRelayOwner = broker.admit(pyRelayDesc);
        final RuntimeEventBroker.Owner javaConsumerOwner = broker.admit(javaConsumerDesc);

        final List<PluginPermission> eventPerms = List.of(
                permission(PermissionIds.TURBOISM_EVENT_PUBLISH), permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE));
        final Set<String> permIds =
                Set.of(PermissionIds.TURBOISM_EVENT_PUBLISH, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);

        final PluginEventBus javaProviderBus =
                new PluginEventBus(broker, javaProviderOwner.key(), PermissionChecker.from(eventPerms));
        final PluginEventBus pyRelayBus =
                new PluginEventBus(broker, pyRelayOwner.key(), PermissionChecker.from(eventPerms));
        final PluginEventBus javaConsumerBus =
                new PluginEventBus(broker, javaConsumerOwner.key(), PermissionChecker.from(eventPerms));

        final CountDownLatch relayedLatch = new CountDownLatch(1);
        final AtomicReference<PluginCustomEvent> relayedEvent = new AtomicReference<>();
        javaConsumerBus.subscribeCustom(PY_PROVIDER, TOPIC_ALERT, EventPriority.NORMAL, event -> {
            relayedEvent.set(event);
            relayedLatch.countDown();
        });

        final Path pyRelayDir = Files.createDirectories(home.resolve("plugins/py-relay"));
        final Path pyRelayEntry = pyRelayDir.resolve("main.py");
        Files.writeString(pyRelayEntry, """
                from turboism import EventPriority

                class RelayPlugin:
                    def init(self, ctx):
                        self.ctx = ctx
                        self.reg = None

                    def enable(self):
                        def on_metrics(event):
                            self.ctx.event_bus().publish_custom("demo.alert", event.payload)

                        self.reg = self.ctx.event_bus().subscribe_custom(
                            "dev.example.java-provider",
                            "demo.metrics",
                            EventPriority.NORMAL,
                            on_metrics,
                        )

                    def disable(self):
                        if self.reg is not None:
                            self.reg.close()
                            self.reg = None

                PLUGIN = RelayPlugin()
                """);

        final Map<String, Object> expectedNested = new LinkedHashMap<>();
        final Map<String, Object> expectedPayload = new LinkedHashMap<>();
        for (int i = 0; i < ALL_RESERVED_WIRE_TAGS.size(); i++) {
            final String tag = ALL_RESERVED_WIRE_TAGS.get(i);
            expectedPayload.put(tag, "top-" + i);
            expectedNested.put(tag, "nested-" + i);
        }
        expectedPayload.put("nested", expectedNested);

        final DisposableScope relayScope = new DisposableScope();
        final PluginContext pyRelayCtx = FakePluginContext.builder()
                .descriptor(pyRelayDesc)
                .disposableScope(relayScope)
                .eventBus(pyRelayBus)
                .permissions(eventPerms)
                .build();

        try (PythonHostManager host = new PythonHostManager(config, msg -> {}, scheduler)) {
            final PythonHostManager.PluginSession relaySession = host.initPlugin(
                    PY_PROVIDER, pyRelayEntry, "PLUGIN", permIds, pyRelayCtx, relayScope, null, null, pyRelayDesc);

            javaProviderOwner.activate();
            pyRelayOwner.activate();
            javaConsumerOwner.activate();

            host.enablePlugin(relaySession);
            javaProviderBus.publishCustom(TOPIC_METRICS, expectedPayload);

            assertTrue(relayedLatch.await(10, TimeUnit.SECONDS), "Java consumer did not receive relayed event");
            final PluginCustomEvent received = relayedEvent.get();
            assertEquals(PY_PROVIDER, received.providerId());
            assertEquals(TOPIC_ALERT, received.eventId());
            assertEquals(expectedPayload, received.payload());

            host.disablePlugin(relaySession);
            host.shutdownPlugin(relaySession);
        } finally {
            relayScope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void pythonPublishCustomRejectsNonPureDataTypesAndAcceptsNullOrOmittedPayload() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 2, 16);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);

        final PluginDescriptor pyProviderDesc = descriptor(
                PY_PROVIDER,
                "1.0.0",
                List.of(),
                List.of(
                        new CorePluginDescriptor.CoreEventExport(TOPIC_ALERT, "1.0.0", ENVELOPE_TYPE),
                        new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "1.0.0", ENVELOPE_TYPE)),
                List.of());
        final PluginDescriptor javaConsumerDesc = descriptor(
                JAVA_CONSUMER,
                "1.0.0",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        PY_PROVIDER, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(
                        new CorePluginDescriptor.CoreEventImport(
                                PY_PROVIDER, TOPIC_ALERT, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true),
                        new CorePluginDescriptor.CoreEventImport(
                                PY_PROVIDER, TOPIC_PING, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));

        broker.preflight(pyProviderDesc);
        broker.preflight(javaConsumerDesc);

        final RuntimeEventBroker.Owner pyProviderOwner = broker.admit(pyProviderDesc);
        final RuntimeEventBroker.Owner javaConsumerOwner = broker.admit(javaConsumerDesc);

        final List<PluginPermission> eventPerms = List.of(
                permission(PermissionIds.TURBOISM_EVENT_PUBLISH), permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE));
        final Set<String> permIds =
                Set.of(PermissionIds.TURBOISM_EVENT_PUBLISH, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);

        final PluginEventBus pyProviderBus =
                new PluginEventBus(broker, pyProviderOwner.key(), PermissionChecker.from(eventPerms));
        final PluginEventBus javaConsumerBus =
                new PluginEventBus(broker, javaConsumerOwner.key(), PermissionChecker.from(eventPerms));

        final AtomicInteger alertDeliveries = new AtomicInteger();
        javaConsumerBus.subscribeCustom(
                PY_PROVIDER, TOPIC_ALERT, EventPriority.NORMAL, event -> alertDeliveries.incrementAndGet());

        final CountDownLatch pingLatch = new CountDownLatch(2);
        final List<PluginCustomEvent> pingEvents = new CopyOnWriteArrayList<>();
        javaConsumerBus.subscribeCustom(PY_PROVIDER, TOPIC_PING, EventPriority.NORMAL, event -> {
            pingEvents.add(event);
            pingLatch.countDown();
        });

        final Path pyProviderDir = Files.createDirectories(home.resolve("plugins/py-strict-provider"));
        final Path pyProviderDataDir = Files.createDirectories(home.resolve("data/py-strict-provider"));
        final Path pyProviderEntry = pyProviderDir.resolve("main.py");
        Files.writeString(pyProviderEntry, """
                from pathlib import Path
                from turboism._runtime import BridgeConnection, _HostPathStr
                from turboism.event import PluginCustomEvent

                class StrictProviderPlugin:
                    def init(self, ctx):
                        self.ctx = ctx

                    def enable(self):
                        bus = self.ctx.event_bus()
                        active_host_path = self.ctx.paths().data_dir()
                        closed_conn = BridgeConnection.__new__(BridgeConnection)
                        closed_conn._closed = True
                        closed_host_path = _HostPathStr("/tmp/closed", closed_conn, "tok-closed")

                        bad_payloads = [
                            {"path": Path("/tmp/a")},
                            {"active_host_path": active_host_path},
                            {"closed_host_path": closed_host_path},
                            {"set_val": {1, 2}},
                            {"tuple_val": (1, 2)},
                            {"handle": self.ctx},
                        ]
                        for bad in bad_payloads:
                            try:
                                bus.publish_custom("demo.alert", bad)
                                raise AssertionError(f"publish_custom unexpectedly accepted {bad!r}")
                            except TypeError:
                                pass
                            try:
                                PluginCustomEvent.sanitize_payload(bad)
                                raise AssertionError(f"sanitize_payload unexpectedly accepted {bad!r}")
                            except TypeError:
                                pass

                        assert PluginCustomEvent.sanitize_payload() == {}
                        assert PluginCustomEvent.sanitize_payload(None) == {}
                        assert PluginCustomEvent.sanitize_payload({"$h": "ok", "nested": {"$map": "v"}}) == {
                            "$h": "ok",
                            "nested": {"$map": "v"},
                        }

                        # Omitted payload and explicit None must both route as empty maps.
                        bus.publish_custom("demo.ping")
                        bus.publish_custom("demo.ping", None)

                PLUGIN = StrictProviderPlugin()
                """);

        final DisposableScope providerScope = new DisposableScope();
        final PluginContext pyProviderCtx = FakePluginContext.builder()
                .descriptor(pyProviderDesc)
                .disposableScope(providerScope)
                .eventBus(pyProviderBus)
                .paths(FakePluginPaths.of(pyProviderDataDir))
                .permissions(eventPerms)
                .build();

        try (PythonHostManager host = new PythonHostManager(config, msg -> {}, scheduler)) {
            final PythonHostManager.PluginSession providerSession = host.initPlugin(
                    PY_PROVIDER,
                    pyProviderEntry,
                    "PLUGIN",
                    permIds,
                    pyProviderCtx,
                    providerScope,
                    null,
                    null,
                    pyProviderDesc);

            pyProviderOwner.activate();
            javaConsumerOwner.activate();

            host.enablePlugin(providerSession);

            assertTrue(pingLatch.await(10, TimeUnit.SECONDS), "Java consumer did not receive both ping events");
            assertEquals(2, pingEvents.size());
            assertEquals(Map.of(), pingEvents.get(0).payload());
            assertEquals(Map.of(), pingEvents.get(1).payload());
            assertEquals(0, alertDeliveries.get(), "Rejected non-pure-data payloads must never be routed");

            host.disablePlugin(providerSession);
            host.shutdownPlugin(providerSession);
        } finally {
            providerScope.close();
            scheduler.shutdown();
        }
    }

    private static PluginDescriptor descriptor(
            final String id,
            final String version,
            final List<PluginDescriptor.DependencyRef> dependencies,
            final List<PluginDescriptor.EventExport> exports,
            final List<PluginDescriptor.EventImport> imports) {
        return new CorePluginDescriptor(
                id,
                id,
                version,
                "",
                List.of("dev.example.Plugin"),
                "[0.67.0,1.0.0)",
                List.of(new CorePluginDescriptor.CoreAuthor("Example", Optional.empty())),
                "",
                Optional.of("https://example.invalid"),
                List.of(),
                new CorePluginDescriptor.CoreI18n("example.messages", List.of()),
                dependencies,
                List.of(),
                List.of(),
                new CorePluginDescriptor.CoreEnvironment(false, "none"),
                Optional.of("development"),
                List.of(),
                exports,
                imports,
                List.of(),
                false);
    }

    private static PluginPermission permission(final String id) {
        return new TestPermission(id, "", "");
    }

    private record TestPermission(String id, String scope, String reason) implements PluginPermission {}
}
