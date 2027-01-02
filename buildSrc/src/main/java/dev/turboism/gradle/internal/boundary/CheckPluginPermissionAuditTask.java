package dev.turboism.gradle.internal.boundary;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Configuration-cache-compatible task that cross-checks plugin bytecode JDK risk-boundary calls
 * against manifest permission ids.
 */
@CacheableTask
public abstract class CheckPluginPermissionAuditTask extends DefaultTask {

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
     * Serializable entries pairing each plugin path with its descriptor and JAR paths.
     *
     * @return serializable entries pairing each plugin path with its descriptor and JAR paths
     */
    @Input
    public abstract ListProperty<BoundaryModelSnapshots.PluginPermissionAuditEntry> getPluginAuditEntries();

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
     * SDK permission vocabulary file.
     *
     * @return SDK permission vocabulary file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getPermissionVocabularyFile();

    /**
     * Built plugin JAR files.
     *
     * @return built plugin JAR files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    public abstract ConfigurableFileCollection getPluginJarFiles();

    /**
     * Plugin manifest {@code plugin.json} files.
     *
     * @return plugin manifest {@code plugin.json} files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getPluginDescriptorFiles();

    /**
     * Persistent verification stamp written only after all checks pass.
     *
     * @return persistent verification stamp written only after all checks pass
     */
    @OutputFile
    public abstract RegularFileProperty getStampFile();

    /** Executes the plugin permission audit and writes the success stamp only on full pass. */
    @TaskAction
    public void verify() {
        File rootDir = new File(getRootDirPath().get());
        Path rootPath = rootDir.toPath();
        boolean enforceExactEntries =
                "turboism-root".equals(getRootProjectName().get());
        Set<String> knownProjects =
                enforceExactEntries ? getKnownBoundaryProjects().get() : Set.of();

        BoundaryConfigLoader.PluginRulesConfig pluginRulesConfig = BoundaryConfigLoader.loadPluginRules(
                getPluginRulesConfigFile().get().getAsFile().toPath(), knownProjects);
        Map<String, Map<String, String>> permissionAuditWaivers = pluginRulesConfig.permissionAuditWaivers();

        boolean failed = false;
        Set<String> vocabulary = new LinkedHashSet<>(PermissionVocabulary.read(rootPath));
        Set<String> unexported = new LinkedHashSet<>(PluginPermissionAudit.boundaryPermissions());
        unexported.removeAll(vocabulary);
        if (!unexported.isEmpty()) {
            getLogger()
                    .error("Plugin permission audit rules name ids the SDK vocabulary does not export: " + unexported);
            failed = true;
        }

        List<BoundaryModelSnapshots.PluginPermissionAuditEntry> entries =
                getPluginAuditEntries().get();
        for (BoundaryModelSnapshots.PluginPermissionAuditEntry entry : entries) {
            Path descriptorPath = Path.of(entry.descriptorFilePath());
            String descriptorText;
            try {
                descriptorText = Files.readString(descriptorPath, StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            Set<String> declared = PluginPermissionAudit.declaredPermissionIds(descriptorText);
            Path jarPath = Path.of(entry.jarFilePath());
            String jarRelativePath = rootPath.relativize(jarPath).toString().replace('\\', '/');
            List<PluginPermissionAudit.ClassFile> classes;
            try {
                classes = PluginJarClasses.read(jarPath, jarRelativePath);
            } catch (IOException failure) {
                getLogger()
                        .error("Cannot audit " + entry.projectPath() + " at " + jarRelativePath + ": "
                                + failure.getMessage());
                failed = true;
                continue;
            }
            Map<String, String> waivers = permissionAuditWaivers.getOrDefault(entry.projectPath(), Map.of());
            List<String> violations = PluginPermissionAudit.audit(entry.projectPath(), classes, declared, waivers);
            for (String violation : violations) {
                getLogger().error(violation);
                failed = true;
            }
        }

        if (failed) {
            throw new GradleException("Plugin permission audit failed.");
        }
        getLogger().lifecycle("Plugin permission audit passed for " + entries.size() + " plugins.");
        VerificationStamps.writeStamp(getStampFile().get().getAsFile());
    }
}
