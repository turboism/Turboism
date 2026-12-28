package dev.turboism.eventprocessor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

class SubscribeEventProcessorTest {
    @Test
    void generatesDirectCatalogAndServiceProvider() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public final class Subscriber {
                @SubscribeEvent public void on(TestEvent event) { }
                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertTrue(result.succeeded());
        assertTrue(Files.isRegularFile(
                result.classes().resolve("META-INF/services/dev.turboism.sdk.event.GeneratedSubscriberCatalog")));
        assertTrue(
                Files.isRegularFile(result.generated().resolve("fixture/Subscriber__TurboismSubscriberCatalog.java")));
        final String generated =
                Files.readString(result.generated().resolve("fixture/Subscriber__TurboismSubscriberCatalog.java"));
        assertTrue(generated.contains("target::on"));
    }

    @Test
    void includesInheritedSubscribersInCanonicalOrder() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.EventPriority;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            class BaseSubscriber {
                @SubscribeEvent(priority = EventPriority.LOW)
                public void zeta(Subscriber.TestEvent event) { }
            }
            public final class Subscriber extends BaseSubscriber {
                @SubscribeEvent(priority = EventPriority.HIGH)
                public void alpha(TestEvent event) { }
                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertTrue(result.succeeded());
        final String generated =
                Files.readString(result.generated().resolve("fixture/Subscriber__TurboismSubscriberCatalog.java"));
        assertTrue(generated.contains("target::zeta"));
        assertTrue(generated.contains("target::alpha"));
        assertTrue(generated.indexOf("target::zeta") < generated.indexOf("target::alpha"));
        assertTrue(generated.contains("EventPriority.LOW, 0"));
        assertTrue(generated.contains("EventPriority.HIGH, 1"));
    }

    @Test
    void writesServiceProvidersInDeterministicOrder() throws Exception {
        final Compilation result = compile(Map.of(
                "fixture/ZSubscriber.java", """
                package fixture;
                import dev.turboism.sdk.event.SubscribeEvent;
                import dev.turboism.sdk.event.TurboismEvent;
                public final class ZSubscriber {
                    @SubscribeEvent public void on(TestEvent event) { }
                    public record TestEvent(String value) implements TurboismEvent { }
                }
                """,
                "fixture/ASubscriber.java", """
                package fixture;
                import dev.turboism.sdk.event.SubscribeEvent;
                public final class ASubscriber {
                    @SubscribeEvent public void on(ZSubscriber.TestEvent event) { }
                }
                """));

        assertTrue(result.succeeded());
        assertEquals(
                List.of(
                        "fixture.ASubscriber__TurboismSubscriberCatalog",
                        "fixture.ZSubscriber__TurboismSubscriberCatalog"),
                Files.readAllLines(result.classes()
                        .resolve("META-INF/services/dev.turboism.sdk.event.GeneratedSubscriberCatalog")));
    }

    @Test
    void distinguishesNestedAndUnderscoredEntrypointCatalogNames() throws Exception {
        final Compilation result = compile(Map.of(
                "fixture/A_B.java", """
                package fixture;
                import dev.turboism.sdk.event.SubscribeEvent;
                import dev.turboism.sdk.event.TurboismEvent;
                public final class A_B {
                    @SubscribeEvent public void on(TestEvent event) { }
                    public record TestEvent(String value) implements TurboismEvent { }
                }
                """,
                "fixture/A.java", """
                package fixture;
                import dev.turboism.sdk.event.SubscribeEvent;
                public final class A {
                    public static final class B {
                        @SubscribeEvent public void on(A_B.TestEvent event) { }
                    }
                }
                """));

        assertTrue(result.succeeded());
        assertTrue(Files.isRegularFile(result.generated().resolve("fixture/A__B__TurboismSubscriberCatalog.java")));
        assertTrue(Files.isRegularFile(result.generated().resolve("fixture/A_N_B__TurboismSubscriberCatalog.java")));
        assertEquals(
                2,
                Files.readAllLines(result.classes()
                                .resolve("META-INF/services/dev.turboism.sdk.event.GeneratedSubscriberCatalog"))
                        .size());
    }

