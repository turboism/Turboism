package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.failure.FailureBoundary;
import dev.turboism.core.event.failure.NoFailureInterception;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventSubscriberRegistrar;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.GeneratedSubscriberCatalog;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class GeneratedSubscriberCatalogLoaderTest {
    @Test
    void bootstrapLoadedEntrypointFallsBackToReflection() {
        final List<EventSubscriberDescriptor> descriptors =
                new GeneratedSubscriberCatalogLoader().inspect(List.of(new Subscriber()), null);

        assertEquals(1, descriptors.size());
        assertEquals("on", descriptors.get(0).method().getName());
    }

    @Test
    void fallsBackToReflectionWhenPluginHasNoGeneratedCatalog() throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[0], getClass().getClassLoader())) {
            final Subscriber subscriber = new Subscriber();
            final List<EventSubscriberDescriptor> descriptors =
                    new GeneratedSubscriberCatalogLoader().inspect(List.of(subscriber), loader);

            assertEquals(1, descriptors.size());
            assertEquals("on", descriptors.get(0).method().getName());
        }
    }

    @Test
    void ignoresGeneratedCatalogProvidersInheritedFromParentClasspath() throws Exception {
        final Path root = Files.createTempDirectory("parent-generated-subscriber-loader");
        final Path serviceFile = root.resolve("META-INF/services").resolve(GeneratedSubscriberCatalog.class.getName());
        Files.createDirectories(serviceFile.getParent());
        Files.writeString(serviceFile, FixtureCatalog.class.getName() + System.lineSeparator());
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {root.toUri().toURL()}, getClass().getClassLoader())) {
            final List<EventSubscriberDescriptor> descriptors =
                    new GeneratedSubscriberCatalogLoader().inspect(List.of(new Subscriber()), loader);

            assertEquals(1, descriptors.size());
            assertEquals("on", descriptors.get(0).method().getName());
        }
    }

    @Test
    void loadsExactGeneratedCatalogWithoutReflectiveMethod() throws Exception {
        final Path root = Files.createTempDirectory("generated-subscriber-loader");
        final String service = GeneratedSubscriberCatalog.class.getName();
        final Path serviceFile = root.resolve("META-INF/services").resolve(service);
        Files.createDirectories(serviceFile.getParent());
        Files.writeString(serviceFile, FixtureCatalog.class.getName() + System.lineSeparator());
        final URL testClasses =
                FixtureSubscriber.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {root.toUri().toURL(), testClasses},
                        getClass().getClassLoader()) {
                    @Override
                    protected Class<?> loadClass(final String name, final boolean resolve)
                            throws ClassNotFoundException {
                        if (name.startsWith(GeneratedSubscriberCatalogLoaderTest.class.getName() + "$Fixture")) {
                            synchronized (getClassLoadingLock(name)) {
                                Class<?> loaded = findLoadedClass(name);
                                if (loaded == null) loaded = findClass(name);
                                if (resolve) resolveClass(loaded);
                                return loaded;
                            }
                        }
                        return super.loadClass(name, resolve);
                    }
                }) {
            final Object subscriber = Class.forName(FixtureSubscriber.class.getName(), true, loader)
                    .getDeclaredConstructor()
                    .newInstance();
            final List<EventSubscriberDescriptor> descriptors =
                    new GeneratedSubscriberCatalogLoader().inspect(List.of(subscriber), loader);

            assertEquals(1, descriptors.size());
            assertEquals("on", descriptors.get(0).method().getName());
            assertEquals("event.generated", descriptors.get(0).failureBoundary());
            org.junit.jupiter.api.Assertions.assertTrue(descriptors.get(0).noFailureInterception());
            assertEquals(EventPriority.HIGH, descriptors.get(0).priority());
        }
    }

    @Test
    void catalogMatchingNoEntrypointIsDiagnosticOnly() throws Exception {
        final Path root = Files.createTempDirectory("unmatched-subscriber-loader");
        final Path serviceFile = root.resolve("META-INF/services").resolve(GeneratedSubscriberCatalog.class.getName());
        Files.createDirectories(serviceFile.getParent());
        Files.writeString(serviceFile, FixtureCatalog.class.getName() + System.lineSeparator());
        final URL testClasses =
                FixtureSubscriber.class.getProtectionDomain().getCodeSource().getLocation();
        final List<String> diagnostics = new java.util.ArrayList<>();
        RuntimeDiagnostics.install(
                (level, component, message, failure) -> diagnostics.add(level + ":" + component + ":" + message));
        try (URLClassLoader loader = fixtureLoader(root, testClasses)) {
            // FixtureCatalog targets FixtureSubscriber, but the entrypoint list holds a
            // different class: the catalog must be skipped (diagnostic only) and the
            // entrypoint must still resolve through reflection fallback.
            final List<EventSubscriberDescriptor> descriptors =
                    new GeneratedSubscriberCatalogLoader().inspect(List.of(new Subscriber()), loader);

            assertEquals(1, descriptors.size());
            assertEquals("on", descriptors.get(0).method().getName());
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(entry ->
                                    entry.contains("WARN") && entry.contains("matches no plugin entrypoint instance")),
                    "the unmatched catalog must surface as a WARN diagnostic: " + diagnostics);
        } finally {
            RuntimeDiagnostics.clear();
        }
    }

    @Test
    void rejectsDuplicateCatalogProvidersForOneEntrypoint() throws Exception {
        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> inspectWithProviders(FixtureCatalog.class, DuplicateFixtureCatalog.class));
        org.junit.jupiter.api.Assertions.assertTrue(
                failure.getMessage().contains("Duplicate generated subscriber catalog"));
    }

    @Test
    void rejectsMalformedServiceProviderMetadata() throws Exception {
        final Path root = Files.createTempDirectory("malformed-subscriber-loader");
        final Path serviceFile = root.resolve("META-INF/services").resolve(GeneratedSubscriberCatalog.class.getName());
        Files.createDirectories(serviceFile.getParent());
        Files.writeString(serviceFile, "not a valid provider name!" + System.lineSeparator());
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {root.toUri().toURL()}, getClass().getClassLoader())) {
            final IllegalArgumentException failure = assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeneratedSubscriberCatalogLoader().inspect(List.of(new Subscriber()), loader));
            assertEquals("Generated subscriber catalog is invalid", failure.getMessage());
        }
    }

    @Test
    void rejectsNonContiguousGeneratedMethodOrdinals() throws Exception {
        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class, () -> inspectWithProviders(NonContiguousFixtureCatalog.class));
        org.junit.jupiter.api.Assertions.assertTrue(
                failure.getMessage().contains("method ordinals must be contiguous"));
    }

    @Test
    void loadsGeneratedCustomCatalogWithTopicMetadataAndFailureAnnotations() throws Exception {
        final List<EventSubscriberDescriptor> descriptors = inspectWithProviders(CustomFixtureCatalog.class);

        assertEquals(1, descriptors.size());
        final EventSubscriberDescriptor descriptor = descriptors.get(0);
        assertTrue(descriptor.isCustomEvent());
        assertEquals(PluginCustomEvent.class, descriptor.eventType());
        assertEquals("dev.example.provider", descriptor.customProviderId());
        assertEquals("sync.completed", descriptor.customEventId());
        assertEquals(EventPriority.HIGH, descriptor.priority());
        assertEquals(EventThreadAffinity.UI, descriptor.threadAffinity());
        assertEquals("onCustom", descriptor.method().getName());
        assertEquals("event.custom.generated", descriptor.failureBoundary());
        assertTrue(descriptor.noFailureInterception());
    }

    @Test
    void rejectsRawPluginCustomEventInGeneratedCatalogRegister() {
        final IllegalArgumentException failure =
                assertThrows(IllegalArgumentException.class, () -> inspectWithProviders(RawCustomFixtureCatalog.class));
        assertTrue(failure.getMessage().contains("registerCustom"));
    }

    private List<EventSubscriberDescriptor> inspectWithProviders(final Class<?>... providerTypes) throws Exception {
        final Path root = Files.createTempDirectory("generated-subscriber-loader");
        final Path serviceFile = root.resolve("META-INF/services").resolve(GeneratedSubscriberCatalog.class.getName());
        Files.createDirectories(serviceFile.getParent());
        Files.writeString(
                serviceFile,
                java.util.Arrays.stream(providerTypes)
                                .map(Class::getName)
                                .collect(java.util.stream.Collectors.joining(System.lineSeparator()))
                        + System.lineSeparator());
        final URL testClasses =
                FixtureSubscriber.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = fixtureLoader(root, testClasses)) {
            final Object subscriber = Class.forName(FixtureSubscriber.class.getName(), true, loader)
                    .getDeclaredConstructor()
                    .newInstance();
            return new GeneratedSubscriberCatalogLoader().inspect(List.of(subscriber), loader);
        }
    }

    private URLClassLoader fixtureLoader(final Path root, final URL testClasses) throws Exception {
        return new URLClassLoader(
                new URL[] {root.toUri().toURL(), testClasses}, getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                if (name.startsWith(GeneratedSubscriberCatalogLoaderTest.class.getName() + "$Fixture")
                        || name.startsWith(GeneratedSubscriberCatalogLoaderTest.class.getName() + "$DuplicateFixture")
                        || name.startsWith(GeneratedSubscriberCatalogLoaderTest.class.getName() + "$CustomFixture")
                        || name.startsWith(GeneratedSubscriberCatalogLoaderTest.class.getName() + "$RawCustomFixture")
                        || name.startsWith(
                                GeneratedSubscriberCatalogLoaderTest.class.getName() + "$NonContiguousFixture")) {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) loaded = findClass(name);
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                }
                return super.loadClass(name, resolve);
            }
        };
    }

    public static final class Subscriber {
        @SubscribeEvent
        public void on(final TestEvent event) {}
    }

    public record TestEvent(String value) implements TurboismEvent {}

    public static final class FixtureSubscriber {
        @FailureBoundary("event.generated")
        @NoFailureInterception
        public void on(final TestEvent event) {}

        @FailureBoundary("event.custom.generated")
        @NoFailureInterception
        public void onCustom(final PluginCustomEvent event) {}
    }

    public static final class FixtureCatalog implements GeneratedSubscriberCatalog {
        @Override
        public Class<?> entrypointType() {
            return FixtureSubscriber.class;
        }

        @Override
        public void register(final Object entrypoint, final EventSubscriberRegistrar registrar) {
            final FixtureSubscriber target = (FixtureSubscriber) entrypoint;
            registrar.register(
                    TestEvent.class,
                    EventPriority.HIGH,
                    0,
                    FixtureSubscriber.class.getName() + "#on(" + TestEvent.class.getName() + "):void",
                    target::on);
        }
    }

    public static final class DuplicateFixtureCatalog implements GeneratedSubscriberCatalog {
        @Override
        public Class<?> entrypointType() {
            return FixtureSubscriber.class;
        }

        @Override
        public void register(final Object entrypoint, final EventSubscriberRegistrar registrar) {
            final FixtureSubscriber target = (FixtureSubscriber) entrypoint;
            registrar.register(
                    TestEvent.class,
                    EventPriority.HIGH,
                    0,
                    FixtureSubscriber.class.getName() + "#on(" + TestEvent.class.getName() + "):void",
                    target::on);
        }
    }

    public static final class NonContiguousFixtureCatalog implements GeneratedSubscriberCatalog {
        @Override
        public Class<?> entrypointType() {
            return FixtureSubscriber.class;
        }

        @Override
        public void register(final Object entrypoint, final EventSubscriberRegistrar registrar) {
            final FixtureSubscriber target = (FixtureSubscriber) entrypoint;
            registrar.register(
                    TestEvent.class,
                    EventPriority.HIGH,
                    2,
                    FixtureSubscriber.class.getName() + "#on(" + TestEvent.class.getName() + "):void",
                    target::on);
        }
    }

    public static final class CustomFixtureCatalog implements GeneratedSubscriberCatalog {
        @Override
        public Class<?> entrypointType() {
            return FixtureSubscriber.class;
        }

        @Override
        public void register(final Object entrypoint, final EventSubscriberRegistrar registrar) {
            final FixtureSubscriber target = (FixtureSubscriber) entrypoint;
            registrar.registerCustom(
                    "dev.example.provider",
                    "sync.completed",
                    EventPriority.HIGH,
                    EventThreadAffinity.UI,
                    0,
                    FixtureSubscriber.class.getName() + "#onCustom(" + PluginCustomEvent.class.getName() + "):void",
                    target::onCustom);
        }
    }

    public static final class RawCustomFixtureCatalog implements GeneratedSubscriberCatalog {
        @Override
        public Class<?> entrypointType() {
            return FixtureSubscriber.class;
        }

        @Override
        public void register(final Object entrypoint, final EventSubscriberRegistrar registrar) {
            final FixtureSubscriber target = (FixtureSubscriber) entrypoint;
            registrar.register(
                    PluginCustomEvent.class,
                    EventPriority.NORMAL,
                    0,
                    FixtureSubscriber.class.getName() + "#onCustom(" + PluginCustomEvent.class.getName() + "):void",
                    target::onCustom);
        }
    }
}
