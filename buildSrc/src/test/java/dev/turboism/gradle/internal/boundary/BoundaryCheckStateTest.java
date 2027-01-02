package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.gradle.api.logging.Logger;
import org.gradle.api.tasks.CacheableTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for {@link BoundaryCheckState} and {@link AbstractBoundaryCheckTask}. */
class BoundaryCheckStateTest {

    @Test
    void rejectMarksFailureAndLogsErrorMessage() {
        List<String> errorMessages = new ArrayList<>();
        Logger logger = recordingErrorLogger(errorMessages);
        BoundaryCheckState state = new BoundaryCheckState(logger);

        assertFalse(state.hasFailed());
        assertNotNull(state.waivers());

        state.reject("first violation");
        state.reject("second violation");

        assertTrue(state.hasFailed());
        assertEquals(List.of("first violation", "second violation"), errorMessages);
    }

    @Test
    void claimFileDeduplicatesByRuleFamilyAndCanonicalPath(@TempDir Path tempDir) throws IOException {
        Path nestedDir = Files.createDirectories(tempDir.resolve("sub"));
        Path sourceFile = Files.writeString(tempDir.resolve("Sample.java"), "class Sample {}");
        File nonCanonicalRef = nestedDir.resolve("../Sample.java").toFile();

        BoundaryCheckState state = new BoundaryCheckState(recordingErrorLogger(new ArrayList<>()));

        assertTrue(state.claimFile("universal", sourceFile.toFile()));
        assertFalse(state.claimFile("universal", sourceFile.toFile()));
        assertFalse(state.claimFile("universal", nonCanonicalRef));
        assertTrue(state.claimFile("runtime-boundaries", nonCanonicalRef));
        assertFalse(state.claimFile("runtime-boundaries", sourceFile.toFile()));
    }

    @Test
    void resolveRootContextEnforcesExactEntriesOnlyForFullRepository(@TempDir Path tempDir) {
        Set<String> knownProjects = Set.of(":", ":sdk", ":runtime");

        AbstractBoundaryCheckTask.BoundaryRootContext fullRepo =
                AbstractBoundaryCheckTask.resolveRootContext(tempDir.toString(), "turboism-root", knownProjects);
        assertEquals(tempDir.toFile(), fullRepo.rootDir());
        assertEquals(tempDir, fullRepo.rootPath());
        assertTrue(fullRepo.enforceExactEntries());
        assertEquals(knownProjects, fullRepo.knownProjects());

        AbstractBoundaryCheckTask.BoundaryRootContext syntheticFixture =
                AbstractBoundaryCheckTask.resolveRootContext(tempDir.toString(), "fixture-root", knownProjects);
        assertEquals(tempDir.toFile(), syntheticFixture.rootDir());
        assertEquals(tempDir, syntheticFixture.rootPath());
        assertFalse(syntheticFixture.enforceExactEntries());
        assertEquals(Set.of(), syntheticFixture.knownProjects());
    }

    @Test
    void concreteBoundaryTasksDeclareCacheableTaskDirectly() {
        assertTrue(CheckModuleBoundariesTask.class.isAnnotationPresent(CacheableTask.class));
        assertTrue(CheckPluginBoundariesTask.class.isAnnotationPresent(CacheableTask.class));
        assertTrue(CheckPluginPermissionAuditTask.class.isAnnotationPresent(CacheableTask.class));
        assertFalse(AbstractBoundaryCheckTask.class.isAnnotationPresent(CacheableTask.class));
    }

    private static Logger recordingErrorLogger(List<String> errorMessages) {
        return (Logger) Proxy.newProxyInstance(
                Logger.class.getClassLoader(), new Class<?>[] {Logger.class}, (proxy, method, args) -> {
                    if ("error".equals(method.getName()) && args != null && args.length >= 1) {
                        errorMessages.add(String.valueOf(args[0]));
                        return null;
                    }
                    Class<?> returnType = method.getReturnType();
                    if (returnType == boolean.class) {
                        return false;
                    }
                    if (returnType == String.class) {
                        return "test-logger";
                    }
                    return null;
                });
    }
}