    @Test
    void rejectsNonReifiableSubscriberTypeAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public final class Subscriber {
                @SubscribeEvent public void invalid(GenericEvent<String> event) { }
                public record GenericEvent<T>(T value) implements TurboismEvent { }
            }
            """);

        assertFalse(result.succeeded());
        assertTrue(result.diagnostics().getDiagnostics().stream()
                .anyMatch(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("reifiable")));
    }

    @Test
    void rejectsInvalidSubscriberAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.SubscribeEvent;
            public final class Subscriber {
                @SubscribeEvent private boolean invalid(String value) { return false; }
            }
            """);

        assertFalse(result.succeeded());
        assertTrue(result.diagnostics().getDiagnostics().stream()
                .anyMatch(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("subscriber")));
    }

    @Test
    void rejectsSubscriberHostedByNonPublicClass() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            final class Subscriber {
                @SubscribeEvent public void on(TestEvent event) { }
                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertFalse(result.succeeded());
        assertTrue(result.diagnostics().getDiagnostics().stream()
                .anyMatch(diagnostic -> diagnostic
                        .getMessage(java.util.Locale.ROOT)
                        .contains("subscriber owner must be a public concrete class")));
    }

    @Test
    void emitsThreadAffinityWhenNonDefault() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.EventPriority;
            import dev.turboism.sdk.event.EventThreadAffinity;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public final class Subscriber {
                @SubscribeEvent(priority = EventPriority.HIGH, thread = EventThreadAffinity.UI)
                public void onUi(TestEvent event) { }
                @SubscribeEvent
                public void onAsync(TestEvent event) { }
                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertTrue(result.succeeded());
        final String generated =
                Files.readString(result.generated().resolve("fixture/Subscriber__TurboismSubscriberCatalog.java"));
        assertTrue(generated.contains("EventPriority.HIGH, dev.turboism.sdk.event.EventThreadAffinity.UI, 1"));
        assertTrue(generated.contains("EventPriority.NORMAL, 0"));
    }

    @Test
    void rejectsSubscriberHostedByAbstractClass() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public abstract class Subscriber {
                @SubscribeEvent public void on(TestEvent event) { }
                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertFalse(result.succeeded());
        assertTrue(result.diagnostics().getDiagnostics().stream()
                .anyMatch(diagnostic -> diagnostic
                        .getMessage(java.util.Locale.ROOT)
                        .contains("subscriber owner must be a public concrete class")));
    }

    @Test
    void rejectsUiThreadAffinityForSynchronousInterceptEventAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.cubism.event.ParameterValueEvent;
            import dev.turboism.sdk.event.EventThreadAffinity;
            import dev.turboism.sdk.event.SubscribeEvent;
            public final class Subscriber {
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onBefore(ParameterValueEvent.Before event) { }
            }
            """);

        assertFalse(result.succeeded());
        assertTrue(result.diagnostics().getDiagnostics().stream()
                .anyMatch(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("EventThreadAffinity.UI")));
    }

    @Test
    void rejectsUiThreadAffinityForSynchronousObservationAndLifecycleBarrierEventsAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.cubism.event.EditorExitEvent;
            import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
            import dev.turboism.sdk.event.EventThreadAffinity;
            import dev.turboism.sdk.event.SubscribeEvent;
            public final class Subscriber {
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onExitAfter(EditorExitEvent.After event) { }
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onHistoryBefore(HistoryLifecycleEvent.Before event) { }
            }
            """);

        assertFalse(result.succeeded());
        final long uiErrors = result.diagnostics().getDiagnostics().stream()
                .filter(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("EventThreadAffinity.UI"))
                .count();
        assertEquals(2, uiErrors);
    }

    @Test
    void rejectsUiThreadAffinityForSupertypeAndSealedFamilyRootsWithSynchronousSubtypes() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.cubism.event.ParameterValueEvent;
            import dev.turboism.sdk.event.CancellableEvent;
            import dev.turboism.sdk.event.EventThreadAffinity;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public final class Subscriber {
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onRoot(TurboismEvent event) { }
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onCancellable(CancellableEvent event) { }
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onFamily(ParameterValueEvent event) { }
            }
            """);

        assertFalse(result.succeeded());
        final long uiErrors = result.diagnostics().getDiagnostics().stream()
                .filter(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("EventThreadAffinity.UI"))
                .count();
        assertEquals(3, uiErrors);
    }

    @Test
    void allowsUiThreadAffinityForAsynchronousSdkEvent() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.cubism.event.ParameterValueEvent;
            import dev.turboism.sdk.event.EventThreadAffinity;
            import dev.turboism.sdk.event.SubscribeEvent;
            public final class Subscriber {
                @SubscribeEvent(thread = EventThreadAffinity.UI)
                public void onAfter(ParameterValueEvent.After event) { }
            }
            """);

        assertTrue(result.succeeded());
    }

    @Test
    void rejectsBarePluginCustomEventAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.PluginCustomEvent;
            import dev.turboism.sdk.event.SubscribeEvent;
            public final class Subscriber {
                @SubscribeEvent
                public void onCustom(PluginCustomEvent event) { }
            }
            """);

        assertFalse(result.succeeded());
        assertTrue(result.diagnostics().getDiagnostics().stream()
                .anyMatch(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("PluginCustomEvent")));
    }

    @Test
    void rejectsIncompleteOrBlankCustomEventTopicAttributesAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.PluginCustomEvent;
            import dev.turboism.sdk.event.SubscribeEvent;
            public final class Subscriber {
                @SubscribeEvent(providerId = "dev.example.provider")
                public void missingEventId(PluginCustomEvent event) { }

                @SubscribeEvent(eventId = "sync.completed")
                public void missingProviderId(PluginCustomEvent event) { }

                @SubscribeEvent(providerId = "   ", eventId = "sync.completed")
                public void blankProviderId(PluginCustomEvent event) { }

                @SubscribeEvent(providerId = "dev.example.provider", eventId = " \\t ")
                public void blankEventId(PluginCustomEvent event) { }
            }
            """);

        assertFalse(result.succeeded());
        final long topicErrors = result.diagnostics().getDiagnostics().stream()
                .filter(diagnostic ->
                        diagnostic.getMessage(java.util.Locale.ROOT).contains("non-blank providerId and eventId"))
                .count();
        assertEquals(4, topicErrors);
    }

    @Test
    void rejectsCustomTopicAttributesOnNonPluginCustomEventAtCompileTime() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public final class Subscriber {
                @SubscribeEvent(providerId = "dev.example.provider", eventId = "sync.completed")
                public void onTyped(TestEvent event) { }

                @SubscribeEvent(providerId = "dev.example.provider", eventId = "sync.completed")
                public void onRoot(TurboismEvent event) { }

                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertFalse(result.succeeded());
        final long typeErrors = result.diagnostics().getDiagnostics().stream()
                .filter(diagnostic -> diagnostic
                        .getMessage(java.util.Locale.ROOT)
                        .contains("only permitted for dev.turboism.sdk.event.PluginCustomEvent"))
                .count();
        assertEquals(2, typeErrors);
    }

    @Test
    void generatesRegisterCustomWithPriorityAffinityOrdinalAndEscaping() throws Exception {
        final Compilation result = compile("""
            package fixture;
            import dev.turboism.sdk.event.EventPriority;
            import dev.turboism.sdk.event.EventThreadAffinity;
            import dev.turboism.sdk.event.PluginCustomEvent;
            import dev.turboism.sdk.event.SubscribeEvent;
            import dev.turboism.sdk.event.TurboismEvent;
            public final class Subscriber {
                @SubscribeEvent(
                        providerId = "com.example.provider",
                        eventId = "sync.completed",
                        priority = EventPriority.HIGH,
                        thread = EventThreadAffinity.UI)
                public void betaCustom(PluginCustomEvent event) { }

                @SubscribeEvent(priority = EventPriority.LOW)
                public void alphaTyped(TestEvent event) { }

                @SubscribeEvent(
                        providerId = "com.example.\\"quoted\\"",
                        eventId = "line\\nbreak")
                public void gammaEscaped(PluginCustomEvent event) { }

                public record TestEvent(String value) implements TurboismEvent { }
            }
            """);

        assertTrue(result.succeeded());
        final String generated =
                Files.readString(result.generated().resolve("fixture/Subscriber__TurboismSubscriberCatalog.java"));
        assertTrue(
                generated.contains(
                        "registrar.register(fixture.Subscriber.TestEvent.class, dev.turboism.sdk.event.EventPriority.LOW, 0,"
                                + " \"fixture.Subscriber#alphaTyped(fixture.Subscriber.TestEvent):void\", target::alphaTyped);"));
        assertTrue(generated.contains("registrar.registerCustom(\"com.example.provider\", \"sync.completed\","
                + " dev.turboism.sdk.event.EventPriority.HIGH,"
                + " dev.turboism.sdk.event.EventThreadAffinity.UI, 1,"
                + " \"fixture.Subscriber#betaCustom(dev.turboism.sdk.event.PluginCustomEvent):void\","
                + " target::betaCustom);"));
        assertTrue(generated.contains("registrar.registerCustom(\"com.example.\\\"quoted\\\"\", \"line\\nbreak\","
                + " dev.turboism.sdk.event.EventPriority.NORMAL,"
                + " dev.turboism.sdk.event.EventThreadAffinity.ASYNC, 2,"
                + " \"fixture.Subscriber#gammaEscaped(dev.turboism.sdk.event.PluginCustomEvent):void\","
                + " target::gammaEscaped);"));
    }

    private static Compilation compile(final String source) throws Exception {
        return compile(Map.of("fixture/Subscriber.java", source));
    }

    private static Compilation compile(final Map<String, String> sourcesByPath) throws Exception {
        final Path root = Files.createTempDirectory("turboism-event-processor");
        final Path sources = root.resolve("src");
        final Path classes = root.resolve("classes");
        final Path generated = root.resolve("generated");
        Files.createDirectories(sources);
        Files.createDirectories(classes);
        Files.createDirectories(generated);
        final List<Path> sourceFiles = new java.util.ArrayList<>();
        for (Map.Entry<String, String> source : sourcesByPath.entrySet()) {
            final Path file = sources.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            sourceFiles.add(file);
        }
        sourceFiles.sort(Comparator.comparing(Path::toString));
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(
                diagnostics, java.util.Locale.ROOT, java.nio.charset.StandardCharsets.UTF_8)) {
            files.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(classes));
            files.setLocationFromPaths(StandardLocation.SOURCE_OUTPUT, List.of(generated));
            final Iterable<? extends JavaFileObject> units = files.getJavaFileObjectsFromPaths(sourceFiles);
            final boolean succeeded = compiler.getTask(
                            null,
                            files,
                            diagnostics,
                            List.of("--release", "17", "-classpath", System.getProperty("java.class.path")),
                            null,
                            units)
                    .call();
            return new Compilation(succeeded, classes, generated, diagnostics);
        }
    }

    private record Compilation(
            boolean succeeded, Path classes, Path generated, DiagnosticCollector<JavaFileObject> diagnostics) {}
}
