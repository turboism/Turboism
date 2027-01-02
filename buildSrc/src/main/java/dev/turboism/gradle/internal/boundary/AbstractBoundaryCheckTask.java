package dev.turboism.gradle.internal.boundary;

import java.io.File;
import java.nio.file.Path;
import java.util.Set;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;

/**
 * Shared configuration-cache-compatible base task for boundary verification gates.
 *
 * <p>Concrete subclasses must declare {@code @CacheableTask} explicitly because Gradle does not
 * inherit cacheability from abstract superclasses.
 */
public abstract class AbstractBoundaryCheckTask extends DefaultTask {

    private static final String FULL_REPOSITORY_ROOT_PROJECT_NAME = "turboism-root";

    /** Creates a boundary check task instance. */
    protected AbstractBoundaryCheckTask() {}

    /**
     * Root repository directory path.
     *
     * @return root repository directory path
     */
    @Input
    public abstract Property<String> getRootDirPath();

    /**
     * Root project name (used to distinguish full repo builds from synthetic fixtures).
     *
     * @return root project name (used to distinguish full repo builds from synthetic fixtures)
     */
    @Input
    public abstract Property<String> getRootProjectName();

    /**
     * Known project paths across {@code allprojects} for boundary config validation.
     *
     * @return known project paths across {@code allprojects} for boundary config validation
     */
    @Input
    public abstract SetProperty<String> getKnownBoundaryProjects();

    /**
     * Boundary convention script input file.
     *
     * @return boundary convention script input file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getBoundaryScriptFile();

    /**
     * Plugin boundary rules JSON config file.
     *
     * @return plugin boundary rules JSON config file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getPluginRulesConfigFile();

    /**
     * Settings script defining the module topology.
     *
     * @return settings script defining the module topology
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSettingsFile();

    /**
     * Persistent verification stamp written only after all checks pass.
     *
     * @return persistent verification stamp written only after all checks pass
     */
    @OutputFile
    public abstract RegularFileProperty getStampFile();

    /**
     * Resolved root directory context for a boundary check execution.
     *
     * @param rootDir root repository directory
     * @param rootPath root repository path
     * @param enforceExactEntries whether exact-entry checks apply (true only for the full repo)
     * @param knownProjects known project paths validated against boundary config files
     */
    protected record BoundaryRootContext(
            File rootDir, Path rootPath, boolean enforceExactEntries, Set<String> knownProjects) {}

    /**
     * Resolves the repository root directory, exact-entry enforcement flag, and known project set
     * from the configured task inputs.
     *
     * @return resolved root context for this boundary check execution
     */
    protected final BoundaryRootContext resolveRootContext() {
        return resolveRootContext(
                getRootDirPath().get(),
                getRootProjectName().get(),
                getKnownBoundaryProjects().get());
    }

    static BoundaryRootContext resolveRootContext(
            String rootDirPath, String rootProjectName, Set<String> knownBoundaryProjects) {
        File rootDir = new File(rootDirPath);
        Path rootPath = rootDir.toPath();
        boolean enforceExactEntries = FULL_REPOSITORY_ROOT_PROJECT_NAME.equals(rootProjectName);
        Set<String> knownProjects = enforceExactEntries ? knownBoundaryProjects : Set.of();
        return new BoundaryRootContext(rootDir, rootPath, enforceExactEntries, knownProjects);
    }

    /**
     * Loads the configured plugin boundary rules against the resolved known project set.
     *
     * @param context resolved root context supplying the known project set
     * @return parsed plugin boundary rules configuration
     */
    protected final BoundaryConfigLoader.PluginRulesConfig loadPluginRules(BoundaryRootContext context) {
        return BoundaryConfigLoader.loadPluginRules(
                getPluginRulesConfigFile().get().getAsFile().toPath(), context.knownProjects());
    }
}
